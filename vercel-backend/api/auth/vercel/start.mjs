import { resolveRequestOrigin, sendJson } from "../../../lib/http.mjs";

const PKCE_PATTERN = /^[A-Za-z0-9_-]{32,128}$/;

export function createVercelOAuthStartHandler(env = process.env) {
  return async function handler(req, res) {
    if (req.method !== "GET") {
      return sendJson(res, 405, { ok: false, error: "Method not allowed" }, { Allow: "GET" });
    }

    const clientId = (env.VERCEL_OAUTH_CLIENT_ID || "").trim();
    const clientSecret = (env.VERCEL_OAUTH_CLIENT_SECRET || "").trim();
    if (!clientId || !clientSecret) {
      return sendJson(res, 501, {
        ok: false,
        error: "vercel_oauth_not_configured",
        message: "Vercel OAuth is optional and not configured on this backend. Use Personal Access Token connect instead.",
      });
    }

    const reqUrl = new URL(req.url || "/api/auth/vercel/start", "https://localhost");
    const codeChallenge = (reqUrl.searchParams.get("code_challenge") || "").trim();
    const challengeMethod = (reqUrl.searchParams.get("code_challenge_method") || "").trim();
    const state = (reqUrl.searchParams.get("state") || "").trim();

    if (!PKCE_PATTERN.test(codeChallenge) || challengeMethod !== "S256" || !PKCE_PATTERN.test(state)) {
      return sendJson(res, 400, {
        ok: false,
        error: "invalid_pkce_request",
        message: "Valid PKCE S256 code_challenge and cryptographic state are required.",
      });
    }

    const origin = resolveRequestOrigin(req);
    if (!origin) {
      return sendJson(res, 400, { ok: false, error: "Missing host header." });
    }
    const callbackUrl = `${origin}/api/auth/vercel/callback`;

    const authorizeUrl = new URL("https://vercel.com/oauth/authorize");
    authorizeUrl.searchParams.set("client_id", clientId);
    authorizeUrl.searchParams.set("redirect_uri", callbackUrl);
    authorizeUrl.searchParams.set("response_type", "code");
    authorizeUrl.searchParams.set("code_challenge", codeChallenge);
    authorizeUrl.searchParams.set("code_challenge_method", "S256");
    authorizeUrl.searchParams.set("state", state);

    const scopes = (env.VERCEL_OAUTH_SCOPES || "").trim();
    if (scopes) {
      authorizeUrl.searchParams.set("scope", scopes);
    }

    res.statusCode = 302;
    res.setHeader("Location", authorizeUrl.toString());
    res.setHeader("Cache-Control", "no-store");
    res.end();
  };
}

export default createVercelOAuthStartHandler();
