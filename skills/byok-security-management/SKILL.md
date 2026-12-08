---
name: "byok-security-management"
description: >-
  Security architecture skill for Bring-Your-Own-Key (BYOK) credential management,
  Android KeyStore hardware encryption, EncryptedSharedPreferences, biometric lockouts,
  and in-memory secret zeroization.
---

# BYOK (Bring-Your-Own-Key) Security Architecture

This skill defines the security patterns and implementation rules for handling third-party AI provider API keys in a privacy-first, client-side application.

## 1. Zero Hardcoded Credentials
- Never hardcode API keys, client secrets, or private tokens in source code, APKs, or Git repositories.
- Use BYOK (Bring-Your-Own-Key) so each user enters their own private API keys directly into the app.

## 2. Hardware-Backed Encryption (Android KeyStore)
- Encrypt all stored API keys using the Android KeyStore provider with `AES/GCM/NoPadding`.
- Generate 256-bit AES master keys inside hardware security modules (TEE / StrongBox) when available.
- Use `EncryptedSharedPreferences` for provider configuration key-value storage.

## 3. In-Memory Zeroization
- Read keys as `CharArray` rather than immutable `String` where possible.
- Call `secretChars.fill('\u0000')` immediately after constructing HTTP authorization headers to erase plaintext keys from device RAM and prevent memory dump extraction.

## 4. UI Masking & Previews
- Never display full plaintext API keys in settings screens or logs.
- Show masked previews: first 4 characters and last 4 characters separated by ellipses (e.g., `sk-ant-••••••••••••••••••••3d8f`).
- Include a "Test Key" ping endpoint that validates credentials against live provider APIs before saving.

## 5. Biometric Lockout & Vault Security
- Protect sensitive credential management screens with `BiometricPrompt` (Class 3 strong biometric / fingerprint / face unlock).
- Automatically lock the credential vault when the app is placed in the background or device screen turns off.
