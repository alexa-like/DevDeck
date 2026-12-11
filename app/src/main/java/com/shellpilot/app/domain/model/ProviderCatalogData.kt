package com.shellpilot.app.domain.model

val PRECONFIGURED_PROVIDERS: List<ProviderCatalogEntry> =
  listOf(
    ProviderCatalogEntry(
      id = "openai",
      slug = "openai",
      displayName = "OpenAI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.openai.com/v1",
      defaultModel = "gpt-4o-mini",
      keystoreAlias = "byok_openai_api_key",
      apiKeyPortalUrl = "https://platform.openai.com/api-keys",
      freeCategory = ProviderFreeCategory.PAID_BYOK,
      requiresCreditCard = true,
      freeTierSummary = "Pay-as-you-go BYOK billing (card/prepaid balance required).",
      howToGetApiSteps =
        listOf(
          "Sign in at platform.openai.com and open Billing to add a payment method.",
          "Navigate to API Keys in the dashboard sidebar.",
          "Click 'Create new secret key', copy it immediately, and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "anthropic",
      slug = "anthropic",
      displayName = "Anthropic",
      protocol = LlmProviderType.ANTHROPIC,
      defaultBaseUrl = "https://api.anthropic.com",
      defaultModel = "claude-sonnet-4-20250514",
      keystoreAlias = "byok_anthropic_api_key",
      apiKeyPortalUrl = "https://console.anthropic.com/settings/keys",
      freeCategory = ProviderFreeCategory.PAID_BYOK,
      requiresCreditCard = true,
      freeTierSummary = "Pay-as-you-go Claude API billing (prepaid credits required).",
      howToGetApiSteps =
        listOf(
          "Sign in at console.anthropic.com and add prepaid billing credits.",
          "Open Settings → API Keys and click 'Create Key'.",
          "Copy your sk-ant-... key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "google",
      slug = "google",
      displayName = "Google Gemini",
      protocol = LlmProviderType.GEMINI,
      defaultBaseUrl = "https://generativelanguage.googleapis.com",
      defaultModel = "gemini-2.5-flash",
      keystoreAlias = "byok_gemini_api_key",
      apiKeyPortalUrl = "https://aistudio.google.com/apikey",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free tier on Gemini Flash/Pro & Gemma models (rate-limited RPM/RPD, no card).",
      howToGetApiSteps =
        listOf(
          "Sign in with a Google account at aistudio.google.com/apikey.",
          "Click 'Create API key' and choose or create a Google Cloud project.",
          "Copy the AIza... API key and paste it below (keep Free tier selected; no billing needed).",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "gemini-2.5-flash",
            displayName = "Gemini 2.5 Flash (Free Tier)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 1_000_000,
            supportsToolCalling = true,
            supportsVision = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "groq",
      slug = "groq",
      displayName = "Groq",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.groq.com/openai/v1",
      defaultModel = "llama-3.3-70b-versatile",
      keystoreAlias = "byok_groq_api_key",
      apiKeyPortalUrl = "https://console.groq.com/keys",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free tier (~30 RPM, 1k–14.4k RPD depending on model, no card).",
      howToGetApiSteps =
        listOf(
          "Sign up free at console.groq.com with Google, GitHub, or email.",
          "Open API Keys from the left menu and click 'Create API Key'.",
          "Copy your gsk_... key and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "llama-3.3-70b-versatile",
            displayName = "Llama 3.3 70B Versatile",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "llama-3.1-8b-instant",
            displayName = "Llama 3.1 8B Instant",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "openrouter",
      slug = "openrouter",
      displayName = "OpenRouter",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://openrouter.ai/api/v1",
      defaultModel = "openai/gpt-4o-mini",
      keystoreAlias = "byok_openrouter_api_key",
      apiKeyPortalUrl = "https://openrouter.ai/keys",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free ':free' models (20 RPM; 50 RPD free or 1,000 RPD with $10 balance, no card).",
      howToGetApiSteps =
        listOf(
          "Sign in at openrouter.ai (or use One-Click OpenRouter OAuth above).",
          "Go to openrouter.ai/keys and click 'Create Key'.",
          "Copy your sk-or-... key and select ':free' models to stay zero-cost.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "openrouter/free",
            displayName = "OpenRouter Free Auto",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "qwen/qwen3-coder:free",
            displayName = "Qwen3 Coder (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "mistral",
      slug = "mistral",
      displayName = "Mistral",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.mistral.ai/v1",
      defaultModel = "mistral-large-latest",
      keystoreAlias = "byok_mistral_api_key",
      apiKeyPortalUrl = "https://console.mistral.ai/api-keys",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent 'Experiment' free tier (~1 RPS, 500k TPM, up to 1B tokens/month; phone verification).",
      howToGetApiSteps =
        listOf(
          "Sign up at console.mistral.ai and complete phone verification for the free Experiment plan.",
          "Open API Keys and click 'Create new key'.",
          "Copy the generated key and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "mistral-small-latest",
            displayName = "Mistral Small (Free Tier)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "deepseek",
      slug = "deepseek",
      displayName = "DeepSeek",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.deepseek.com/v1",
      defaultModel = "deepseek-chat",
      keystoreAlias = "byok_deepseek_api_key",
      apiKeyPortalUrl = "https://platform.deepseek.com/api_keys",
      freeCategory = ProviderFreeCategory.PAID_BYOK,
      requiresCreditCard = true,
      freeTierSummary = "Ultra-low-cost pay-as-you-go API (requires account top-up).",
      howToGetApiSteps =
        listOf(
          "Sign in at platform.deepseek.com and add a prepaid top-up in Top up / Billing.",
          "Open API Keys and click 'Create new API key'.",
          "Copy your sk-... key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "cohere",
      slug = "cohere",
      displayName = "Cohere",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.cohere.ai/compatibility/v1",
      defaultModel = "command-a-03-2025",
      keystoreAlias = "byok_cohere_api_key",
      apiKeyPortalUrl = "https://dashboard.cohere.com/api-keys",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free Trial key (20 RPM, 1,000 API calls/month for evaluation, no card).",
      howToGetApiSteps =
        listOf(
          "Create an account at dashboard.cohere.com (no credit card required).",
          "Go to API Keys and copy your default Trial key or create a new Trial key.",
          "Paste the Trial key below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "nvidia-nim",
      slug = "nvidia-nim",
      displayName = "NVIDIA NIM",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
      defaultModel = "meta/llama-3.1-8b-instruct",
      keystoreAlias = "byok_nvidia_nim_api_key",
      apiKeyPortalUrl = "https://build.nvidia.com/settings/api-keys",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free Developer Program API access (~40 RPM, 1,000+ starter credits & free NIM endpoints).",
      howToGetApiSteps =
        listOf(
          "Sign in or register for free at build.nvidia.com.",
          "Verify your email/phone if prompted, then open Settings → API Keys (or click 'Get API Key' on any model).",
          "Click 'Generate API Key', copy the nvapi-... token, and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "meta/llama-3.1-8b-instruct",
            displayName = "Llama 3.1 8B Instruct (NIM)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "perplexity",
      slug = "perplexity",
      displayName = "Perplexity",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.perplexity.ai",
      defaultModel = "sonar",
      keystoreAlias = "byok_perplexity_api_key",
      apiKeyPortalUrl = "https://www.perplexity.ai/settings/api",
      freeCategory = ProviderFreeCategory.PAID_BYOK,
      requiresCreditCard = true,
      freeTierSummary = "Pay-as-you-go Sonar API (billing required; Perplexity Pro includes $5/mo credit).",
      howToGetApiSteps =
        listOf(
          "Sign in at perplexity.ai and open Settings → API.",
          "Add a payment method or redeem included Perplexity Pro monthly API credits.",
          "Generate a pplx-... key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "together",
      slug = "together",
      displayName = "Together AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.together.xyz/v1",
      defaultModel = "meta-llama/Llama-3.3-70B-Instruct-Turbo",
      keystoreAlias = "byok_together_api_key",
      apiKeyPortalUrl = "https://api.together.xyz/settings/api-keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "One-time free signup starter credits ($1–$5 depending on promo) + shared free tiers.",
      howToGetApiSteps =
        listOf(
          "Create an account at api.together.xyz.",
          "Open Settings → API Keys in the dashboard.",
          "Copy your generated key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "requesty",
      slug = "requesty",
      displayName = "Requesty",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://router.requesty.ai/v1",
      defaultModel = "nvidia/nemotron-3-super-120b-a12b",
      keystoreAlias = "byok_requesty_api_key",
      apiKeyPortalUrl = "https://app.requesty.ai/api-keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "One-time free starter routing credits on signup plus free community models.",
      howToGetApiSteps =
        listOf(
          "Sign up at app.requesty.ai.",
          "Navigate to API Keys and click 'Create API Key'.",
          "Copy the token and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "vercel-ai-gateway",
      slug = "vercel-ai-gateway",
      displayName = "Vercel AI Gateway",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://ai-gateway.vercel.sh/v1",
      defaultModel = "nvidia/nemotron-3.5-lightning-free",
      keystoreAlias = "byok_vercel_ai_gateway_api_key",
      apiKeyPortalUrl = "https://vercel.com/d?to=%2F%5Bteam%5D%2F%7E%2Fai",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "$5 free starter credit + zero-cost '-free' routed models via Vercel AI Gateway.",
      howToGetApiSteps =
        listOf(
          "Sign in at vercel.com and open your Team → AI Gateway tab.",
          "Create an AI Gateway API key in the Gateway settings.",
          "Paste the vck_... key below and select free-tagged models.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "nvidia/nemotron-3.5-lightning-free",
            displayName = "Nemotron 3.5 Lightning Free",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "zai",
      slug = "zai",
      displayName = "Z.ai",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.z.ai/api/paas/v4",
      defaultModel = "glm-4.7-flash",
      keystoreAlias = "byok_zai_api_key",
      apiKeyPortalUrl = "https://z.ai/manage-apikey/apikey-list",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free unlimited GLM-4.7 Flash / GLM-4.5 Flash API tier (no card).",
      howToGetApiSteps =
        listOf(
          "Register or sign in at z.ai (global Zhipu GLM platform).",
          "Visit z.ai/manage-apikey/apikey-list and click 'Create API Key'.",
          "Copy the key and paste it below; keep 'glm-4.7-flash' selected for free usage.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "glm-4.7-flash",
            displayName = "GLM-4.7 Flash (Free Tier)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "github-models",
      slug = "github-models",
      displayName = "GitHub Models",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://models.github.ai/inference",
      defaultModel = "openai/gpt-4o-mini",
      keystoreAlias = "byok_github_models_api_key",
      apiKeyPortalUrl = "https://github.com/settings/tokens",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free rate-limited GitHub Models tier using a GitHub PAT (models:read).",
      howToGetApiSteps =
        listOf(
          "Sign in at github.com and open Settings → Developer settings → Personal access tokens.",
          "Generate a Fine-grained (or Classic) PAT with the 'models:read' permission.",
          "Copy the ghp_... or github_pat_... token and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "openai/gpt-4o-mini",
            displayName = "GPT-4o Mini (GitHub Models)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            supportsVision = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "meta/meta-llama-3.1-8b-instruct",
            displayName = "Llama 3.1 8B (GitHub Models)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "cerebras",
      slug = "cerebras",
      displayName = "Cerebras",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.cerebras.ai/v1",
      defaultModel = "llama3.1-8b",
      keystoreAlias = "byok_cerebras_api_key",
      apiKeyPortalUrl = "https://cloud.cerebras.ai/",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free tier (~30 RPM, 1M tokens/day across Llama & Qwen models, no card).",
      howToGetApiSteps =
        listOf(
          "Sign up free at cloud.cerebras.ai (no credit card needed).",
          "Open API Keys in the Cerebras Cloud console and generate a key.",
          "Copy your csk-... key and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "llama3.1-8b",
            displayName = "Llama 3.1 8B (Cerebras)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "llama-3.3-70b",
            displayName = "Llama 3.3 70B (Cerebras)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "huggingface",
      slug = "huggingface",
      displayName = "Hugging Face",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://router.huggingface.co/v1",
      defaultModel = "Qwen/Qwen2.5-72B-Instruct",
      keystoreAlias = "byok_huggingface_api_key",
      apiKeyPortalUrl = "https://huggingface.co/settings/tokens",
      freeCategory = ProviderFreeCategory.RENEWABLE_CREDITS,
      requiresCreditCard = false,
      freeTierSummary = "Recurring monthly free Inference Providers credit ($0.10/mo free, $2/mo on PRO, no card).",
      howToGetApiSteps =
        listOf(
          "Sign in at huggingface.co and go to Settings → Access Tokens.",
          "Click 'Create new token', enable 'Make calls to Inference Providers', and create.",
          "Copy your hf_... token and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "Qwen/Qwen2.5-72B-Instruct",
            displayName = "Qwen 2.5 72B Instruct (HF)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
          ProviderModelInfo(
            id = "deepseek-ai/DeepSeek-R1:fastest",
            displayName = "DeepSeek R1 Fastest (HF)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 64_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "scaleway",
      slug = "scaleway",
      displayName = "Scaleway AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.scaleway.ai/v1",
      defaultModel = "llama-3.3-70b-instruct",
      keystoreAlias = "byok_scaleway_api_key",
      apiKeyPortalUrl = "https://console.scaleway.com/iam/api-keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "1,000,000 free starter tokens on Generative APIs (EU sovereign endpoints).",
      howToGetApiSteps =
        listOf(
          "Create an account at console.scaleway.com and open IAM → API Keys.",
          "Click 'Generate API key' and copy the Secret Key (Bearer token).",
          "Paste the Secret Key below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "llama-3.3-70b-instruct",
            displayName = "Llama 3.3 70B Instruct (Scaleway)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "siliconflow",
      slug = "siliconflow",
      displayName = "SiliconFlow",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.siliconflow.com/v1",
      defaultModel = "Qwen/Qwen2.5-7B-Instruct",
      keystoreAlias = "byok_siliconflow_api_key",
      apiKeyPortalUrl = "https://cloud.siliconflow.com/account/ak",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free 7B/8B/9B models (Qwen2.5-7B, Llama-3.1-8B) + starter token credit.",
      howToGetApiSteps =
        listOf(
          "Register at cloud.siliconflow.com.",
          "Open Account → API Keys and click 'Create new API key'.",
          "Copy your sk-... key and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "Qwen/Qwen2.5-7B-Instruct",
            displayName = "Qwen 2.5 7B Instruct (Free Tier)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 32_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "modelscope",
      slug = "modelscope",
      displayName = "ModelScope",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api-inference.modelscope.cn/v1",
      defaultModel = "Qwen/Qwen2.5-72B-Instruct",
      keystoreAlias = "byok_modelscope_api_key",
      apiKeyPortalUrl = "https://modelscope.cn/my/myaccesstoken",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free API inference (~2,000 free calls/day across Qwen & DeepSeek, no card).",
      howToGetApiSteps =
        listOf(
          "Sign in at modelscope.cn (Alipay, GitHub, or phone/email account).",
          "Visit modelscope.cn/my/myaccesstoken to copy your personal Access Token.",
          "Paste the Access Token below as your API key.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "Qwen/Qwen2.5-72B-Instruct",
            displayName = "Qwen 2.5 72B Instruct (ModelScope)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "pollinations",
      slug = "pollinations",
      displayName = "Pollinations AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://gen.pollinations.ai/v1",
      defaultModel = "openai",
      keystoreAlias = "byok_pollinations_keyless",
      requiresApiKey = false,
      apiKeyPortalUrl = "https://enter.pollinations.ai/",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Keyless permanent free AI router out of the box; optional free API key raises rate limits.",
      howToGetApiSteps =
        listOf(
          "Ready immediately with zero API key needed (keyless mode active by default).",
          "For higher rate limits or dedicated Pollen quota, sign in at enter.pollinations.ai.",
          "Optionally generate a token there and save it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "openai",
            displayName = "OpenAI (Pollinations Auto)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            supportsVision = true,
            isAlwaysFree = true,
          ),
        ),
    ),
    ProviderCatalogEntry(
      id = "kilo-gateway-free",
      slug = "kilo-free",
      displayName = "Kilo Gateway",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://ai-gateway.kilo.ai/api/v1",
      defaultModel = "kilo-auto/free",
      keystoreAlias = "byok_kilo_gateway_keyless",
      requiresApiKey = false,
      apiKeyPortalUrl = "https://app.kilo.ai/",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Keyless free 'kilo-auto/free' routing ready immediately; optional account key adds models.",
      howToGetApiSteps =
        listOf(
          "Works out of the box with no API key on 'kilo-auto/free'.",
          "For account credits or custom routing, sign in at app.kilo.ai and create an API key.",
          "Optionally paste your Kilo token below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "kilo-auto/free",
            displayName = "Kilo Auto (Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            supportsVision = false,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "ai-horde",
      slug = "ai-horde",
      displayName = "AI Horde",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://aihorde.net",
      defaultModel = "horde",
      keystoreAlias = "byok_ai_horde_keyless",
      requiresApiKey = false,
      apiKeyPortalUrl = "https://aihorde.net/register",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Volunteer crowd-sourced inference cluster. Keyless anonymous queue ready; free key boosts priority.",
      howToGetApiSteps =
        listOf(
          "Works immediately in anonymous keyless mode (key 0000000000).",
          "For faster queue priority, register for free at aihorde.net/register to get a personal key.",
          "Optionally earn free Kudos or paste your registered key below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "horde",
            displayName = "AI Horde Auto Pool",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 16_000,
            supportsToolCalling = false,
            supportsVision = false,
            isAlwaysFree = true,
          )
        ),
    ),

    // -------------------------------------------------------------------------
    // Additional Permanent Free Tiers from RitOnchain/awesome-free-ai-apis
    // -------------------------------------------------------------------------
    ProviderCatalogEntry(
      id = "orcarouter",
      slug = "orcarouter",
      displayName = "OrcaRouter",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.orcarouter.ai/v1",
      defaultModel = "deepseek/deepseek-chat",
      keystoreAlias = "byok_orcarouter_api_key",
      apiKeyPortalUrl = "https://orcarouter.ai/",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free multi-model router (~30 RPM, 3,000 requests/day, no card).",
      howToGetApiSteps =
        listOf(
          "Visit orcarouter.ai and sign in for a free account.",
          "Open your dashboard API Keys section and generate a free key.",
          "Copy the key and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "deepseek/deepseek-chat",
            displayName = "DeepSeek Chat (OrcaRouter Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 64_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "sambanova",
      slug = "sambanova",
      displayName = "SambaNova Cloud",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.sambanova.ai/v1",
      defaultModel = "Meta-Llama-3.3-70B-Instruct",
      keystoreAlias = "byok_sambanova_api_key",
      apiKeyPortalUrl = "https://cloud.sambanova.ai/apis",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Free Developer tier on Llama 3.3 70B & DeepSeek-R1 + $5 starter bonus (no card).",
      howToGetApiSteps =
        listOf(
          "Sign in free at cloud.sambanova.ai using Google, GitHub, or email.",
          "Go to cloud.sambanova.ai/apis and click 'Create new API key'.",
          "Copy the generated token and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "Meta-Llama-3.3-70B-Instruct",
            displayName = "Llama 3.3 70B Instruct (SambaNova)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "zhipu-bigmodel",
      slug = "zhipu-bigmodel",
      displayName = "Zhipu BigModel",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
      defaultModel = "glm-4.7-flash",
      keystoreAlias = "byok_zhipu_bigmodel_api_key",
      apiKeyPortalUrl = "https://open.bigmodel.cn/usercenter/apikeys",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free Flash models (GLM-4.7-Flash / GLM-4-Flash) with high concurrency, no card.",
      howToGetApiSteps =
        listOf(
          "Register or sign in at open.bigmodel.cn.",
          "Open User Center → API Keys and click 'Add new API Key'.",
          "Copy the key and paste it below; keep glm-4.7-flash for permanently free calls.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "glm-4.7-flash",
            displayName = "GLM-4.7 Flash (BigModel Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "ovhcloud",
      slug = "ovhcloud",
      displayName = "OVHcloud AI Endpoints",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",
      defaultModel = "Meta-Llama-3_3-70B-Instruct",
      keystoreAlias = "byok_ovhcloud_api_key",
      apiKeyPortalUrl = "https://endpoints.ai.cloud.ovh.net/",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Free EU-hosted AI Endpoints tier (~400 RPM with free OVHcloud API token; 12 req/min anonymous).",
      howToGetApiSteps =
        listOf(
          "Sign in at endpoints.ai.cloud.ovh.net (or OVHcloud Manager → Public Cloud → AI Endpoints).",
          "Generate a free AI Endpoints API token for full rate limits.",
          "Copy the token and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "Meta-Llama-3_3-70B-Instruct",
            displayName = "Llama 3.3 70B (OVHcloud)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "opencode-zen",
      slug = "opencode-zen",
      displayName = "OpenCode Zen",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://opencode.ai/zen/v1",
      defaultModel = "big-pickle",
      keystoreAlias = "byok_opencode_zen_api_key",
      apiKeyPortalUrl = "https://opencode.ai/auth",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Curated OpenCode Zen coding models with permanently free tier (e.g. big-pickle).",
      howToGetApiSteps =
        listOf(
          "Visit opencode.ai/auth and sign in with GitHub or email.",
          "Open your OpenCode Zen dashboard and generate an API key.",
          "Copy the token and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "big-pickle",
            displayName = "Big Pickle (OpenCode Zen Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "voidai",
      slug = "voidai",
      displayName = "VoidAI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.voidai.app/v1",
      defaultModel = "gpt-4o-mini",
      keystoreAlias = "byok_voidai_api_key",
      apiKeyPortalUrl = "https://voidai.app/dashboard",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Permanent free tier aggregator across OpenAI, Anthropic, Google & open models (no card).",
      howToGetApiSteps =
        listOf(
          "Sign in at voidai.app and open the dashboard.",
          "Create an API key from your VoidAI dashboard.",
          "Copy the key and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "gpt-4o-mini",
            displayName = "GPT-4o Mini (VoidAI Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "arcee",
      slug = "arcee",
      displayName = "Arcee AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://conductor.arcee.ai/v1",
      defaultModel = "auto",
      keystoreAlias = "byok_arcee_api_key",
      apiKeyPortalUrl = "https://conductor.arcee.ai/",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Free Virtuoso & Trinity model access via Arcee Conductor API (~200k tokens/week, no card).",
      howToGetApiSteps =
        listOf(
          "Register free at conductor.arcee.ai.",
          "Open API Keys in the Conductor portal and create a token.",
          "Paste the key below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "auto",
            displayName = "Arcee Conductor Auto",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "iflow",
      slug = "iflow",
      displayName = "iFlow",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://apis.iflow.cn/v1",
      defaultModel = "qwen3-coder-plus",
      keystoreAlias = "byok_iflow_api_key",
      apiKeyPortalUrl = "https://platform.iflow.cn/docs/api-key-management",
      freeCategory = ProviderFreeCategory.PERMANENT_FREE,
      requiresCreditCard = false,
      freeTierSummary = "Free Qwen3-Coder, DeepSeek & Kimi coding access on iFlow Open Platform (no card).",
      howToGetApiSteps =
        listOf(
          "Register an account at platform.iflow.cn.",
          "Follow the API Key Management page to generate your API key.",
          "Copy the key and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "qwen3-coder-plus",
            displayName = "Qwen3 Coder Plus (iFlow Free)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),

    // -------------------------------------------------------------------------
    // Renewable Credits from RitOnchain/awesome-free-ai-apis
    // -------------------------------------------------------------------------
    ProviderCatalogEntry(
      id = "cloudflare",
      slug = "cloudflare",
      displayName = "Cloudflare Workers AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.cloudflare.com/client/v4/accounts/YOUR_ACCOUNT_ID/ai/v1",
      defaultModel = "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
      keystoreAlias = "byok_cloudflare_api_key",
      apiKeyPortalUrl = "https://dash.cloudflare.com/profile/api-tokens",
      freeCategory = ProviderFreeCategory.RENEWABLE_CREDITS,
      requiresCreditCard = false,
      freeTierSummary = "10,000 free Neurons/day renewing daily at 00:00 UTC across Llama, Qwen & Mistral (no card).",
      howToGetApiSteps =
        listOf(
          "Sign in at dash.cloudflare.com and copy your Account ID from Workers & Pages → Overview.",
          "Edit the Endpoint URL above to replace YOUR_ACCOUNT_ID with your real Account ID.",
          "Open dash.cloudflare.com/profile/api-tokens, create a token using the 'Workers AI' template, and paste it below.",
        ),
      endpointNote = "Replace YOUR_ACCOUNT_ID in the URL above with your Cloudflare Account ID.",
      allowsCustomBaseUrl = true,
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
            displayName = "Llama 3.3 70B FP8 Fast (Workers AI)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 64_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "electronhub",
      slug = "electronhub",
      displayName = "ElectronHub",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.electronhub.ai/v1",
      defaultModel = "deepseek-v3",
      keystoreAlias = "byok_electronhub_api_key",
      apiKeyPortalUrl = "https://www.electronhub.ai/",
      freeCategory = ProviderFreeCategory.RENEWABLE_CREDITS,
      requiresCreditCard = false,
      freeTierSummary = "Daily renewable free credits + free OpenAI-compatible router across frontier models (no card).",
      howToGetApiSteps =
        listOf(
          "Sign in at www.electronhub.ai via Discord or web account.",
          "Open your dashboard / API settings and generate an ElectronHub key.",
          "Copy the ek-... key and paste it below.",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "deepseek-v3",
            displayName = "DeepSeek V3 (ElectronHub)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 64_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),
    ProviderCatalogEntry(
      id = "glhf",
      slug = "glhf",
      displayName = "Glhf.chat",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://glhf.chat/api/openai/v1",
      defaultModel = "hf:meta-llama/Llama-3.3-70B-Instruct",
      keystoreAlias = "byok_glhf_api_key",
      apiKeyPortalUrl = "https://glhf.chat/users/settings/api",
      freeCategory = ProviderFreeCategory.RENEWABLE_CREDITS,
      requiresCreditCard = false,
      freeTierSummary = "Recurring rolling free rate-limited inference across Hugging Face open-weights models (~480 RPD).",
      howToGetApiSteps =
        listOf(
          "Sign up at glhf.chat (GitHub/Discord/email login supported).",
          "Go to glhf.chat/users/settings/api and click 'Generate API Key'.",
          "Copy your glhf_... key and paste it below (prefix HF model IDs with 'hf:').",
        ),
      defaultModels =
        listOf(
          ProviderModelInfo(
            id = "hf:meta-llama/Llama-3.3-70B-Instruct",
            displayName = "Llama 3.3 70B (glhf)",
            tier = ModelTier.FREE,
            pricingLabel = "Always Free",
            contextWindowTokens = 128_000,
            supportsToolCalling = true,
            isAlwaysFree = true,
          )
        ),
    ),

    // -------------------------------------------------------------------------
    // One-Time Trial Credits from RitOnchain/awesome-free-ai-apis
    // -------------------------------------------------------------------------
    ProviderCatalogEntry(
      id = "fireworks",
      slug = "fireworks",
      displayName = "Fireworks AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.fireworks.ai/inference/v1",
      defaultModel = "accounts/fireworks/models/llama-v3p3-70b-instruct",
      keystoreAlias = "byok_fireworks_api_key",
      apiKeyPortalUrl = "https://fireworks.ai/account/api-keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "$1 free signup starter credits (~10 RPM free tier until credit depleted).",
      howToGetApiSteps =
        listOf(
          "Create an account at fireworks.ai ($1 free starter credit applied automatically).",
          "Open Account → API Keys and click 'Create API Key'.",
          "Copy your fw_... key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "deepinfra",
      slug = "deepinfra",
      displayName = "DeepInfra",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.deepinfra.com/v1/openai",
      defaultModel = "meta-llama/Llama-3.3-70B-Instruct",
      keystoreAlias = "byok_deepinfra_api_key",
      apiKeyPortalUrl = "https://deepinfra.com/dash/api_keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free trial credits / GitHub signup starter credit for serverless Llama, Qwen & DeepSeek.",
      howToGetApiSteps =
        listOf(
          "Sign in at deepinfra.com with GitHub (often unlocks trial inference credits).",
          "Open Dashboard → API Keys and create a new API key.",
          "Copy the token and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "nebius",
      slug = "nebius",
      displayName = "Nebius AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.studio.nebius.com/v1",
      defaultModel = "meta-llama/Llama-3.3-70B-Instruct",
      keystoreAlias = "byok_nebius_api_key",
      apiKeyPortalUrl = "https://studio.nebius.com/settings/api-keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "$1 free starter credits on Nebius AI Studio signup (no card needed for initial trial).",
      howToGetApiSteps =
        listOf(
          "Register at studio.nebius.com ($1 free trial credit on first sign-in).",
          "Open Settings → API Keys and create a new secret key.",
          "Copy the key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "novita",
      slug = "novita",
      displayName = "Novita AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.novita.ai/v3/openai",
      defaultModel = "meta-llama/llama-3.3-70b-instruct",
      keystoreAlias = "byok_novita_api_key",
      apiKeyPortalUrl = "https://novita.ai/settings/key-management",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free starter credits on signup (up to $10 via developer / GitHub promotions, no card).",
      howToGetApiSteps =
        listOf(
          "Sign up at novita.ai with Google, GitHub, or email.",
          "Visit Settings → Key Management and click 'Add new key'.",
          "Copy the key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "baseten",
      slug = "baseten",
      displayName = "Baseten",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://inference.baseten.co/v1",
      defaultModel = "deepseek-ai/DeepSeek-V3-0324",
      keystoreAlias = "byok_baseten_api_key",
      apiKeyPortalUrl = "https://app.baseten.co/settings/api_keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free $10–$30 one-time signup trial credits on Baseten Model APIs (no card initially).",
      howToGetApiSteps =
        listOf(
          "Create an account at app.baseten.co using GitHub or work/personal email.",
          "Open Settings → API Keys and click 'Create API key'.",
          "Copy the key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "friendli",
      slug = "friendli",
      displayName = "FriendliAI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.friendli.ai/serverless/v1",
      defaultModel = "meta-llama-3.3-70b-instruct",
      keystoreAlias = "byok_friendli_api_key",
      apiKeyPortalUrl = "https://suite.friendli.ai/user-settings/tokens",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "$5 free starter credits on Friendli Serverless Endpoints (no credit card).",
      howToGetApiSteps =
        listOf(
          "Sign in at suite.friendli.ai.",
          "Open User Settings → Tokens and click 'Create new token'.",
          "Copy the flp_... personal access token and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "hyperbolic",
      slug = "hyperbolic",
      displayName = "Hyperbolic",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.hyperbolic.xyz/v1",
      defaultModel = "meta-llama/Llama-3.3-70B-Instruct",
      keystoreAlias = "byok_hyperbolic_api_key",
      apiKeyPortalUrl = "https://app.hyperbolic.xyz/settings",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "$1–$10 free one-time trial credits upon account registration.",
      howToGetApiSteps =
        listOf(
          "Sign up at app.hyperbolic.xyz.",
          "Navigate to Settings and copy your API Key.",
          "Paste the key below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "moonshot",
      slug = "moonshot",
      displayName = "Moonshot AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.moonshot.ai/v1",
      defaultModel = "kimi-k2-0711-preview",
      keystoreAlias = "byok_moonshot_api_key",
      apiKeyPortalUrl = "https://platform.moonshot.ai/console/api-keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free starter API credits on Kimi K2 & Moonshot models (rate-limited until top-up).",
      howToGetApiSteps =
        listOf(
          "Register at platform.moonshot.ai.",
          "Open Console → API Keys and click 'Create API Key'.",
          "Copy the sk-... key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "minimax",
      slug = "minimax",
      displayName = "MiniMax",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.minimax.io/v1",
      defaultModel = "MiniMax-M1",
      keystoreAlias = "byok_minimax_api_key",
      apiKeyPortalUrl = "https://platform.minimax.io/user-center/basic-information/interface-key",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free trial API voucher / starter quota for MiniMax M1 & M2.5 reasoning models.",
      howToGetApiSteps =
        listOf(
          "Sign up at platform.minimax.io.",
          "Open User Center → Interface Key and click 'Create new secret key'.",
          "Copy the API key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "xai",
      slug = "xai",
      displayName = "xAI (Grok)",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.x.ai/v1",
      defaultModel = "grok-3-mini",
      keystoreAlias = "byok_xai_api_key",
      apiKeyPortalUrl = "https://console.x.ai/",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "$25/mo or $150 data-sharing promo credits when enabled in xAI Console (otherwise prepaid BYOK).",
      howToGetApiSteps =
        listOf(
          "Sign in at console.x.ai.",
          "Check Billing → Credits (or Data Sharing program) for eligible free promo credits.",
          "Open API Keys → Create API Key and paste the xai-... key below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "dashscope",
      slug = "dashscope",
      displayName = "Alibaba DashScope",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
      defaultModel = "qwen-plus",
      keystoreAlias = "byok_dashscope_api_key",
      apiKeyPortalUrl = "https://modelstudio.console.alibabacloud.com/",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "1,000,000 free tokens per Qwen model for 90 days after Model Studio activation.",
      howToGetApiSteps =
        listOf(
          "Sign in to Alibaba Cloud International at modelstudio.console.alibabacloud.com.",
          "Activate Model Studio to claim free per-model trial token quotas.",
          "Open API-KEY management, create a key, and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "volcengine-ark",
      slug = "volcengine-ark",
      displayName = "BytePlus ModelArk",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://ark.ap-southeast.bytepluses.com/api/v3",
      defaultModel = "deepseek-r1",
      keystoreAlias = "byok_volcengine_ark_api_key",
      apiKeyPortalUrl = "https://console.byteplus.com/ark",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "500,000 free trial tokens per model on BytePlus ModelArk (Doubao / DeepSeek R1).",
      howToGetApiSteps =
        listOf(
          "Sign up at console.byteplus.com/ark and activate ModelArk.",
          "Open API Key Management and create a new API key.",
          "Paste the key below (note: enter your deployed Endpoint ID if prompted by Ark).",
        ),
    ),
    ProviderCatalogEntry(
      id = "stepfun",
      slug = "stepfun",
      displayName = "StepFun",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.stepfun.ai/v1",
      defaultModel = "step-2-16k",
      keystoreAlias = "byok_stepfun_api_key",
      apiKeyPortalUrl = "https://platform.stepfun.ai/",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free starter token trial voucher upon registration on StepFun Open Platform.",
      howToGetApiSteps =
        listOf(
          "Create an account at platform.stepfun.ai.",
          "Go to API Keys in the developer console and create a key.",
          "Copy the key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "yi",
      slug = "yi",
      displayName = "01.AI (Yi)",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.lingyiwanwu.com/v1",
      defaultModel = "yi-lightning",
      keystoreAlias = "byok_yi_api_key",
      apiKeyPortalUrl = "https://platform.lingyiwanwu.com/apikeys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free ¥10–¥50 welcome trial credits on 01.AI Yi API platform upon signup.",
      howToGetApiSteps =
        listOf(
          "Register at platform.lingyiwanwu.com.",
          "Open API Keys (platform.lingyiwanwu.com/apikeys) and click 'Create API Key'.",
          "Copy the token and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "baichuan",
      slug = "baichuan",
      displayName = "Baichuan AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.baichuan-ai.com/v1",
      defaultModel = "Baichuan4-Turbo",
      keystoreAlias = "byok_baichuan_api_key",
      apiKeyPortalUrl = "https://platform.baichuan-ai.com/console/apikey",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free starter trial balance on registration for Baichuan4 models.",
      howToGetApiSteps =
        listOf(
          "Sign in at platform.baichuan-ai.com.",
          "Open Console → API Key and generate a new secret key.",
          "Copy the key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "kluster",
      slug = "kluster",
      displayName = "Kluster.ai",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.kluster.ai/v1",
      defaultModel = "klusterai/Meta-Llama-3.3-70B-Instruct-Turbo",
      keystoreAlias = "byok_kluster_api_key",
      apiKeyPortalUrl = "https://platform.kluster.ai/apikeys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free developer trial credits upon registration (no credit card required to start).",
      howToGetApiSteps =
        listOf(
          "Create a free developer account at platform.kluster.ai.",
          "Open API Keys and generate a new key.",
          "Paste the key below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "chutes",
      slug = "chutes",
      displayName = "Chutes AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://llm.chutes.ai/v1",
      defaultModel = "deepseek-ai/DeepSeek-V3-0324",
      keystoreAlias = "byok_chutes_api_key",
      apiKeyPortalUrl = "https://chutes.ai/app/api",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free trial request allowance / community compute tier for DeepSeek & Qwen chutes.",
      howToGetApiSteps =
        listOf(
          "Sign in at chutes.ai using Bittensor wallet, GitHub, or email.",
          "Visit chutes.ai/app/api and click 'Create API Key'.",
          "Copy the cpk_... key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "featherless",
      slug = "featherless",
      displayName = "Featherless AI",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.featherless.ai/v1",
      defaultModel = "meta-llama/Meta-Llama-3.1-8B-Instruct",
      keystoreAlias = "byok_featherless_api_key",
      apiKeyPortalUrl = "https://featherless.ai/account/api-keys",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "Free trial concurrency access on Hugging Face open-weight models upon signup.",
      howToGetApiSteps =
        listOf(
          "Create an account at featherless.ai.",
          "Open Account → API Keys and click 'Create key'.",
          "Copy the rc_... key and paste it below.",
        ),
    ),
    ProviderCatalogEntry(
      id = "gmi-cloud",
      slug = "gmi-cloud",
      displayName = "GMI Cloud",
      protocol = LlmProviderType.OPENAI_COMPATIBLE,
      defaultBaseUrl = "https://api.gmi-serving.com/v1",
      defaultModel = "deepseek-ai/DeepSeek-R1",
      keystoreAlias = "byok_gmi_cloud_api_key",
      apiKeyPortalUrl = "https://console.gmicloud.ai/",
      freeCategory = ProviderFreeCategory.ONE_TIME_TRIAL,
      requiresCreditCard = false,
      freeTierSummary = "$50 free trial credit on GMI Inference Engine upon signup/approval.",
      howToGetApiSteps =
        listOf(
          "Sign up at console.gmicloud.ai to claim free inference trial credits.",
          "Open Inference Engine → API Keys and generate a key.",
          "Copy the key and paste it below.",
        ),
    ),
  )
