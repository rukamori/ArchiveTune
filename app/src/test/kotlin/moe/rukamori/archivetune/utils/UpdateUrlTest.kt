/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.utils

import moe.rukamori.archivetune.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateUrlTest {
    @Test
    fun missingApkOpensTaggedRelease() {
        val tag = "preview-16.1.0"
        val page = "https://github.com/${BuildConfig.RELEASE_GITHUB_OWNER}/${BuildConfig.RELEASE_GITHUB_REPO}/releases/tag/$tag"
        val release = ReleaseInfo(tag, tag, null, "", page)

        val notificationUrl = if (BuildConfig.UPDATER_AVAILABLE && BuildConfig.DISTRIBUTION in listOf("gms", "foss")) page else ""
        assertEquals(notificationUrl, Updater.getLatestDownloadUrl(tag, null))
        assertEquals(page, Updater.getReleaseDownloadUrl(release))
    }
}
