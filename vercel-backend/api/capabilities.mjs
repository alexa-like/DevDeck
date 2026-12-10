import { handlePreflight, sendJson } from "../lib/http.mjs";

export const BACKEND_VERSION = "2026.12.2";

export const BACKEND_FEATURES = [
  "live_keyless_catalog",
  "shared_model_health",
  "always_free_routing",
  "vercel_connect_verify",
];

export function buildCapabilities(env = process.env) {
  const clientId = (env.VERCEL_OAUTH_CLIENT_ID || "").trim();
  const clientSecret = (env.VERCEL_OAUTH_CLIENT_SECRET || "").trim();
  const oauthEnabled = clientId.length > 0 && clientSecret.length > 0;
  return {
    ok: true,
    backendVersion: BACKEND_VERSION,
    oauthEnabled,
    vercelConnectModes: oauthEnabled ? ["token", "oauth_pkce"] : ["token"],
    keylessRoutingMode: "direct_device",
    requiresDeveloperAiKeys: false,
    supportsSharedTelemetry: true,
    features: BACKEND_FEATURES,
  };
}

export default async function handler(req, res) {
  if (handlePreflight(req, res, "GET, OPTIONS")) return;
  if (req.method !== "GET") {
    return sendJson(res, 405, { ok: false, error: "Method not allowed" }, { Allow: "GET, OPTIONS" });
  }
  return sendJson(res, 200, buildCapabilities(process.env), {
    "Cache-Control": "public, s-maxage=60, stale-while-revalidate=300",
  });
}
