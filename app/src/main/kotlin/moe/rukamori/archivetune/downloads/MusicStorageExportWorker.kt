/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.utils.StreamClientUtils
import moe.rukamori.archivetune.utils.reportException
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.images.AndroidArtwork
import org.jaudiotagger.tag.reference.PictureTypes
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that exports a YouTube Music track as a standard tagged `.m4a` file
 * directly into the public `Music/ArchiveTune` folder using Android's MediaStore API.
 *
 * Pipeline:
 * 1. Resolve a direct M4A/AAC stream URL (preferring itag 140 / audio/mp4) via [M4aStreamResolver].
 * 2. Download in 8 MB HTTP Range chunks via OkHttp into a temporary file in [Context.getCacheDir].
 * 3. Embed Title, Artist, Album, and cover art metadata using JAudiotagger.
 * 4. Copy the tagged file into `Music/ArchiveTune` via MediaStore (`IS_PENDING` 1 -> 0).
 */
class MusicStorageExportWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun getForegroundInfo(): ForegroundInfo {
        ensureNotificationChannel()
        val songId = inputData.getString(KEY_SONG_ID).orEmpty()
        val title = inputData.getString(KEY_TITLE)?.takeIf { it.isNotBlank() } ?: songId
        val progressNotificationId = BASE_PROGRESS_NOTIFICATION_ID + (songId.hashCode() and 0x0FFF)
        return createForegroundInfo(
            notificationId = progressNotificationId,
            title = title,
            status = applicationContext.getString(R.string.export_notification_downloading),
            progress = 0,
            indeterminate = true,
        )
    }

    override suspend fun doWork(): Result =
        withContext(Dispatchers.IO) {
            val songId = inputData.getString(KEY_SONG_ID)?.takeIf { it.isNotBlank() }
                ?: return@withContext Result.failure()
            val title = inputData.getString(KEY_TITLE)?.takeIf { it.isNotBlank() } ?: songId
            val artist = inputData.getString(KEY_ARTIST).orEmpty().trim()
            val album = inputData.getString(KEY_ALBUM).orEmpty().trim()
            val thumbnailUrl = inputData.getString(KEY_THUMBNAIL_URL)?.takeIf { it.isNotBlank() }

            ensureNotificationChannel()
            val progressNotificationId = BASE_PROGRESS_NOTIFICATION_ID + (songId.hashCode() and 0x0FFF)
            val resultNotificationId = BASE_RESULT_NOTIFICATION_ID + (songId.hashCode() and 0x0FFF)

            setForeground(
                createForegroundInfo(
                    notificationId = progressNotificationId,
                    title = title,
                    status = applicationContext.getString(R.string.export_notification_downloading),
                    progress = 0,
                    indeterminate = true,
                ),
            )

            val tempFile = File(applicationContext.cacheDir, "export_${songId}_${System.currentTimeMillis()}.m4a")
            try {
                val resolvedStream = M4aStreamResolver.resolveM4aStream(videoId = songId).getOrThrow()

                Timber.tag(TAG).i(
                    "Exporting %s using itag=%d mimeType=%s bitrate=%d",
                    songId,
                    resolvedStream.format.itag,
                    resolvedStream.format.mimeType,
                    resolvedStream.format.bitrate,
                )

                val knownLength = resolvedStream.format.contentLength?.takeIf { it > 0L }
                downloadInChunks(
                    streamUrl = resolvedStream.streamUrl,
                    knownContentLength = knownLength,
                    destination = tempFile,
                    onProgress = { downloaded, total ->
                        val percent =
                            if (total != null && total > 0L) {
                                ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                        setForeground(
                            createForegroundInfo(
                                notificationId = progressNotificationId,
                                title = title,
                                status = applicationContext.getString(R.string.export_notification_downloading),
                                progress = percent,
                                indeterminate = total == null || total <= 0L,
                            ),
                        )
                    },
                )

                currentCoroutineContext().ensureActive()
                setForeground(
                    createForegroundInfo(
                        notificationId = progressNotificationId,
                        title = title,
                        status = applicationContext.getString(R.string.export_notification_tagging),
                        progress = 100,
                        indeterminate = true,
                    ),
                )

                embedMetadata(
                    audioFile = tempFile,
                    title = title,
                    artist = artist,
                    album = album,
                    thumbnailUrl = thumbnailUrl,
                )

                currentCoroutineContext().ensureActive()
                setForeground(
                    createForegroundInfo(
                        notificationId = progressNotificationId,
                        title = title,
                        status = applicationContext.getString(R.string.export_notification_saving),
                        progress = 100,
                        indeterminate = true,
                    ),
                )

                val displayName = buildDisplayName(artist = artist, title = title)
                saveToPublicMusicFolder(sourceFile = tempFile, displayName = displayName)

                showResultNotification(
                    notificationId = resultNotificationId,
                    title = title,
                    message = applicationContext.getString(R.string.export_notification_complete),
                )
                Result.success()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Exception) {
                Timber.tag(TAG).e(error, "Failed to export song %s to Music folder", songId)
                reportException(error)
                showResultNotification(
                    notificationId = resultNotificationId,
                    title = title,
                    message = applicationContext.getString(R.string.export_notification_failed),
                )
                Result.failure()
            } finally {
                if (tempFile.exists() && !tempFile.delete()) {
                    Timber.tag(TAG).w("Failed to delete temporary export file: %s", tempFile.absolutePath)
                }
            }
        }

    private suspend fun downloadInChunks(
        streamUrl: String,
        knownContentLength: Long?,
        destination: File,
        onProgress: suspend (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ) {
        val requestProfile = StreamClientUtils.resolveRequestProfile(streamUrl)
        var downloadedBytes = 0L
        var totalBytes = knownContentLength

        FileOutputStream(destination, false).use { output ->
            val buffer = ByteArray(IO_BUFFER_SIZE)
            var finished = false
            while (!finished) {
                currentCoroutineContext().ensureActive()
                if (totalBytes != null && downloadedBytes >= totalBytes) break

                val rangeEnd =
                    totalBytes?.let { minOf(downloadedBytes + CHUNK_SIZE_BYTES - 1L, it - 1L) }
                        ?: (downloadedBytes + CHUNK_SIZE_BYTES - 1L)

                val requestBuilder =
                    Request
                        .Builder()
                        .url(streamUrl)
                        .header("Range", "bytes=$downloadedBytes-$rangeEnd")
                StreamClientUtils.applyRequestProfile(requestBuilder, requestProfile)

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (response.code == HTTP_RANGE_NOT_SATISFIABLE && downloadedBytes > 0L) {
                        finished = true
                        return@use
                    }
                    if (!response.isSuccessful) {
                        throw IOException("HTTP ${response.code} while downloading audio chunk at offset $downloadedBytes")
                    }

                    if (totalBytes == null) {
                        totalBytes = parseTotalBytesFromContentRange(response.header("Content-Range"))
                            ?: response.body.contentLength().takeIf { response.code == HTTP_OK && it > 0L }
                    }

                    val input = response.body.byteStream()
                    var chunkBytesRead = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        chunkBytesRead += read
                        downloadedBytes += read
                    }

                    onProgress(downloadedBytes, totalBytes)

                    if (response.code == HTTP_OK || chunkBytesRead == 0L) {
                        finished = true
                    } else if (totalBytes == null && chunkBytesRead < CHUNK_SIZE_BYTES) {
                        finished = true
                    }
                }
            }
        }

        if (!destination.exists() || destination.length() <= 0L) {
            throw IOException("Downloaded audio stream was empty")
        }
    }

    private fun embedMetadata(
        audioFile: File,
        title: String,
        artist: String,
        album: String,
        thumbnailUrl: String?,
    ) {
        runCatching {
            TagOptionSingleton.getInstance().isAndroid = true
            val parsedFile = AudioFileIO.read(audioFile)
            val tag = parsedFile.tagOrCreateAndSetDefault

            tag.setField(FieldKey.TITLE, title)
            if (artist.isNotBlank()) {
                tag.setField(FieldKey.ARTIST, artist)
            }
            if (album.isNotBlank()) {
                tag.setField(FieldKey.ALBUM, album)
            }

            thumbnailUrl?.let { url ->
                fetchArtwork(url)?.let { (bytes, mimeType) ->
                    val artwork =
                        AndroidArtwork().apply {
                            binaryData = bytes
                            this.mimeType = mimeType
                            pictureType = PictureTypes.DEFAULT_ID
                        }
                    tag.deleteArtworkField()
                    tag.setField(artwork)
                }
            }

            parsedFile.commit()
        }.onFailure { error ->
            Timber.tag(TAG).w(error, "Failed to embed M4A metadata tags; exporting untagged stream")
        }
    }

    private fun fetchArtwork(url: String): Pair<ByteArray, String>? =
        runCatching {
            val request = Request.Builder().url(url).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val bytes = response.body.bytes()
                if (bytes.isEmpty()) return@runCatching null
                val rawContentType = response.header("Content-Type")?.substringBefore(';')?.trim()
                val mimeType =
                    when {
                        !rawContentType.isNullOrBlank() && rawContentType.startsWith("image/") -> rawContentType
                        bytes.size >= 4 &&
                            bytes[0] == 0x89.toByte() &&
                            bytes[1] == 0x50.toByte() &&
                            bytes[2] == 0x4E.toByte() &&
                            bytes[3] == 0x47.toByte() -> "image/png"
                        else -> "image/jpeg"
                    }
                bytes to mimeType
            }
        }.onFailure { error ->
            Timber.tag(TAG).w(error, "Failed to fetch cover art from %s", url)
        }.getOrNull()

    private fun saveToPublicMusicFolder(
        sourceFile: File,
        displayName: String,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = applicationContext.contentResolver
            val values =
                ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Audio.Media.MIME_TYPE, M4A_MIME_TYPE)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$EXPORT_SUBDIRECTORY")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }

            val uri =
                resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Failed to create MediaStore entry for $displayName")

            try {
                resolver.openOutputStream(uri)?.use { output ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(output)
                    }
                } ?: throw IOException("Failed to open OutputStream for $uri")

                values.clear()
                values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (error: Exception) {
                resolver.delete(uri, null, null)
                throw error
            }
        } else {
            @Suppress("DEPRECATION")
            val musicDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), EXPORT_SUBDIRECTORY)
            if (!musicDir.exists() && !musicDir.mkdirs()) {
                throw IOException("Failed to create directory: ${musicDir.absolutePath}")
            }
            val outputFile = File(musicDir, displayName)
            sourceFile.inputStream().use { input ->
                FileOutputStream(outputFile).use { output ->
                    input.copyTo(output)
                }
            }
            MediaScannerConnection.scanFile(
                applicationContext,
                arrayOf(outputFile.absolutePath),
                arrayOf(M4A_MIME_TYPE),
                null,
            )
        }
    }

    private fun ensureNotificationChannel() {
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        val channel =
            NotificationChannel(
                CHANNEL_ID,
                applicationContext.getString(R.string.export_notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = applicationContext.getString(R.string.export_notification_channel_desc)
                setShowBadge(false)
            }
        manager.createNotificationChannel(channel)
    }

    private fun createForegroundInfo(
        notificationId: Int,
        title: String,
        status: String,
        progress: Int,
        indeterminate: Boolean,
    ): ForegroundInfo {
        val notification: Notification =
            NotificationCompat
                .Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.download)
                .setContentTitle(title)
                .setContentText(status)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, progress, indeterminate)
                .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun showResultNotification(
        notificationId: Int,
        title: String,
        message: String,
    ) {
        val manager = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        val notification =
            NotificationCompat
                .Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(R.drawable.download)
                .setContentTitle(title)
                .setContentText(message)
                .setAutoCancel(true)
                .build()
        manager.notify(notificationId, notification)
    }

    companion object {
        private const val TAG = "MusicStorageExport"
        private const val CHANNEL_ID = "music_storage_export"
        private const val EXPORT_SUBDIRECTORY = "ArchiveTune"
        private const val M4A_MIME_TYPE = "audio/mp4"
        private const val CHUNK_SIZE_BYTES = 8L * 1024L * 1024L // 8 MB chunks to avoid YouTube throttling
        private const val IO_BUFFER_SIZE = 64 * 1024
        private const val HTTP_OK = 200
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val BASE_PROGRESS_NOTIFICATION_ID = 42_000
        private const val BASE_RESULT_NOTIFICATION_ID = 46_000
        private const val MAX_FILE_BASE_LENGTH = 180

        const val KEY_SONG_ID = "song_id"
        const val KEY_TITLE = "title"
        const val KEY_ARTIST = "artist"
        const val KEY_ALBUM = "album"
        const val KEY_THUMBNAIL_URL = "thumbnail_url"

        private val INVALID_FILENAME_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")
        private val CONTENT_RANGE_TOTAL_REGEX = Regex("""bytes\s+\d+-\d+/(\d+)""", RegexOption.IGNORE_CASE)

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient
                .Builder()
                .followRedirects(true)
                .followSslRedirects(true)
                .retryOnConnectionFailure(true)
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
        }

        internal fun parseTotalBytesFromContentRange(contentRange: String?): Long? {
            if (contentRange.isNullOrBlank()) return null
            return CONTENT_RANGE_TOTAL_REGEX
                .find(contentRange)
                ?.groupValues
                ?.getOrNull(1)
                ?.toLongOrNull()
                ?.takeIf { it > 0L }
        }

        internal fun buildDisplayName(
            artist: String,
            title: String,
        ): String {
            val cleanArtist = sanitizeFileName(artist)
            val cleanTitle = sanitizeFileName(title).ifBlank { "track" }
            val baseName =
                if (cleanArtist.isNotBlank()) {
                    "$cleanArtist - $cleanTitle"
                } else {
                    cleanTitle
                }.take(MAX_FILE_BASE_LENGTH).trim().trimEnd('.')
            return "$baseName.m4a"
        }

        private fun sanitizeFileName(value: String): String =
            value
                .replace(INVALID_FILENAME_CHARS, "_")
                .replace(Regex("""\s+"""), " ")
                .trim()
    }
}
