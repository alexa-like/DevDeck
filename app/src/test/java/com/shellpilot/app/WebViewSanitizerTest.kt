package com.shellpilot.app

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.shellpilot.app.data.browser.WebViewSanitizer
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebViewSanitizerTest {
  @get:Rule val tempFolder = TemporaryFolder()

  @Test
  fun `webViewSanitizer deletes corrupted or unsigned variations seed files before WebView loads`() {
    val baseApp = ApplicationProvider.getApplicationContext<Application>()
    val isolatedFiles = tempFolder.newFolder("files_dir")
    val dataDir = isolatedFiles.parentFile!!
    val webViewDir = File(dataDir, "app_webview").apply { mkdirs() }

    val seedFile = File(webViewDir, "variations_seed").apply { writeBytes(byteArrayOf()) }
    val seedNewFile = File(webViewDir, "variations_seed_new").apply { writeText("corrupt_or_unsigned_seed") }
    val stampFile = File(webViewDir, "variations_stamp").apply { writeText("12345") }
    val innocentCache = File(webViewDir, "local_storage.db").apply { writeText("data") }

    val testContext =
      object : ContextWrapper(baseApp) {
        override fun getFilesDir(): File = isolatedFiles
      }

    assertTrue(seedFile.exists())
    assertTrue(seedNewFile.exists())
    assertTrue(stampFile.exists())
    assertTrue(innocentCache.exists())

    WebViewSanitizer.sanitize(testContext)

    assertFalse("Empty/unsigned variations_seed must be deleted", seedFile.exists())
    assertFalse("Unfinished variations_seed_new must be deleted", seedNewFile.exists())
    assertFalse("variations_stamp must be deleted", stampFile.exists())
    assertTrue("Unrelated webview storage must be preserved", innocentCache.exists())
  }
}
