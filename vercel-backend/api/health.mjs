import { handlePreflight, sendJson } from "../lib/http.mjs";
import { defaultTelemetryStore } from "../lib/telemetry-store.mjs";

export function createHealthHandler(store = defaultTelemetryStore) {
  return async function handler(req, res) {
    if (handlePreflight(req, res, "GET, OPTIONS")) return;
    if (req.method !== "GET") {
      return sendJson(res, 405, { ok: false, error: "Method not allowed" }, { Allow: "GET, OPTIONS" });
    }
    const snapshot = await store.snapshot();
    return sendJson(res, 200, snapshot, {
      "Cache-Control": "public, s-maxage=30, stale-while-revalidate=120",
    });
  };
}

export default createHealthHandler();
