export const KEYLESS_CATALOG_VERSION = "2026.12.1";

export const KEYLESS_PROVIDERS = [
  {
    id: "pollinations",
    slug: "pollinations",
    displayName: "Pollinations AI",
    protocol: "OPENAI_COMPATIBLE",
    baseUrl: "https://gen.pollinations.ai/v1",
    defaultModel: "openai",
    requiresApiKey: false,
    apiKeyPortalUrl: "https://enter.pollinations.ai/",
    models: [
      {
        id: "openai",
        displayName: "OpenAI (Pollinations Auto)",
        tier: "FREE",
        pricingLabel: "Free",
        contextWindowTokens: 128000,
        supportsToolCalling: true,
        supportsVision: true,
      },
      {
        id: "openai-fast",
        displayName: "OpenAI Fast (Pollinations)",
        tier: "FREE",
        pricingLabel: "Free",
        contextWindowTokens: 128000,
        supportsToolCalling: true,
        supportsVision: true,
      },
      {
        id: "gemini-fast",
        displayName: "Gemini Fast (Pollinations)",
        tier: "FREE",
        pricingLabel: "Free",
        contextWindowTokens: 128000,
        supportsToolCalling: true,
        supportsVision: true,
      },
      {
        id: "qwen-coder",
        displayName: "Qwen Coder (Pollinations)",
        tier: "FREE",
        pricingLabel: "Free",
        contextWindowTokens: 64000,
        supportsToolCalling: true,
        supportsVision: false,
      },
    ],
  },
  {
    id: "kilo-gateway-free",
    slug: "kilo-free",
    displayName: "Kilo Gateway",
    protocol: "OPENAI_COMPATIBLE",
    baseUrl: "https://ai-gateway.kilo.ai/api/v1",
    defaultModel: "kilo-auto/free",
    requiresApiKey: false,
    apiKeyPortalUrl: "https://app.kilo.ai/",
    models: [
      {
        id: "kilo-auto/free",
        displayName: "Kilo Auto (Free)",
        tier: "FREE",
        pricingLabel: "Free",
        contextWindowTokens: 128000,
        supportsToolCalling: true,
        supportsVision: false,
      },
    ],
  },
  {
    id: "ai-horde",
    slug: "ai-horde",
    displayName: "AI Horde",
    protocol: "OPENAI_COMPATIBLE",
    baseUrl: "https://aihorde.net",
    openaiProxyUrl: "https://oai.aihorde.net/v1",
    defaultModel: "horde",
    requiresApiKey: false,
    apiKeyPortalUrl: "https://aihorde.net/register",
    models: [
      {
        id: "horde",
        displayName: "AI Horde Auto Pool",
        tier: "FREE",
        pricingLabel: "Free",
        contextWindowTokens: 16000,
        supportsToolCalling: false,
        supportsVision: false,
      },
    ],
  },
];

export function buildCatalogResponse() {
  return {
    ok: true,
    version: KEYLESS_CATALOG_VERSION,
    routingPolicy: "direct_device_per_user_limits",
    requiresDeveloperAiKeys: false,
    updatedAt: new Date().toISOString(),
    providers: KEYLESS_PROVIDERS,
  };
}
