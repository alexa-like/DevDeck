import { BodyLimitError, clientRateLimitKey, handlePreflight, readJsonBody, sendJson } from "../lib/http.mjs";
import { defaultTelemetryStore } from "../lib/telemetry-store.mjs";

export function createTelemetryHandler(store = defaultTelemetryStore) {
  return async function handler(req, res) {
    if (handlePreflight(req, res, "POST, OPTIONS")) return;
    if (req.method !== "POST") {
      return sendJson(res, 405, { ok: false, error: "Method not allowed" }, { Allow: "POST, OPTIONS" });
    }
    let body;
    try {
      body = await readJsonBody(req, 2048);
    } catch (err) {
      if (err instanceof BodyLimitError) {
        return sendJson(res, 413, { ok: false, error: err.message });
      }
      return sendJson(res, 400, { ok: false, error: "Malformed JSON body." });
    }

    const result = await store.record(body, clientRateLimitKey(req));
    return sendJson(res, result.status, result.body, { "Cache-Control": "no-store" });
  };
}

export default createTelemetryHandler();
