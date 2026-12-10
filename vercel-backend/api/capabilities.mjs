import { sendJson } from "../lib/http.mjs";

export function buildCapabilities(env = process.env) {
  const clientId = (env.VERCEL_OAUTH_CLIENT_ID || "").trim();
  const clientSecret = (env.VERCEL_OAUTH_CLIENT_SECRET || "").trim();
  const oauthEnabled = clientId.length > 0 && clientSecret.length > 0;
  return {
    ok: true,
    oauthEnabled,
    vercelConnectModes: oauthEnabled ? ["token", "oauth_pkce"] : ["token"],
    keylessRoutingMode: "direct_device",
    requiresDeveloperAiKeys: false,
    supportsSharedTelemetry: true,
  };
}

export default async function handler(req, res) {
  if (req.method !== "GET") {
    return sendJson(res, 405, { ok: false, error: "Method not allowed" }, { Allow: "GET" });
  }
  return sendJson(res, 200, buildCapabilities(process.env), {
    "Cache-Control": "public, s-maxage=60, stale-while-revalidate=300",
  });
}
