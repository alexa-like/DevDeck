const PROVIDER_ID_REGEX = /^[a-z0-9][a-z0-9._-]{1,47}$/;
const MODEL_ID_REGEX = /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}$/;
const ALLOWED_FIELDS = new Set(["providerId", "modelId", "ok", "httpStatus", "latencyMs"]);

const MAX_SAMPLES_PER_MODEL = 60;
const MAX_TRACKED_MODELS = 250;
const BURST_WINDOW_MS = 60_000;
const MAX_EVENTS_PER_WINDOW = 60;
const KV_TELEMETRY_KEY = "shellpilot:keyless_health:v1";

export class TelemetryStore {
  constructor({ fetchImpl = globalThis.fetch, env = process.env, nowMs = () => Date.now() } = {}) {
    this.fetchImpl = fetchImpl;
    this.env = env;
    this.nowMs = nowMs;
    this.buckets = new Map();
    this.rateWindows = new Map();
  }

  validatePayload(raw) {
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
      return { valid: false, error: "Payload must be a JSON object." };
    }
    for (const key of Object.keys(raw)) {
      if (!ALLOWED_FIELDS.has(key)) {
        return { valid: false, error: `Unexpected telemetry field '${key}'.` };
      }
    }
    const providerId = typeof raw.providerId === "string" ? raw.providerId.trim() : "";
    const modelId = typeof raw.modelId === "string" ? raw.modelId.trim() : "";
    if (!PROVIDER_ID_REGEX.test(providerId)) {
      return { valid: false, error: "Invalid providerId format." };
    }
    if (!MODEL_ID_REGEX.test(modelId)) {
      return { valid: false, error: "Invalid modelId format." };
    }
    if (typeof raw.ok !== "boolean") {
      return { valid: false, error: "Field 'ok' must be boolean." };
    }
    let latencyMs = 0;
    if (raw.latencyMs !== undefined && raw.latencyMs !== null) {
      if (typeof raw.latencyMs !== "number" || !Number.isFinite(raw.latencyMs) || raw.latencyMs < 0 || raw.latencyMs > 120_000) {
        return { valid: false, error: "Field 'latencyMs' must be between 0 and 120000." };
      }
      latencyMs = Math.round(raw.latencyMs);
    }
    let httpStatus = null;
    if (raw.httpStatus !== undefined && raw.httpStatus !== null) {
      if (!Number.isInteger(raw.httpStatus) || raw.httpStatus < 100 || raw.httpStatus > 599) {
        return { valid: false, error: "Field 'httpStatus' must be a valid HTTP status integer." };
      }
      httpStatus = raw.httpStatus;
    }

    return {
      valid: true,
      event: { providerId, modelId, ok: raw.ok, httpStatus, latencyMs },
    };
  }

  allowClientBurst(clientKey = "anonymous") {
    const now = this.nowMs();
    const bucket = this.rateWindows.get(clientKey);
    if (!bucket || now - bucket.windowStart > BURST_WINDOW_MS) {
      if (this.rateWindows.size > 1000) {
        this.rateWindows.clear();
      }
      this.rateWindows.set(clientKey, { windowStart: now, count: 1 });
      return true;
    }
    if (bucket.count >= MAX_EVENTS_PER_WINDOW) {
      return false;
    }
    bucket.count += 1;
    return true;
  }

  async record(raw, clientKey = "anonymous") {
    if (!this.allowClientBurst(clientKey)) {
      return { status: 429, body: { ok: false, error: "Telemetry rate limit exceeded." } };
    }
    const validation = this.validatePayload(raw);
    if (!validation.valid) {
      return { status: 400, body: { ok: false, error: validation.error } };
    }

    const { event } = validation;
    const key = `${event.providerId}::${event.modelId}`;
    let entry = this.buckets.get(key);
    if (!entry) {
      if (this.buckets.size >= MAX_TRACKED_MODELS) {
        const oldestKey = this.buckets.keys().next().value;
        if (oldestKey) this.buckets.delete(oldestKey);
      }
      entry = {
        providerId: event.providerId,
        modelId: event.modelId,
        successCount: 0,
        failureCount: 0,
        rateLimitCount: 0,
        latencies: [],
        lastHttpStatus: null,
        updatedAtMs: 0,
      };
      this.buckets.set(key, entry);
    }

    if (event.ok) {
      entry.successCount += 1;
      if (event.latencyMs > 0) {
        entry.latencies.push(event.latencyMs);
        if (entry.latencies.length > MAX_SAMPLES_PER_MODEL) {
          entry.latencies.shift();
        }
      }
    } else {
      entry.failureCount += 1;
      if (event.httpStatus === 429) {
        entry.rateLimitCount += 1;
      }
    }
    entry.lastHttpStatus = event.httpStatus ?? entry.lastHttpStatus;
    entry.updatedAtMs = this.nowMs();

    await this.persistKvBestEffort();

    return {
      status: 202,
      body: {
        ok: true,
        accepted: {
          providerId: event.providerId,
          modelId: event.modelId,
        },
      },
    };
  }

  async snapshot() {
    await this.hydrateKvIfEmpty();
    const models = [];
    for (const entry of this.buckets.values()) {
      const total = entry.successCount + entry.failureCount;
      const successRate = total > 0 ? Number((entry.successCount / total).toFixed(3)) : 1;
      const medianLatencyMs = computePercentile(entry.latencies, 0.5);
      const trustAdjustment = computeTrustAdjustment({
        successCount: entry.successCount,
        failureCount: entry.failureCount,
        medianLatencyMs,
      });
      models.push({
        providerId: entry.providerId,
        modelId: entry.modelId,
        successCount: entry.successCount,
        failureCount: entry.failureCount,
        rateLimitCount: entry.rateLimitCount,
        successRate,
        medianLatencyMs,
        trustAdjustment,
        lastHttpStatus: entry.lastHttpStatus,
        updatedAtMs: entry.updatedAtMs,
      });
    }
    models.sort((a, b) => a.trustAdjustment - b.trustAdjustment || b.successCount - a.successCount);
    return {
      ok: true,
      generatedAt: new Date(this.nowMs()).toISOString(),
      modelCount: models.length,
      models,
    };
  }

  kvConfig() {
    const url = (this.env.KV_REST_API_URL || "").trim().replace(/\/+$/, "");
    const token = (this.env.KV_REST_API_TOKEN || "").trim();
    if (!url || !token) return null;
    return { url, token };
  }

  async hydrateKvIfEmpty() {
    if (this.buckets.size > 0) return;
    const kv = this.kvConfig();
    if (!kv || typeof this.fetchImpl !== "function") return;
    try {
      const res = await this.fetchImpl(`${kv.url}/get/${encodeURIComponent(KV_TELEMETRY_KEY)}`, {
        headers: { Authorization: `Bearer ${kv.token}` },
      });
      if (!res.ok) return;
      const json = await res.json();
      const rawValue = typeof json?.result === "string" ? JSON.parse(json.result) : json?.result;
      if (!Array.isArray(rawValue)) return;
      for (const item of rawValue) {
        if (item && typeof item.providerId === "string" && typeof item.modelId === "string") {
          this.buckets.set(`${item.providerId}::${item.modelId}`, {
            providerId: item.providerId,
            modelId: item.modelId,
            successCount: Number(item.successCount) || 0,
            failureCount: Number(item.failureCount) || 0,
            rateLimitCount: Number(item.rateLimitCount) || 0,
            latencies: Array.isArray(item.latencies) ? item.latencies.slice(-MAX_SAMPLES_PER_MODEL) : [],
            lastHttpStatus: Number.isInteger(item.lastHttpStatus) ? item.lastHttpStatus : null,
            updatedAtMs: Number(item.updatedAtMs) || this.nowMs(),
          });
        }
      }
    } catch {
      // Optional KV persistence degrades gracefully to in-memory cache.
    }
  }

  async persistKvBestEffort() {
    const kv = this.kvConfig();
    if (!kv || typeof this.fetchImpl !== "function") return;
    try {
      const serialized = JSON.stringify(Array.from(this.buckets.values()));
      await this.fetchImpl(`${kv.url}/set/${encodeURIComponent(KV_TELEMETRY_KEY)}`, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${kv.token}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(serialized),
      });
    } catch {
      // Ignore transient KV write failures.
    }
  }
}

export function computePercentile(values, percentile) {
  if (!Array.isArray(values) || values.length === 0) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  const idx = Math.min(sorted.length - 1, Math.floor((sorted.length - 1) * percentile));
  return sorted[idx];
}

export function computeTrustAdjustment({ successCount, failureCount, medianLatencyMs }) {
  const total = successCount + failureCount;
  if (total === 0) return 0;
  const failureRate = failureCount / total;
  let score = 0;
  score += Math.round(failureRate * 25);
  if (failureRate <= 0.1 && successCount >= 3) {
    score -= 6;
  }
  if (medianLatencyMs > 0 && medianLatencyMs <= 2500) {
    score -= 4;
  } else if (medianLatencyMs > 10000) {
    score += 6;
  }
  return Math.max(-12, Math.min(30, score));
}

export const defaultTelemetryStore = new TelemetryStore();
