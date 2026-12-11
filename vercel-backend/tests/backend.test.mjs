import test from "node:test";
import assert from "node:assert/strict";
import { buildCapabilities } from "../api/capabilities.mjs";
import catalogHandler from "../api/catalog.mjs";
import { createHealthHandler } from "../api/health.mjs";
import { createTelemetryHandler } from "../api/telemetry.mjs";
import { createVercelOAuthStartHandler } from "../api/auth/vercel/start.mjs";
import callbackHandler from "../api/auth/vercel/callback.mjs";
import { createVercelOAuthExchangeHandler } from "../api/auth/vercel/exchange.mjs";
import { TelemetryStore } from "../lib/telemetry-store.mjs";
import rootHealthHandler from "../../api/health.mjs";
import rootCapabilitiesHandler from "../../api/capabilities.mjs";
import rootCatalogHandler from "../../api/catalog.mjs";
import rootTelemetryHandler from "../../api/telemetry.mjs";

function createMockRes() {
  const headers = new Map();
  let body = "";
  return {
    statusCode: 200,
    setHeader(k, v) {
      headers.set(k.toLowerCase(), v);
    },
    getHeader(k) {
      return headers.get(k.toLowerCase());
    },
    end(chunk = "") {
      body += chunk;
    },
    json() {
      return JSON.parse(body || "{}");
    },
  };
}

test("capabilities defaults to token-only without developer AI keys when OAuth env is empty", () => {
  const caps = buildCapabilities({});
  assert.equal(caps.ok, true);
  assert.ok(caps.backendVersion);
  assert.ok(Array.isArray(caps.features) && caps.features.includes("live_keyless_catalog"));
  assert.equal(caps.oauthEnabled, false);
  assert.deepEqual(caps.vercelConnectModes, ["token"]);
  assert.equal(caps.keylessRoutingMode, "direct_device");
  assert.equal(caps.requiresDeveloperAiKeys, false);
});

test("capabilities enables oauth_pkce when Vercel OAuth env vars are provided", () => {
  const caps = buildCapabilities({
    VERCEL_OAUTH_CLIENT_ID: "cli_123",
    VERCEL_OAUTH_CLIENT_SECRET: "sec_456",
  });
  assert.equal(caps.oauthEnabled, true);
  assert.deepEqual(caps.vercelConnectModes, ["token", "oauth_pkce"]);
});

test("catalog returns verified keyless providers with zero developer API keys", async () => {
  const res = createMockRes();
  await catalogHandler({ method: "GET", headers: {} }, res);
  assert.equal(res.statusCode, 200);
  const data = res.json();
  assert.equal(data.requiresDeveloperAiKeys, false);
  const ids = data.providers.map((p) => p.id);
  assert.ok(ids.includes("pollinations"));
  assert.ok(ids.includes("kilo-gateway-free"));
  assert.ok(ids.includes("ai-horde"));
  const pollinations = data.providers.find((p) => p.id === "pollinations");
  assert.equal(pollinations.requiresApiKey, false);
  assert.equal(pollinations.baseUrl, "https://gen.pollinations.ai/v1");
});

test("telemetry validates strict schema, rejects prompts/secrets, and aggregates health scores", async () => {
  const store = new TelemetryStore();
  const telemetry = createTelemetryHandler(store);
  const health = createHealthHandler(store);

  const rejectRes = createMockRes();
  await telemetry(
    {
      method: "POST",
      headers: {},
      body: { providerId: "pollinations", modelId: "openai", ok: true, prompt: "secret text" },
    },
    rejectRes,
  );
  assert.equal(rejectRes.statusCode, 400);

  for (let i = 0; i < 4; i++) {
    const okRes = createMockRes();
    await telemetry(
      {
        method: "POST",
        headers: { "x-forwarded-for": "10.0.0.1" },
        body: { providerId: "pollinations", modelId: "openai", ok: true, httpStatus: 200, latencyMs: 1100 },
      },
      okRes,
    );
    assert.equal(okRes.statusCode, 202);
  }

  const healthRes = createMockRes();
  await health({ method: "GET", headers: {} }, healthRes);
  assert.equal(healthRes.statusCode, 200);
  const snap = healthRes.json();
  assert.equal(snap.modelCount, 1);
  assert.equal(snap.models[0].providerId, "pollinations");
  assert.equal(snap.models[0].successRate, 1);
  assert.equal(snap.models[0].medianLatencyMs, 1100);
  assert.ok(snap.models[0].trustAdjustment < 0);
});

test("repo-root /api wrappers respond with 200, CORS headers, and OPTIONS preflight 204", async () => {
  const optRes = createMockRes();
  await rootCapabilitiesHandler({ method: "OPTIONS", headers: {} }, optRes);
  assert.equal(optRes.statusCode, 204);
  assert.equal(optRes.getHeader("access-control-allow-origin"), "*");

  const capsRes = createMockRes();
  await rootCapabilitiesHandler({ method: "GET", headers: {} }, capsRes);
  assert.equal(capsRes.statusCode, 200);
  assert.equal(capsRes.getHeader("access-control-allow-origin"), "*");
  assert.equal(capsRes.json().ok, true);

  const healthRes = createMockRes();
  await rootHealthHandler({ method: "GET", headers: {} }, healthRes);
  assert.equal(healthRes.statusCode, 200);
  assert.equal(healthRes.json().ok, true);

  const catRes = createMockRes();
  await rootCatalogHandler({ method: "GET", headers: {} }, catRes);
  assert.equal(catRes.statusCode, 200);
  assert.ok(catRes.json().providers.length >= 3);

  const telOptRes = createMockRes();
  await rootTelemetryHandler({ method: "OPTIONS", headers: {} }, telOptRes);
  assert.equal(telOptRes.statusCode, 204);
});

test("optional Vercel OAuth start/callback/exchange handles unconfigured and PKCE round-trip", async () => {
  const unconfiguredStart = createVercelOAuthStartHandler({});
  const res501 = createMockRes();
  await unconfiguredStart(
    { method: "GET", url: "/api/auth/vercel/start?code_challenge=abc&code_challenge_method=S256&state=xyz", headers: { host: "app.vercel.app" } },
    res501,
  );
  assert.equal(res501.statusCode, 501);

  const configuredStart = createVercelOAuthStartHandler({
    VERCEL_OAUTH_CLIENT_ID: "cli_abc",
    VERCEL_OAUTH_CLIENT_SECRET: "sec_xyz",
  });
  const challenge = "a".repeat(43);
  const state = "b".repeat(43);
  const res302 = createMockRes();
  await configuredStart(
    {
      method: "GET",
      url: `/api/auth/vercel/start?code_challenge=${challenge}&code_challenge_method=S256&state=${state}`,
      headers: { host: "backend.vercel.app", "x-forwarded-proto": "https" },
    },
    res302,
  );
  assert.equal(res302.statusCode, 302);
  const loc = new URL(res302.getHeader("location"));
  assert.equal(loc.origin, "https://vercel.com");
  assert.equal(loc.searchParams.get("redirect_uri"), "https://backend.vercel.app/api/auth/vercel/callback");

  const cbRes = createMockRes();
  await callbackHandler(
    { method: "GET", url: `/api/auth/vercel/callback?code=authcode_1&state=${state}`, headers: {} },
    cbRes,
  );
  assert.equal(cbRes.statusCode, 302);
  assert.equal(cbRes.getHeader("location"), `shellpilot://oauth/vercel?code=authcode_1&state=${state}`);

  const exchange = createVercelOAuthExchangeHandler({
    env: { VERCEL_OAUTH_CLIENT_ID: "cli_abc", VERCEL_OAUTH_CLIENT_SECRET: "sec_xyz" },
    fetchImpl: async (url, init) => {
      assert.equal(url, "https://api.vercel.com/login/oauth/token");
      assert.ok(String(init.body).includes("client_secret=sec_xyz"));
      return new Response(
        JSON.stringify({ access_token: "vcp_user_token", token_type: "Bearer", user_id: "usr_1" }),
        { status: 200, headers: { "Content-Type": "application/json" } },
      );
    },
  });
  const exRes = createMockRes();
  await exchange(
    {
      method: "POST",
      headers: { host: "backend.vercel.app", "x-forwarded-proto": "https" },
      body: { code: "authcode_1", code_verifier: "v".repeat(43) },
    },
    exRes,
  );
  assert.equal(exRes.statusCode, 200);
  assert.equal(exRes.json().access_token, "vcp_user_token");
});

test("telemetry store records chronological history with rolling latency and uptime metrics and supports KV hydration", async () => {
  let tick = 1_700_000_000_000;
  const kvWrites = [];
  const store = new TelemetryStore({
    nowMs: () => tick,
    env: { KV_REST_API_URL: "https://kv.example.com", KV_REST_API_TOKEN: "tok_123" },
    fetchImpl: async (url, init) => {
      if (init && init.method === "POST") {
        kvWrites.push(JSON.parse(init.body));
        return new Response(JSON.stringify({ result: "OK" }), { status: 200 });
      }
      return new Response(JSON.stringify({ result: null }), { status: 200 });
    },
  });

  const events = [
    { providerId: "pollinations", modelId: "openai", ok: true, httpStatus: 200, latencyMs: 200 },
    { providerId: "pollinations", modelId: "openai", ok: true, httpStatus: 200, latencyMs: 400 },
    { providerId: "kilo-gateway-free", modelId: "qwen", ok: false, httpStatus: 503, latencyMs: 1200 },
    { providerId: "pollinations", modelId: "openai", ok: true, httpStatus: 200, latencyMs: 300 },
  ];

  for (const body of events) {
    tick += 10_000;
    const res = await store.record(body, "127.0.0.1");
    assert.equal(res.status, 202);
  }

  const snap = await store.snapshot();
  assert.equal(snap.history.length, 4);
  assert.equal(snap.history[0].latencyMs, 200);
  assert.equal(snap.history[0].rollingUptimePercent, 100);
  assert.equal(snap.history[2].ok, false);
  assert.equal(snap.history[2].uptimePercent, 0);
  assert.equal(snap.history[2].rollingUptimePercent, 66.7);
  assert.equal(snap.history[3].rollingUptimePercent, 75);
  assert.equal(snap.history[3].rollingAvgLatencyMs, 525);
  assert.equal(kvWrites.length, 4);

  const persistedBlob = kvWrites[kvWrites.length - 1];
  const hydratedStore = new TelemetryStore({
    nowMs: () => tick,
    env: { KV_REST_API_URL: "https://kv.example.com", KV_REST_API_TOKEN: "tok_123" },
    fetchImpl: async () => new Response(JSON.stringify({ result: persistedBlob }), { status: 200 }),
  });
  const hydratedSnap = await hydratedStore.snapshot();
  assert.equal(hydratedSnap.modelCount, 2);
  assert.equal(hydratedSnap.history.length, 4);
  assert.equal(hydratedSnap.history[3].rollingUptimePercent, 75);
});

test("status dashboard HTML in public/ and vercel-backend/public/ stay identical and integrate Recharts", async () => {
  const fs = await import("node:fs/promises");
  const rootHtml = await fs.readFile(new URL("../../public/index.html", import.meta.url), "utf8");
  const pkgHtml = await fs.readFile(new URL("../public/index.html", import.meta.url), "utf8");

  assert.equal(rootHtml, pkgHtml);
  assert.ok(rootHtml.includes("recharts@2.12.7/umd/Recharts.js"));
  assert.ok(rootHtml.includes("Historical API Latency &amp; Uptime Trends"));
  assert.ok(rootHtml.includes("ComposedChart"));
  assert.ok(rootHtml.includes("shellpilot_backend_probe_history_v1"));
});

