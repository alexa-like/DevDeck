import { buildCatalogResponse } from "../lib/catalog.mjs";
import { handlePreflight, sendJson } from "../lib/http.mjs";

export default async function handler(req, res) {
  if (handlePreflight(req, res, "GET, OPTIONS")) return;
  if (req.method !== "GET") {
    return sendJson(res, 405, { ok: false, error: "Method not allowed" }, { Allow: "GET, OPTIONS" });
  }
  return sendJson(res, 200, buildCatalogResponse(), {
    "Cache-Control": "public, s-maxage=300, stale-while-revalidate=600",
  });
}
