/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.os.SystemClock
import androidx.compose.runtime.Immutable
import androidx.media3.exoplayer.offline.Download
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import javax.inject.Inject
import kotlin.math.roundToInt

enum class DownloadMediaType {
    PLAYLIST,
    ALBUM,
    SONG,
}

@Immutable
data class DownloadEntryUiModel(
    val id: String,
    val title: String,
    val supportingText: String?,
    val thumbnailUrl: String?,
    val destinationRoute: String?,
    val playbackMetadata: MediaMetadata?,
    val durationSeconds: Int?,
    val songIds: List<String>,
    val totalCount: Int,
    val modifiedAtMs: Long,
    val progress: Float,
    val percent: Int,
    val speedBytesPerSecond: Long,
    val sizeBytes: Long,
    val paused: Boolean,
    val failed: Boolean,
    val children: List<DownloadEntryUiModel> = emptyList(),
)

@Immutable
data class DownloadSectionUiModel(
    val mediaType: DownloadMediaType,
    val entries: List<DownloadEntryUiModel>,
) {
    val songIds: List<String> = entries.flatMap(DownloadEntryUiModel::songIds).distinct()
    val paused: Boolean = entries.isNotEmpty() && entries.all(DownloadEntryUiModel::paused)
    val percent: Int =
        entries
            .map(DownloadEntryUiModel::progress)
            .average()
            .times(100)
            .roundToInt()
            .coerceIn(0, 100)
    val speedBytesPerSecond: Long = entries.sumOf(DownloadEntryUiModel::speedBytesPerSecond)
}

@Immutable
data class DownloadStorageSummary(
    val songCount: Int,
    val albumCount: Int,
    val playlistCount: Int,
    val bytes: Long,
)

@Immutable
data class DownloadQueueSummary(
    val songIds: List<String>,
    val failedSongIds: List<String>,
    val progress: Float,
    val speedBytesPerSecond: Long,
    val paused: Boolean,
) {
    val activeCount: Int = songIds.size
    val percent: Int = (progress * 100f).roundToInt().coerceIn(0, 100)
}

@Immutable
data class DownloadLibraryUiModel(
    val downloadedSections: List<DownloadSectionUiModel>,
    val progressSections: List<DownloadSectionUiModel>,
    val storage: DownloadStorageSummary,
    val queue: DownloadQueueSummary,
) {
    val isEmpty: Boolean = downloadedSections.isEmpty() && progressSections.isEmpty()
}

class ManageDownloadsUseCase
    @Inject
    constructor(
        private val repository: Media3DownloadRepository,
    ) {
        private val byteSamples = mutableMapOf<String, ByteSample>()

        fun observe(): Flow<DownloadLibraryUiModel> = repository.observeDownloads().map(::mapSnapshot).flowOn(Dispatchers.Default)

        fun pause(songIds: Collection<String>) = repository.pause(songIds)

        fun resume(songIds: Collection<String>) = repository.resume(songIds)

        fun remove(songIds: Collection<String>) = repository.remove(songIds)

        fun addToLibrary(songIds: Collection<String>) = repository.addToLibrary(songIds)

        private fun mapSnapshot(snapshot: DownloadRepositorySnapshot): DownloadLibraryUiModel {
            val now = SystemClock.elapsedRealtime()
            val speeds = calculateSpeeds(snapshot.downloads, now)
            val songsById = snapshot.songs.associateBy { it.song.id }
            val completedIds =
                snapshot.downloads.values
                    .filter { it.state == Download.STATE_COMPLETED }
                    .mapTo(mutableSetOf()) { it.request.id }
            val activeIds =
                snapshot.downloads.values
                    .filter { it.isVisibleInProgress() }
                    .mapTo(mutableSetOf()) { it.request.id }

            val albumSongIds =
                snapshot.songs
                    .mapNotNull { song ->
                        val albumId = song.album?.id ?: song.song.albumId
                        albumId?.let { it to song.song.id }
                    }.groupBy({ it.first }, { it.second })
            val playlistSongIds =
                snapshot.playlistSongMaps
                    .groupBy({ it.playlistId }, { it.songId })

            val downloadedSections =
                buildList {
                    buildPlaylistEntries(
                        snapshot = snapshot,
                        groupSongIds = playlistSongIds,
                        relevantIds = completedIds,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                        requireCompleted = true,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.PLAYLIST, it))
                    }
                    buildAlbumEntries(
                        snapshot = snapshot,
                        groupSongIds = albumSongIds,
                        relevantIds = completedIds,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                        requireCompleted = true,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.ALBUM, it))
                    }
                    buildSongEntries(
                        songIds = completedIds,
                        songsById = songsById,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.SONG, it))
                    }
                }

            val progressSections =
                buildList {
                    buildPlaylistEntries(
                        snapshot = snapshot,
                        groupSongIds = playlistSongIds,
                        relevantIds = activeIds,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                        requireCompleted = false,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.PLAYLIST, it))
                    }
                    buildAlbumEntries(
                        snapshot = snapshot,
                        groupSongIds = albumSongIds,
                        relevantIds = activeIds,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                        requireCompleted = false,
                        songsById = songsById,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.ALBUM, it))
                    }
                    buildSongEntries(
                        songIds = activeIds,
                        songsById = songsById,
                        downloads = snapshot.downloads,
                        speeds = speeds,
                    ).takeIf { it.isNotEmpty() }?.let {
                        add(DownloadSectionUiModel(DownloadMediaType.SONG, it))
                    }
                }

            val completedDownloads = snapshot.downloads.values.filter { it.state == Download.STATE_COMPLETED }
            val activeDownloads = snapshot.downloads.values.filter { it.isVisibleInProgress() }

            return DownloadLibraryUiModel(
                downloadedSections = downloadedSections,
                progressSections = progressSections,
                storage =
                    DownloadStorageSummary(
                        songCount = completedDownloads.size,
                        albumCount = downloadedSections.entryCount(DownloadMediaType.ALBUM),
                        playlistCount = downloadedSections.entryCount(DownloadMediaType.PLAYLIST),
                        bytes = completedDownloads.sumOf { it.bytesDownloaded.coerceAtLeast(0L) },
                    ),
                queue =
                    DownloadQueueSummary(
                        songIds = activeDownloads.map { it.request.id },
                        failedSongIds =
                            activeDownloads
                                .filter { it.state == Download.STATE_FAILED }
                                .map { it.request.id },
                        progress =
                            if (activeDownloads.isEmpty()) {
                                0f
                            } else {
                                activeDownloads.map { it.progressFraction() }.average().toFloat().coerceIn(0f, 1f)
                            },
                        speedBytesPerSecond = activeDownloads.sumOf { speeds[it.request.id] ?: 0L },
                        paused = activeDownloads.isNotEmpty() && activeDownloads.all { it.state.isPausedState() },
                    ),
            )
        }

        private fun buildPlaylistEntries(
            snapshot: DownloadRepositorySnapshot,
            groupSongIds: Map<String, List<String>>,
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            speeds: Map<String, Long>,
            requireCompleted: Boolean,
            songsById: Map<String, Song>,
        ): List<DownloadEntryUiModel> =
            snapshot.playlists
                .mapNotNull { playlist ->
                    val songIds = groupSongIds[playlist.id].orEmpty().distinct()
                    if (!songIds.isCollectionMatch(relevantIds, downloads, requireCompleted)) return@mapNotNull null
                    val completedSongIds = songIds.filter { it in relevantIds }
                    val children = if (requireCompleted) {
                        completedSongIds.mapNotNull { songId ->
                            val song = songsById[songId]
                            val download = downloads[songId] ?: return@mapNotNull null
                            buildEntry(
                                id = "song:$songId",
                                title = song?.song?.title ?: download.requestTitle(),
                                supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                                thumbnailUrl = song?.song?.thumbnailUrl,
                                destinationRoute = null,
                                playbackMetadata = song?.toMediaMetadata() ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                ),
                                durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                                songIds = listOf(songId),
                                downloads = downloads,
                                speeds = speeds,
                            )
                        }
                    } else {
                        emptyList()
                    }
                    buildEntry(
                        id = "playlist:${playlist.id}",
                        title = playlist.title,
                        supportingText = null,
                        thumbnailUrl = playlist.thumbnails.firstOrNull(),
                        destinationRoute =
                            playlist.playlist.browseId?.let { "online_playlist/$it" }
                                ?: "local_playlist/${playlist.id}",
                        playbackMetadata = null,
                        durationSeconds = null,
                        songIds = if (requireCompleted) completedSongIds else songIds,
                        downloads = downloads,
                        speeds = speeds,
                        children = children,
                    )
                }.sortedByDescending { entry -> entry.songIds.maxOfOrNull { downloads[it]?.updateTimeMs ?: 0L } ?: 0L }

        private fun buildAlbumEntries(
            snapshot: DownloadRepositorySnapshot,
            groupSongIds: Map<String, List<String>>,
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            speeds: Map<String, Long>,
            requireCompleted: Boolean,
            songsById: Map<String, Song>,
        ): List<DownloadEntryUiModel> =
            snapshot.albums
                .mapNotNull { album ->
                    val songIds = groupSongIds[album.id].orEmpty().distinct()
                    if (!songIds.isCollectionMatch(relevantIds, downloads, requireCompleted)) return@mapNotNull null
                    val completedSongIds = songIds.filter { it in relevantIds }
                    val children = if (requireCompleted) {
                        completedSongIds.mapNotNull { songId ->
                            val song = songsById[songId]
                            val download = downloads[songId] ?: return@mapNotNull null
                            buildEntry(
                                id = "song:$songId",
                                title = song?.song?.title ?: download.requestTitle(),
                                supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                                thumbnailUrl = song?.song?.thumbnailUrl,
                                destinationRoute = null,
                                playbackMetadata = song?.toMediaMetadata() ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                ),
                                durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                                songIds = listOf(songId),
                                downloads = downloads,
                                speeds = speeds,
                            )
                        }
                    } else {
                        emptyList()
                    }
                    buildEntry(
                        id = "album:${album.id}",
                        title = album.title,
                        supportingText = album.artists.joinToString { it.name }.ifBlank { null },
                        thumbnailUrl = album.thumbnailUrl,
                        destinationRoute = "album/${album.id}",
                        playbackMetadata = null,
                        durationSeconds = null,
                        songIds = if (requireCompleted) completedSongIds else songIds,
                        downloads = downloads,
                        speeds = speeds,
                        children = children,
                    )
                }.sortedByDescending { entry -> entry.songIds.maxOfOrNull { downloads[it]?.updateTimeMs ?: 0L } ?: 0L }

        private fun buildSongEntries(
            songIds: Set<String>,
            songsById: Map<String, Song>,
            downloads: Map<String, Download>,
            speeds: Map<String, Long>,
        ): List<DownloadEntryUiModel> =
            songIds
                .mapNotNull { songId ->
                    val download = downloads[songId] ?: return@mapNotNull null
                    val song = songsById[songId]
                    buildEntry(
                        id = "song:$songId",
                        title = song?.song?.title ?: download.requestTitle(),
                        supportingText = song?.artists?.joinToString { it.name }?.ifBlank { null },
                        thumbnailUrl = song?.song?.thumbnailUrl,
                        destinationRoute = null,
                        playbackMetadata =
                            song?.toMediaMetadata()
                                ?: MediaMetadata(
                                    id = songId,
                                    title = download.requestTitle(),
                                    artists = emptyList(),
                                    duration = -1,
                                ),
                        durationSeconds = song?.song?.duration?.takeIf { it > 0 },
                        songIds = listOf(songId),
                        downloads = downloads,
                        speeds = speeds,
                    )
                }.sortedByDescending { downloads[it.songIds.single()]?.updateTimeMs ?: 0L }

        private fun buildEntry(
            id: String,
            title: String,
            supportingText: String?,
            thumbnailUrl: String?,
            destinationRoute: String?,
            playbackMetadata: MediaMetadata?,
            durationSeconds: Int?,
            songIds: List<String>,
            downloads: Map<String, Download>,
            speeds: Map<String, Long>,
            children: List<DownloadEntryUiModel> = emptyList(),
        ): DownloadEntryUiModel {
            val entries = songIds.mapNotNull(downloads::get)
            val activeEntries = entries.filter { it.isVisibleInProgress() }
            val progress =
                songIds
                    .map { songId -> downloads[songId]?.progressFraction() ?: 0f }
                    .average()
                    .toFloat()
                    .coerceIn(0f, 1f)
            return DownloadEntryUiModel(
                id = id,
                title = title,
                supportingText = supportingText,
                thumbnailUrl = thumbnailUrl,
                destinationRoute = destinationRoute,
                playbackMetadata = playbackMetadata,
                durationSeconds = durationSeconds,
                songIds = songIds,
                totalCount = songIds.size,
                modifiedAtMs = entries.maxOfOrNull(Download::updateTimeMs) ?: 0L,
                progress = progress,
                percent = (progress * 100f).roundToInt().coerceIn(0, 100),
                speedBytesPerSecond = activeEntries.sumOf { speeds[it.request.id] ?: 0L },
                sizeBytes = entries.sumOf { it.bytesDownloaded.coerceAtLeast(0L) },
                paused = activeEntries.isNotEmpty() && activeEntries.all { it.state.isPausedState() },
                failed = activeEntries.any { it.state == Download.STATE_FAILED },
                children = children,
            )
        }

        private fun calculateSpeeds(
            downloads: Map<String, Download>,
            now: Long,
        ): Map<String, Long> {
            byteSamples.keys.retainAll(downloads.keys)
            return downloads.mapValues { (songId, download) ->
                val previous = byteSamples[songId]
                val currentBytes = download.bytesDownloaded.coerceAtLeast(0L)
                if (download.state != Download.STATE_DOWNLOADING || previous == null || currentBytes < previous.bytes) {
                    byteSamples[songId] = ByteSample(currentBytes, now, 0L)
                    return@mapValues 0L
                }

                if (currentBytes == previous.bytes) {
                    return@mapValues if (now - previous.timestampMs <= SPEED_SAMPLE_HOLD_MS) {
                        previous.speedBytesPerSecond
                    } else {
                        0L
                    }
                }

                val elapsedMs = (now - previous.timestampMs).coerceAtLeast(1L)
                val downloadedBytes = currentBytes - previous.bytes
                val speed = downloadedBytes * 1_000L / elapsedMs
                byteSamples[songId] = ByteSample(currentBytes, now, speed)
                speed
            }
        }

        private fun List<String>.isCollectionMatch(
            relevantIds: Set<String>,
            downloads: Map<String, Download>,
            requireCompleted: Boolean,
        ): Boolean {
            if (size < MIN_COLLECTION_SIZE || none(relevantIds::contains)) return false
            return if (requireCompleted) {
                any { downloads[it]?.state == Download.STATE_COMPLETED }
            } else {
                all { downloads[it]?.state?.isTrackedState() == true }
            }
        }

        private fun List<DownloadSectionUiModel>.entryCount(mediaType: DownloadMediaType): Int =
            firstOrNull { it.mediaType == mediaType }?.entries?.size ?: 0

        private fun Download.progressFraction(): Float =
            if (state == Download.STATE_COMPLETED) {
                1f
            } else {
                percentDownloaded.takeIf { it >= 0f }?.div(100f) ?: 0f
            }

        private fun Download.requestTitle(): String = request.data.toString(Charsets.UTF_8).ifBlank { request.id }

        private fun Download.isVisibleInProgress(): Boolean = state.isProgressState()

        private fun Int.isTrackedState(): Boolean = this == Download.STATE_COMPLETED || isProgressState()

        private fun Int.isProgressState(): Boolean =
            this == Download.STATE_QUEUED ||
                this == Download.STATE_DOWNLOADING ||
                this == Download.STATE_RESTARTING ||
                this == Download.STATE_STOPPED ||
                this == Download.STATE_FAILED

        private fun Int.isPausedState(): Boolean = this == Download.STATE_STOPPED || this == Download.STATE_FAILED

        private data class ByteSample(
            val bytes: Long,
            val timestampMs: Long,
            val speedBytesPerSecond: Long,
        )

        private companion object {
            const val MIN_COLLECTION_SIZE = 2
            const val SPEED_SAMPLE_HOLD_MS = 2_500L
        }
    }
