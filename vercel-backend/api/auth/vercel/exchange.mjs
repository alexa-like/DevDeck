import { BodyLimitError, readJsonBody, resolveRequestOrigin, sendJson } from "../../../lib/http.mjs";

const CODE_VERIFIER_REGEX = /^[A-Za-z0-9._~-]{32,128}$/;

export function createVercelOAuthExchangeHandler({ env = process.env, fetchImpl = globalThis.fetch } = {}) {
  return async function handler(req, res) {
    if (req.method !== "POST") {
      return sendJson(res, 405, { ok: false, error: "Method not allowed" }, { Allow: "POST" });
    }

    const clientId = (env.VERCEL_OAUTH_CLIENT_ID || "").trim();
    const clientSecret = (env.VERCEL_OAUTH_CLIENT_SECRET || "").trim();
    if (!clientId || !clientSecret) {
      return sendJson(res, 501, {
        ok: false,
        error: "vercel_oauth_not_configured",
        message: "Vercel OAuth is not configured on this backend.",
      });
    }

    let body;
    try {
      body = await readJsonBody(req, 4096);
    } catch (err) {
      if (err instanceof BodyLimitError) {
        return sendJson(res, 413, { ok: false, error: err.message });
      }
      return sendJson(res, 400, { ok: false, error: "Malformed JSON body." });
    }

    const code = typeof body?.code === "string" ? body.code.trim() : "";
    const codeVerifier = typeof body?.code_verifier === "string" ? body.code_verifier.trim() : "";
    if (!code || code.length > 512 || !CODE_VERIFIER_REGEX.test(codeVerifier)) {
      return sendJson(res, 400, {
        ok: false,
        error: "invalid_exchange_payload",
        message: "Valid authorization code and PKCE code_verifier are required.",
      });
    }

    const origin = resolveRequestOrigin(req);
    const fallbackRedirect = origin ? `${origin}/api/auth/vercel/callback` : "";
    const redirectUri =
      typeof body?.redirect_uri === "string" && body.redirect_uri.trim().startsWith("https://")
        ? body.redirect_uri.trim()
        : fallbackRedirect;

    if (!redirectUri) {
      return sendJson(res, 400, { ok: false, error: "Missing redirect_uri." });
    }

    const form = new URLSearchParams({
      client_id: clientId,
      client_secret: clientSecret,
      code,
      code_verifier: codeVerifier,
      redirect_uri: redirectUri,
    });

    try {
      const upstream = await fetchImpl("https://api.vercel.com/login/oauth/token", {
        method: "POST",
        headers: {
          "Content-Type": "application/x-www-form-urlencoded",
          Accept: "application/json",
        },
        body: form.toString(),
      });
      const json = await upstream.json().catch(() => ({}));
      if (!upstream.ok || !json?.access_token) {
        return sendJson(
          res,
          upstream.status >= 400 ? upstream.status : 502,
          {
            ok: false,
            error: json?.error || "token_exchange_failed",
            message: json?.error_description || "Vercel token exchange failed.",
          },
          { "Cache-Control": "no-store" },
        );
      }

      return sendJson(
        res,
        200,
        {
          ok: true,
          access_token: json.access_token,
          token_type: json.token_type || "Bearer",
          scope: json.scope || null,
          user_id: json.user_id || null,
          team_id: json.team_id || null,
          expires_in: json.expires_in || null,
        },
        { "Cache-Control": "no-store" },
      );
    } catch {
      return sendJson(
        res,
        502,
        { ok: false, error: "upstream_unreachable", message: "Could not reach Vercel OAuth token endpoint." },
        { "Cache-Control": "no-store" },
      );
    }
  };
}

export default createVercelOAuthExchangeHandler();
