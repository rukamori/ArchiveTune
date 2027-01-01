/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import androidx.media3.exoplayer.offline.Download
import moe.rukamori.archivetune.db.entities.SongEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class DownloadedSongLibraryPolicyTest {
    @Test
    fun completedRemoteSongWithoutLibraryMembership_isAdded() {
        assertTrue(
            shouldAddDownloadedSongToLibrary(
                Download.STATE_COMPLETED,
                SongEntity(id = "remote-song", title = "Remote song"),
            ),
        )
    }

    @Test
    fun incompleteDownload_isNotAdded() {
        assertFalse(
            shouldAddDownloadedSongToLibrary(
                Download.STATE_DOWNLOADING,
                SongEntity(id = "remote-song", title = "Remote song"),
            ),
        )
    }

    @Test
    fun localSong_isNotAdded() {
        assertFalse(
            shouldAddDownloadedSongToLibrary(
                Download.STATE_COMPLETED,
                SongEntity(id = "local:1", title = "Local song", isLocal = true),
            ),
        )
    }

    @Test
    fun existingLibraryMembership_isPreserved() {
        val addedAt = LocalDateTime.of(2026, 12, 1, 12, 0)
        assertFalse(
            shouldAddDownloadedSongToLibrary(
                Download.STATE_COMPLETED,
                SongEntity(id = "remote-song", title = "Remote song", inLibrary = addedAt),
            ),
        )
    }

    @Test
    fun missingSongMetadata_isNotAdded() {
        assertFalse(shouldAddDownloadedSongToLibrary(Download.STATE_COMPLETED, null))
    }
}
