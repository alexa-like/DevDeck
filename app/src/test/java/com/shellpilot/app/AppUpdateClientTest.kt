package com.shellpilot.app

import com.shellpilot.app.data.update.AppUpdateClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.runner.RunWith
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateClientTest {
  @Test
  fun comparesNumericVersionsByComponent() {
    assertTrue(AppUpdateClient.isNewerVersion("1.0.10", "1.0.9"))
    assertTrue(AppUpdateClient.isNewerVersion("1.1", "1.0.99"))
    assertFalse(AppUpdateClient.isNewerVersion("1.0", "1.0.0"))
    assertFalse(AppUpdateClient.isNewerVersion("1.0-beta", "1.0"))
  }

  @Test
  fun mapsReleaseVersionsToAndroidVersionCodes() {
    assertEquals(1_000_001L, AppUpdateClient.versionCodeFor("1.0.1"))
    assertEquals(1_001_000L, AppUpdateClient.versionCodeFor("1.1"))
    assertEquals(2_000_999_999L, AppUpdateClient.versionCodeFor("2000.999.999"))
    assertNull(AppUpdateClient.versionCodeFor("2001.0.0"))
    assertNull(AppUpdateClient.versionCodeFor("1.1000.0"))
    assertNull(AppUpdateClient.versionCodeFor("v1.0.1"))
  }

  @Test
  fun parsesUpdateManifestWithPinnedReleaseAssetAndChecksum() {
    val release =
      AppUpdateClient.parseReleaseManifest(
        """
        {
          "version_name": "1.0.2",
          "apk_url": "https://github.com/alexa-like/ShellPilot/releases/download/v1.0.2/app-debug.apk",
          "apk_sha256": "${"a".repeat(64)}",
          "release_notes": "Linux execution improvements"
        }
        """.trimIndent()
      )

    assertEquals("1.0.2", release.versionName)
    assertEquals(1_000_002L, release.versionCode)
    assertTrue(release.apkUrl.endsWith("/v1.0.2/app-debug.apk"))
    assertEquals("Linux execution improvements", release.releaseNotes)
    assertEquals("a".repeat(64), release.apkSha256)
  }

  @Test
  fun rejectsManifestWhoseApkDoesNotMatchItsVersion() {
    val error =
      assertThrows(IllegalArgumentException::class.java) {
        AppUpdateClient.parseReleaseManifest(
          """
          {
            "version_name": "1.0.2",
            "apk_url": "https://github.com/alexa-like/ShellPilot/releases/download/v1.0.1/app-debug.apk",
            "apk_sha256": "${"a".repeat(64)}"
          }
          """.trimIndent()
        )
      }

    assertTrue(error.message.orEmpty().contains("tag does not match"))
  }
}
