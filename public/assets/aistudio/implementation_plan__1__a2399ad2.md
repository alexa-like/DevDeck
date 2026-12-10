# Implementation Plan - JARVIS Assistant System (Revised)

## Proposed Changes

### 1. Domain Models & Permissions (`JarvisModels.kt`)
- Create `JarvisPermissionTier` (`BASIC`, `MID`, `CRITICAL`) with auto-execution support for pre-approved tiers.
- Create `JarvisState` (`IDLE`, `LISTENING`, `THINKING`, `SPEAKING`, `EXECUTING`).
- Create `JarvisRequest`, `JarvisResponse`, and conversational message models (`JarvisMessage`).

### 2. JARVIS Engine & Voice Synthesis (`JarvisEngine.kt`)
- Implement Android `SpeechRecognizer` and `TextToSpeech` integration for wake word / speech input and verbal responses.
- Implement AI brain processing using `AgentLlmClient` to interpret operator requests, generate execution plans, and invoke workspace tools.
- Implement tiered permission validation logic (`JarvisPermissionGate`) allowing automatic execution for pre-approved tiers.

### 3. Floating HUD Indicator & Gemini-Style UI Overlay (`JarvisOverlay.kt`, `JarvisSettingsPane.kt`)
- Add a **floating action / status icon** (`JarvisFloatingHud`) that dynamically animates and displays what the agent is currently doing (e.g. "Listening...", "Reasoning...", "Executing plan...").
- Add a **Google Gemini-style conversational chat overlay** where user queries and JARVIS responses appear in sleek alternating chat bubbles with audio playback and voice input toggles.
- Add dedicated JARVIS configuration under Settings (`JarvisSettingsPane`) to configure wake word, voice synthesis speed, and pre-approved permission tiers.

## Verification Plan
- Compile applet with `compile_applet`.
- Run unit tests to verify permission gating, TTS/STT bindings, floating HUD state changes, and chat interactions.
