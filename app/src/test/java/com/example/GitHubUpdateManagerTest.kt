package com.example

import com.example.update.GitHubUpdateManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
}
