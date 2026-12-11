const PROVIDER_ID_REGEX = /^[a-z0-9][a-z0-9._-]{1,47}$/;
const MODEL_ID_REGEX = /^[A-Za-z0-9][A-Za-z0-9._:/-]{0,119}$/;
const ALLOWED_FIELDS = new Set(["providerId", "modelId", "ok", "httpStatus", "latencyMs"]);

const MAX_SAMPLES_PER_MODEL = 60;
const MAX_HISTORY_EVENTS = 120;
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
    this.history = [];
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
    const now = this.nowMs();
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
    entry.updatedAtMs = now;

    this.history.push({
      timestampMs: now,
      timestamp: new Date(now).toISOString(),
      providerId: event.providerId,
      modelId: event.modelId,
      ok: event.ok,
      httpStatus: event.httpStatus,
      latencyMs: event.latencyMs,
    });
    if (this.history.length > MAX_HISTORY_EVENTS) {
      this.history.shift();
    }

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

  buildHistorySeries() {
    const windowSize = 10;
    return this.history.map((point, index) => {
      const slice = this.history.slice(Math.max(0, index - windowSize + 1), index + 1);
      const okCount = slice.filter((item) => item.ok).length;
      const rollingUptimePercent = Number(((okCount / slice.length) * 100).toFixed(1));
      const latencyValues = slice.map((item) => item.latencyMs).filter((ms) => ms > 0);
      const rollingAvgLatencyMs = latencyValues.length > 0
        ? Math.round(latencyValues.reduce((sum, ms) => sum + ms, 0) / latencyValues.length)
        : 0;
      return {
        timestampMs: point.timestampMs,
        timestamp: point.timestamp,
        providerId: point.providerId,
        modelId: point.modelId,
        ok: point.ok,
        httpStatus: point.httpStatus,
        latencyMs: point.latencyMs,
        uptimePercent: point.ok ? 100 : 0,
        rollingUptimePercent,
        rollingAvgLatencyMs,
      };
    });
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
    const history = this.buildHistorySeries();
    return {
      ok: true,
      generatedAt: new Date(this.nowMs()).toISOString(),
      modelCount: models.length,
      models,
      history,
    };
  }

  kvConfig() {
    const url = (this.env.KV_REST_API_URL || "").trim().replace(/\/+$/, "");
    const token = (this.env.KV_REST_API_TOKEN || "").trim();
    if (!url || !token) return null;
    return { url, token };
  }

  async hydrateKvIfEmpty() {
    if (this.buckets.size > 0 || this.history.length > 0) return;
    const kv = this.kvConfig();
    if (!kv || typeof this.fetchImpl !== "function") return;
    try {
      const res = await this.fetchImpl(`${kv.url}/get/${encodeURIComponent(KV_TELEMETRY_KEY)}`, {
        headers: { Authorization: `Bearer ${kv.token}` },
      });
      if (!res.ok) return;
      const json = await res.json();
      const rawValue = typeof json?.result === "string" ? JSON.parse(json.result) : json?.result;
      const bucketList = Array.isArray(rawValue)
        ? rawValue
        : (rawValue && Array.isArray(rawValue.buckets) ? rawValue.buckets : []);
      const historyList = rawValue && !Array.isArray(rawValue) && Array.isArray(rawValue.history)
        ? rawValue.history
        : [];
      for (const item of bucketList) {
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
      for (const h of historyList.slice(-MAX_HISTORY_EVENTS)) {
        if (h && typeof h.providerId === "string" && typeof h.modelId === "string") {
          const ts = Number(h.timestampMs) || this.nowMs();
          this.history.push({
            timestampMs: ts,
            timestamp: typeof h.timestamp === "string" ? h.timestamp : new Date(ts).toISOString(),
            providerId: h.providerId,
            modelId: h.modelId,
            ok: Boolean(h.ok),
            httpStatus: Number.isInteger(h.httpStatus) ? h.httpStatus : null,
            latencyMs: Number(h.latencyMs) || 0,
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
      const serialized = JSON.stringify({
        buckets: Array.from(this.buckets.values()),
        history: this.history,
      });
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
