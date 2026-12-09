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
          "apk_url": "https://github.com/alexa-like/ShellPilot-Download/releases/download/v1.0.2/app-release.apk",
          "apk_sha256": "${"a".repeat(64)}",
          "release_notes": "Linux execution improvements"
        }
        """.trimIndent()
      )

    assertEquals("1.0.2", release.versionName)
    assertEquals(1_000_002L, release.versionCode)
    assertTrue(release.apkUrl.endsWith("/v1.0.2/app-release.apk"))
    assertEquals("Linux execution improvements", release.releaseNotes)
    assertEquals("a".repeat(64), release.apkSha256)
  }

  @Test
  fun parsesRollingBuildManifestWithCiVersionCodeAndMetadata() {
    val release =
      AppUpdateClient.parseReleaseManifest(
        """
        {
          "version_name": "1.0.6",
          "version_code": 2001000420,
          "build_number": 420,
          "release_tag": "app-build-420-1",
          "application_id": "com.shellpilot.app",
          "source_commit": "${"b".repeat(40)}",
          "signing_cert_sha256": "${"c".repeat(64)}",
          "apk_url": "https://github.com/alexa-like/ShellPilot-Download/releases/download/app-build-420-1/app-release.apk",
          "apk_sha256": "${"a".repeat(64)}",
          "release_notes": "Fixes and improvements"
        }
        """.trimIndent()
      )

    assertEquals("1.0.6", release.versionName)
    assertEquals(2_001_000_420L, release.versionCode)
    assertEquals(420L, release.buildNumber)
    assertEquals("app-build-420-1", release.releaseUrl.substringAfterLast('/'))
    assertEquals("b".repeat(40), release.sourceCommit)
    assertEquals("c".repeat(64), release.signingCertSha256)
  }

  @Test
  fun findsManifestInNewestReleaseWithBothUpdateAssets() {
    val manifestUrl =
      "https://github.com/alexa-like/ShellPilot-Download/releases/download/app-build-420-1/app-update.json"
    val url =
      AppUpdateClient.latestReleaseManifestUrl(
        """
        [
          {
            "tag_name":"v1.0.5",
            "draft":false,
            "published_at":"2026-12-08T13:52:02Z",
            "assets":[
              {"name":"app-release.apk"},
              {"name":"app-update.json","browser_download_url":"https://github.com/alexa-like/ShellPilot-Download/releases/download/v1.0.5/app-update.json"}
            ]
          },
          {"tag_name":"app-updates","draft":false,"published_at":"2026-12-08T15:38:09Z","assets":[]},
          {
            "tag_name":"app-build-420-1",
            "draft":false,
            "published_at":"2026-12-08T21:42:36Z",
            "assets":[
              {"name":"app-release.apk"},
              {"name":"app-update.json","browser_download_url":"$manifestUrl"}
            ]
          }
        ]
        """.trimIndent()
      )

    assertEquals(manifestUrl, url)
    assertEquals(
      "https://api.github.com/repos/alexa-like/ShellPilot-Download/releases?per_page=100",
      AppUpdateClient.LATEST_RELEASES_API_URL,
    )
  }

  @Test
  fun rejectsManifestAssetUrlThatDoesNotMatchItsReleaseTag() {
    val error =
      assertThrows(IllegalArgumentException::class.java) {
        AppUpdateClient.latestReleaseManifestUrl(
          """
          [
            {
              "tag_name":"app-build-420-1",
              "draft":false,
              "published_at":"2026-12-08T21:42:36Z",
              "assets":[
                {"name":"app-release.apk"},
                {"name":"app-update.json","browser_download_url":"https://example.com/manifest.json"}
              ]
            }
          ]
          """.trimIndent()
        )
      }

    assertTrue(error.message.orEmpty().contains("untrusted"))
  }

  @Test
  fun rejectsManifestWhoseApkDoesNotMatchItsVersion() {
    val error =
      assertThrows(IllegalArgumentException::class.java) {
        AppUpdateClient.parseReleaseManifest(
          """
          {
            "version_name": "1.0.2",
            "apk_url": "https://github.com/alexa-like/ShellPilot-Download/releases/download/v1.0.1/app-release.apk",
            "apk_sha256": "${"a".repeat(64)}"
          }
          """.trimIndent()
        )
      }

    assertTrue(error.message.orEmpty().contains("release channel"))
  }

  @Test
  fun rejectsRollingManifestWithUntrustedAssetQuery() {
    val error =
      assertThrows(IllegalArgumentException::class.java) {
        AppUpdateClient.parseReleaseManifest(
          """
          {
            "version_name": "1.0.6",
            "version_code": 2001000420,
            "release_tag": "app-build-420-1",
            "apk_url": "https://github.com/alexa-like/ShellPilot-Download/releases/download/app-build-420-1/app-release.apk?redirect=1",
            "apk_sha256": "${"a".repeat(64)}"
          }
          """.trimIndent()
        )
      }

    assertTrue(error.message.orEmpty().contains("trusted"))
  }
}
