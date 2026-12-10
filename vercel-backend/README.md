# ShellPilot Vercel Serverless Backend

This lightweight backend lives inside the ShellPilot repository and deploys cleanly on a free **Vercel Hobby** plan with **zero required AI API keys** and **zero billing databases**.

## What It Hosts

1. **Capabilities Discovery (`GET /api/capabilities`)**
   Tells the Android client whether optional Vercel OAuth PKCE relay is configured (`oauthEnabled`). When unconfigured, ShellPilot hides OAuth cleanly and uses its universal Guided Vercel Token flow (compatible with all Personal Hobby non-team and Team accounts).
2. **Live Keyless Provider Catalog (`GET /api/catalog`)**
   Publishes verified free no-API-key-needed endpoints and active text/vision/tool model IDs (`Pollinations`, `Kilo Gateway Free`, `AI Horde`) so the Android app adapts immediately without waiting for an APK update. Keyless AI requests still run **directly from each user's device**, so every user relies strictly on their own provider-end limits at **$0 cost** to the app creator.
3. **Shared Model Health Telemetry (`GET /api/health`, `POST /api/telemetry`)**
   Accepts strictly sanitized anonymous pings (`{ providerId, modelId, ok, httpStatus, latencyMs }` — zero prompts, keys, or user identifiers) to compute rolling success rates, median latency, and trust adjustments across keyless models.
4. **Optional Vercel OAuth Relay (`GET /api/auth/vercel/start`, `GET /api/auth/vercel/callback`, `POST /api/auth/vercel/exchange`)**
   Stateless PKCE `S256` relay for Vercel OAuth if `VERCEL_OAUTH_CLIENT_ID` and `VERCEL_OAUTH_CLIENT_SECRET` are set. User Vercel tokens are returned once over HTTPS directly to Android Keystore and are never stored server-side.

## Deploy to Vercel

```bash
cd vercel-backend
npx vercel deploy --prod
```

Then set `SHELLPILOT_BACKEND_URL=https://your-project.vercel.app` in your root `.env` (or paste it inside ShellPilot under **Settings -> LLM Providers & Usage -> Shared Backend**).

## Run Tests

```bash
cd vercel-backend
npm test
```
