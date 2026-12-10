package com.shellpilot.app.data.browser

import android.content.Context
import java.io.File

/**
 * Sanitizes Android WebView internal cached files (e.g. corrupted or unsigned
 * variations seeds in app_webview) prior to Chromium engine initialization.
 * Prevents "ERROR:variations_seed_loader.cc: Seed missing signature" log warnings.
 */
object WebViewSanitizer {
  fun sanitize(context: Context) {
    runCatching {
      val candidates =
        listOfNotNull(
          context.filesDir?.parentFile,
          runCatching { context.dataDir }.getOrNull(),
          context.applicationInfo?.dataDir?.let { File(it) },
        ).distinct()
      for (dataDir in candidates) {
        if (dataDir.exists()) {
          val appWebviewDir = File(dataDir, "app_webview")
          if (appWebviewDir.exists() && appWebviewDir.isDirectory) {
            val files = appWebviewDir.listFiles { _, name ->
              name.startsWith("variations_seed") || name.startsWith("variations_stamp")
            }
            files?.forEach { file ->
              runCatching { file.delete() }
            }
          }
        }
      }
    }
  }
}
