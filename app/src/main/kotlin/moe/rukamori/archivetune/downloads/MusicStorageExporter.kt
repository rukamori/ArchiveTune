/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import android.content.Context
import android.widget.Toast
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import moe.rukamori.archivetune.R

/**
 * Enqueues a WorkManager export job that saves a song as a tagged `.m4a` file
 * in Android's public `Music/ArchiveTune` folder via MediaStore.
 */
object MusicStorageExporter {
    fun enqueue(
        context: Context,
        songId: String,
        title: String,
        artist: String?,
        album: String?,
        thumbnailUrl: String?,
    ) {
        val inputData =
            workDataOf(
                MusicStorageExportWorker.KEY_SONG_ID to songId,
                MusicStorageExportWorker.KEY_TITLE to title,
                MusicStorageExportWorker.KEY_ARTIST to artist.orEmpty(),
                MusicStorageExportWorker.KEY_ALBUM to album.orEmpty(),
                MusicStorageExportWorker.KEY_THUMBNAIL_URL to thumbnailUrl.orEmpty(),
            )

        val request =
            OneTimeWorkRequestBuilder<MusicStorageExportWorker>()
                .setInputData(inputData)
                .setConstraints(
                    Constraints
                        .Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                ).setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .addTag(WORK_TAG)
                .build()

        WorkManager
            .getInstance(context.applicationContext)
            .enqueueUniqueWork(
                uniqueWorkName(songId),
                ExistingWorkPolicy.KEEP,
                request,
            )

        Toast
            .makeText(
                context,
                context.getString(R.string.saving_to_music_folder),
                Toast.LENGTH_SHORT,
            ).show()
    }

    private fun uniqueWorkName(songId: String): String = "music_storage_export_$songId"

    private const val WORK_TAG = "music_storage_export"
}
