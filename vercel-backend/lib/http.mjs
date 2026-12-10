export const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Accept",
  "Access-Control-Max-Age": "86400",
};

export function handlePreflight(req, res, allowedMethods = "GET, POST, OPTIONS") {
  if (req.method !== "OPTIONS") return false;
  res.statusCode = 204;
  for (const [k, v] of Object.entries(CORS_HEADERS)) {
    res.setHeader(k, v);
  }
  res.setHeader("Access-Control-Allow-Methods", allowedMethods);
  res.setHeader("Cache-Control", "no-store");
  res.end();
  return true;
}

export function sendJson(res, statusCode, payload, extraHeaders = {}) {
  const body = JSON.stringify(payload);
  res.statusCode = statusCode;
  res.setHeader("Content-Type", "application/json; charset=utf-8");
  for (const [k, v] of Object.entries(CORS_HEADERS)) {
    res.setHeader(k, v);
  }
  for (const [k, v] of Object.entries(extraHeaders)) {
    res.setHeader(k, v);
  }
  res.end(body);
}

export async function readJsonBody(req, maxBytes = 2048) {
  if (req.body && typeof req.body === "object") {
    return req.body;
  }
  if (typeof req.body === "string") {
    if (Buffer.byteLength(req.body, "utf8") > maxBytes) {
      throw new BodyLimitError("Request body too large.");
    }
    return JSON.parse(req.body || "{}");
  }

  const chunks = [];
  let total = 0;
  for await (const chunk of req) {
    const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(String(chunk), "utf8");
    total += buf.length;
    if (total > maxBytes) {
      throw new BodyLimitError("Request body too large.");
    }
    chunks.push(buf);
  }
  const text = Buffer.concat(chunks).toString("utf8").trim();
  if (!text) return {};
  return JSON.parse(text);
}

export function clientRateLimitKey(req) {
  const forwarded = req.headers?.["x-forwarded-for"];
  if (typeof forwarded === "string" && forwarded.trim()) {
    return forwarded.split(",")[0].trim();
  }
  return req.socket?.remoteAddress || "unknown";
}

export function resolveRequestOrigin(req) {
  const protoHeader = req.headers?.["x-forwarded-proto"];
  const proto = typeof protoHeader === "string" && protoHeader.trim()
    ? protoHeader.split(",")[0].trim()
    : "https";
  const hostHeader = req.headers?.["x-forwarded-host"] || req.headers?.host || "";
  const host = typeof hostHeader === "string" ? hostHeader.trim() : "";
  if (!host) return null;
  return `${proto}://${host}`;
}

export class BodyLimitError extends Error {}
