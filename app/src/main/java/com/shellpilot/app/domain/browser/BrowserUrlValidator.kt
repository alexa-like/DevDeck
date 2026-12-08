package com.shellpilot.app.domain.browser

import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

sealed interface ValidatedBrowserTarget {
  data class Allowed(val url: String) : ValidatedBrowserTarget
  data class Blocked(val reason: String, val attempted: String) : ValidatedBrowserTarget
}

object BrowserUrlValidator {
  private val ALLOWED_SCHEMES = setOf("http", "https")
  private val SCHEME_REGEX = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):(.*)$")
  private val LOCAL_HOST_PREFIXES = setOf("localhost", "127.0.0.1", "0.0.0.0", "10.0.2.2", "::1", "[::1]")

  fun normalizeAddressBarInput(rawInput: String): ValidatedBrowserTarget {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty()) {
      return ValidatedBrowserTarget.Blocked(
        reason = "Enter a website address or search query.",
        attempted = rawInput,
      )
    }

    val schemeMatch = SCHEME_REGEX.matchEntire(trimmed)
    if (schemeMatch != null) {
      val candidateScheme = schemeMatch.groupValues[1].lowercase(Locale.US)
      val rest = schemeMatch.groupValues[2]
      // Note: "localhost:8000" matches SCHEME_REGEX with scheme="localhost"! Distinguish host:port from real scheme.
      val looksLikeHostPort =
        candidateScheme == "localhost" && rest.startsWithAnyDigitOrSlash()
      if (!looksLikeHostPort) {
        return validateNavigationUrl(trimmed)
      }
    }

    val isSearchQuery =
      trimmed.contains(' ') ||
        (!trimmed.contains('.') && !isLocalAddress(trimmed))

    val candidateUrl =
      when {
        isSearchQuery -> {
          val encoded = URLEncoder.encode(trimmed, StandardCharsets.UTF_8.name())
          "https://www.google.com/search?q=$encoded"
        }
        isLocalAddress(trimmed) -> "http://$trimmed"
        else -> "https://$trimmed"
      }

    return validateNavigationUrl(candidateUrl)
  }

  fun validateNavigationUrl(rawUrl: String): ValidatedBrowserTarget {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) {
      return ValidatedBrowserTarget.Blocked("Empty URL is not permitted.", rawUrl)
    }
    if (trimmed == "about:blank") {
      return ValidatedBrowserTarget.Allowed("about:blank")
    }

    val parsed =
      runCatching { URI(trimmed) }.getOrNull()
        ?: return ValidatedBrowserTarget.Blocked("Malformed URL syntax.", rawUrl)

    val scheme = parsed.scheme?.lowercase(Locale.US).orEmpty()
    if (scheme !in ALLOWED_SCHEMES) {
      val label = scheme.ifBlank { "unknown" }
      return ValidatedBrowserTarget.Blocked(
        reason = "Blocked unsupported URL scheme '$label:'. Only HTTPS and HTTP are allowed.",
        attempted = rawUrl,
      )
    }

    val host = parsed.host?.lowercase(Locale.US).orEmpty()
    if (host.isBlank()) {
      return ValidatedBrowserTarget.Blocked(
        reason = "URL is missing a valid host.",
        attempted = rawUrl,
      )
    }

    return ValidatedBrowserTarget.Allowed(trimmed)
  }

  fun isLocalHostUrl(url: String): Boolean {
    val host = runCatching { URI(url).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
    return host in LOCAL_HOST_PREFIXES
  }

  private fun isLocalAddress(rawHostOrPath: String): Boolean {
    val hostPart = rawHostOrPath.substringBefore('/').substringBefore(':').lowercase(Locale.US)
    return hostPart in LOCAL_HOST_PREFIXES || hostPart.endsWith(".local")
  }

  private fun String.startsWithAnyDigitOrSlash(): Boolean {
    if (isEmpty()) return false
    return this[0].isDigit() || this[0] == '/'
  }
}
