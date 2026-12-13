/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import androidx.media3.exoplayer.offline.Download
import moe.rukamori.archivetune.db.entities.SongEntity

internal fun shouldAddDownloadedSongToLibrary(
    downloadState: Int,
    song: SongEntity?,
): Boolean =
    downloadState == Download.STATE_COMPLETED &&
        song != null &&
        !song.isLocal &&
        song.inLibrary == null
