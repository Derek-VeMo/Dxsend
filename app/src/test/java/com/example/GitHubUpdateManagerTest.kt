package com.example

import com.example.update.GitHubUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GitHubUpdateManagerTest {

    @Test
    fun normalizeRepoHandlesUrlsAndSlugs() {
        assertEquals("pancho/nubelocal", GitHubUpdateManager.normalizeRepo("pancho/nubelocal"))
        assertEquals("pancho/nubelocal", GitHubUpdateManager.normalizeRepo("https://github.com/pancho/nubelocal"))
        assertEquals("pancho/nubelocal", GitHubUpdateManager.normalizeRepo("https://github.com/pancho/nubelocal.git/"))
        assertEquals("", GitHubUpdateManager.normalizeRepo("not a valid repo"))
    }

    @Test
    fun versionComparisonDetectsNewerGitHubReleases() {
        assertTrue(GitHubUpdateManager.isRemoteVersionNewer("v1.0.1", currentTag = "v1.0", currentVersionName = "1.0"))
        assertTrue(GitHubUpdateManager.isRemoteVersionNewer("v1.0.5", currentTag = "v1.0.2", currentVersionName = "1.0.2"))
        assertTrue(GitHubUpdateManager.isRemoteVersionNewer("v2.0", currentTag = "v1.9.9", currentVersionName = "1.9.9"))
        assertFalse(GitHubUpdateManager.isRemoteVersionNewer("v1.0.2", currentTag = "v1.0.2", currentVersionName = "1.0.2"))
        assertFalse(GitHubUpdateManager.isRemoteVersionNewer("v1.0.1", currentTag = "v1.0.3", currentVersionName = "1.0.3"))
    }

    @Test
    fun updateComparisonUsesVersionCodeAndBuildSha() {
        assertTrue(
            GitHubUpdateManager.isRemoteUpdateNewer(
                remoteVersionCode = 1005,
                remoteTag = "v1.0.4",
                remoteBuildSha = "abc1234",
                currentVersionCode = 1004,
                currentTag = "v1.0.4",
                currentVersionName = "1.0.4",
                currentBuildSha = "abc1234"
            )
        )
        assertTrue(
            GitHubUpdateManager.isRemoteUpdateNewer(
                remoteVersionCode = 1005,
                remoteTag = "v1.0.5",
                remoteBuildSha = "def5678",
                currentVersionCode = 1005,
                currentTag = "v1.0.5",
                currentVersionName = "1.0.5",
                currentBuildSha = "abc1234"
            )
        )
        assertFalse(
            GitHubUpdateManager.isRemoteUpdateNewer(
                remoteVersionCode = 1005,
                remoteTag = "v1.0.5",
                remoteBuildSha = "abc1234",
                currentVersionCode = 1005,
                currentTag = "v1.0.5",
                currentVersionName = "1.0.5",
                currentBuildSha = "abc1234"
            )
        )
    }

    @Test
    fun parseVersionJsonReadsExpectedMetadata() {
        val sample = """
            {
              "tagName": "v1.0.9",
              "versionCode": 1009,
              "versionName": "1.0.9+deadbee",
              "buildSha": "deadbee",
              "apkName": "app-debug.apk",
              "apkUrl": "https://github.com/Derek-VeMo/Dxsend/releases/download/v1.0.9/app-debug.apk",
              "apkSize": 24192956,
              "notes": "Mejora de firma"
            }
        """.trimIndent()
        val parsed = GitHubUpdateManager.parseVersionJson(sample, "Derek-VeMo/Dxsend")
        assertNotNull(parsed)
        assertEquals("v1.0.9", parsed?.tagName)
        assertEquals(1009, parsed?.versionCode)
        assertEquals("deadbee", parsed?.buildSha)
        assertEquals("app-debug.apk", parsed?.apkName)
        assertEquals(24192956L, parsed?.apkSizeBytes)
    }
}
