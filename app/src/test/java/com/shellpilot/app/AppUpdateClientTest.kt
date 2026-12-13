package com.shellpilot.app

import com.shellpilot.app.data.update.AppUpdateClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateClientTest {
  @Test
  fun comparesNumericVersionsByComponent() {
    assertTrue(AppUpdateClient.isNewerVersion("1.0.10", "1.0.9"))
    assertTrue(AppUpdateClient.isNewerVersion("1.1", "1.0.99"))
    assertFalse(AppUpdateClient.isNewerVersion("1.0", "1.0.0"))
    assertFalse(AppUpdateClient.isNewerVersion("1.0-beta", "1.0"))
  }

  @Test
  fun mapsVersionsToAndroidVersionCodes() {
    assertEquals(1_000_001L, AppUpdateClient.versionCodeFor("1.0.1"))
    assertEquals(1_001_000L, AppUpdateClient.versionCodeFor("1.1"))
    assertEquals(2_000_999_999L, AppUpdateClient.versionCodeFor("2000.999.999"))
    assertEquals(null, AppUpdateClient.versionCodeFor("2001.0.0"))
    assertEquals(null, AppUpdateClient.versionCodeFor("1.1000.0"))
    assertEquals(null, AppUpdateClient.versionCodeFor("1.0-beta"))
  }

  @Test
  fun parsesVersionedDevDeckBetaManifest() {
    val release = AppUpdateClient.parseReleaseManifest(validManifest())

    assertEquals("1.0.6", release.versionName)
    assertEquals(2_000_000_420L, release.versionCode)
    assertEquals(420L, release.buildNumber)
    assertEquals("DevDeck-Beta-v1.0.6-build-420.apk", release.apkFileName)
    assertEquals("https://github.com/alexa-like/DevDeck/releases/tag/devdeck-beta-build-420", release.releaseUrl)
    assertEquals("Fixes and improvements", release.releaseNotes)
    assertTrue(release.apkUrl.endsWith("/devdeck-beta-build-420/${release.apkFileName}"))
  }

  @Test
  fun rejectsManifestWithUntrustedApkPathOrSigningCertificate() {
    assertThrows(IllegalArgumentException::class.java) {
      AppUpdateClient.parseReleaseManifest(
        validManifest().replace(
          "https://github.com/alexa-like/DevDeck/",
          "https://github.com/attacker/DevDeck/",
        )
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      AppUpdateClient.parseReleaseManifest(
        validManifest().replace(
          AppUpdateClient.EXPECTED_RELEASE_CERT_SHA256,
          "0".repeat(64),
        )
      )
    }
  }

  @Test
  fun findsNewestPublishedReleaseWithBothUpdateAssets() {
    val manifestUrl =
      "https://github.com/alexa-like/DevDeck/releases/download/devdeck-beta-build-420/app-update.json"
    val body =
      """
      [
        {
          "tag_name":"devdeck-beta-build-419",
          "draft":false,
          "published_at":"2026-12-12T12:00:00Z",
          "assets":[
            {"name":"DevDeck-Beta-v1.0.6-build-419.apk"},
            {"name":"app-update.json","browser_download_url":"https://github.com/alexa-like/DevDeck/releases/download/devdeck-beta-build-419/app-update.json"}
          ]
        },
        {
          "tag_name":"devdeck-beta-build-420",
          "draft":false,
          "published_at":"2026-12-13T12:00:00Z",
          "assets":[
            {"name":"DevDeck-Beta-v1.0.6-build-420.apk"},
            {"name":"app-update.json","browser_download_url":"$manifestUrl"}
          ]
        }
      ]
      """.trimIndent()

    assertEquals(manifestUrl, AppUpdateClient.latestReleaseManifestUrl(body))
  }

  private fun validManifest(): String =
    """
    {
      "version_name": "1.0.6",
      "version_code": 2000000420,
      "build_number": 420,
      "application_id": "com.shellpilot.app",
      "release_tag": "devdeck-beta-build-420",
      "source_commit": "${"a".repeat(40)}",
      "signing_cert_sha256": "${AppUpdateClient.EXPECTED_RELEASE_CERT_SHA256}",
      "apk_name": "DevDeck-Beta-v1.0.6-build-420.apk",
      "apk_url": "https://github.com/alexa-like/DevDeck/releases/download/devdeck-beta-build-420/DevDeck-Beta-v1.0.6-build-420.apk",
      "apk_sha256": "${"b".repeat(64)}",
      "release_notes": "Fixes and improvements"
    }
    """.trimIndent()
}
