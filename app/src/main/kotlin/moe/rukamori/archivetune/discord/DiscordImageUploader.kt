/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.discord

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import java.io.FileDescriptor
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

object DiscordImageUploader {
    private const val UPLOAD_ENDPOINT = "https://catbox.moe/user/api.php"
    private const val UPLOAD_HOST = "files.catbox.moe"
    private const val MAX_DIMENSION_PX = 1024
    private const val MAX_DECODE_PIXELS = 8_000_000L
    private const val MAX_UPLOAD_BYTES = 2 * 1024 * 1024
    private const val INITIAL_JPEG_QUALITY = 92
    private const val MIN_JPEG_QUALITY = 60
    private const val JPEG_QUALITY_STEP = 8

    private val client =
        OkHttpClient
            .Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

    suspend fun upload(
        context: Context,
        uri: Uri,
    ): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val image = encodeImage(context, uri)
                ensureActive()
                Result.success(uploadImage(image))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun uploadImage(image: EncodedImage): String {
        val body =
            MultipartBody
                .Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("reqtype", "fileupload")
                .addFormDataPart(
                    name = "fileToUpload",
                    filename = "archivetune_discord_${System.currentTimeMillis()}.${image.extension}",
                    body = image.bytes.toRequestBody(image.mimeType.toMediaType()),
                ).build()

        val request =
            Request
                .Builder()
                .url(UPLOAD_ENDPOINT)
                .post(body)
                .build()

        client.newCall(request).execute().use { response ->
            val responseText = response.body.string().trim()
            if (!response.isSuccessful) {
                throw IOException("Image upload failed (HTTP ${response.code})")
            }
            val uploadedUrl = responseText.toHttpUrlOrNull()
            if (uploadedUrl == null || !uploadedUrl.isHttps || uploadedUrl.host != UPLOAD_HOST) {
                throw IOException("Image host returned an unexpected response")
            }
            return uploadedUrl.toString()
        }
    }

    private fun encodeImage(
        context: Context,
        uri: Uri,
    ): EncodedImage {
        val decoded =
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                val fileDescriptor = descriptor.fileDescriptor
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFileDescriptor(fileDescriptor, null, options)
                require(options.outWidth > 0 && options.outHeight > 0) { "Selected file is not a valid image" }

                var sampleSize = 1
                while (
                    options.outWidth.toLong() / sampleSize * (options.outHeight.toLong() / sampleSize) > MAX_DECODE_PIXELS ||
                    max(options.outWidth, options.outHeight) / (sampleSize * 2) >= MAX_DIMENSION_PX
                ) {
                    sampleSize *= 2
                }

                options.inJustDecodeBounds = false
                options.inSampleSize = sampleSize
                val bitmap =
                    BitmapFactory.decodeFileDescriptor(fileDescriptor, null, options)
                        ?: throw IllegalArgumentException("Selected image could not be decoded")
                rotateFromExif(bitmap, fileDescriptor)
            } ?: throw IllegalArgumentException("Selected image could not be opened")

        val scaled = scaleToMaxDimension(decoded)
        return try {
            compressWithinLimit(scaled)
        } finally {
            scaled.recycle()
        }
    }

    private fun scaleToMaxDimension(bitmap: Bitmap): Bitmap {
        val longestSide = max(bitmap.width, bitmap.height)
        if (longestSide <= MAX_DIMENSION_PX) return bitmap

        val ratio = MAX_DIMENSION_PX.toFloat() / longestSide
        val width = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true).also { scaled ->
            if (scaled !== bitmap) bitmap.recycle()
        }
    }

    private fun rotateFromExif(
        bitmap: Bitmap,
        fileDescriptor: FileDescriptor,
    ): Bitmap {
        val rotation =
            when (readExifOrientation(fileDescriptor)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        if (rotation == 0f) return bitmap

        return Bitmap
            .createBitmap(
                bitmap,
                0,
                0,
                bitmap.width,
                bitmap.height,
                Matrix().apply { postRotate(rotation) },
                true,
            ).also { rotated ->
                if (rotated !== bitmap) bitmap.recycle()
            }
    }

    private fun readExifOrientation(fileDescriptor: FileDescriptor): Int =
        runCatching {
            ExifInterface(fileDescriptor).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun compressWithinLimit(bitmap: Bitmap): EncodedImage {
        val output = ByteArrayOutputStream()
        if (bitmap.hasAlpha()) {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) { "Selected image could not be encoded" }
            if (output.size() <= MAX_UPLOAD_BYTES) {
                return EncodedImage(output.toByteArray(), "image/png", "png")
            }
        }

        var quality = INITIAL_JPEG_QUALITY
        do {
            output.reset()
            check(bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) { "Selected image could not be encoded" }
            quality -= JPEG_QUALITY_STEP
        } while (output.size() > MAX_UPLOAD_BYTES && quality >= MIN_JPEG_QUALITY)

        require(output.size() <= MAX_UPLOAD_BYTES) { "Selected image is too large" }
        return EncodedImage(output.toByteArray(), "image/jpeg", "jpg")
    }

    private class EncodedImage(
        val bytes: ByteArray,
        val mimeType: String,
        val extension: String,
    )
}
