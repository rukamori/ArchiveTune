/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.downloads

import kotlinx.coroutines.CancellationException
import moe.rukamori.archivetune.innertube.NewPipeUtils
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.YouTubeClient
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.ANDROID_MUSIC
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.ANDROID_VR_1_65_10
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.IOS
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.MWEB
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.TVHTML5
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.VISIONOS
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.WEB
import moe.rukamori.archivetune.innertube.models.YouTubeClient.Companion.WEB_REMIX
import moe.rukamori.archivetune.innertube.models.response.PlayerResponse
import moe.rukamori.archivetune.utils.YTPlayerUtils
import timber.log.Timber

/**
 * Resolves a direct M4A/AAC audio stream URL (preferring itag 140 / `audio/mp4`)
 * using ArchiveTune's existing InnerTube + NewPipe + PoToken stack, avoiding WebM/Opus
 * so exported files play natively across Android players without transcoding.
 */
object M4aStreamResolver {
    private const val TAG = "M4aStreamResolver"
    private val M4A_ITAGS = setOf(140, 141, 139)

    private val CLIENT_ORDER: List<YouTubeClient> =
        listOf(
            IOS,
            VISIONOS,
            ANDROID_VR_1_65_10,
            WEB_REMIX,
            TVHTML5,
            ANDROID_MUSIC,
            WEB,
            MWEB,
        )

    data class ResolvedM4aStream(
        val format: PlayerResponse.StreamingData.Format,
        val streamUrl: String,
    )

    suspend fun resolveM4aStream(videoId: String): Result<ResolvedM4aStream> =
        runCatching {
            val signatureTimestamp =
                NewPipeUtils
                    .getSignatureTimestamp(videoId)
                    .onFailure { Timber.tag(TAG).w(it, "Failed to fetch signature timestamp for %s", videoId) }
                    .getOrNull()

            val authState =
                runCatching {
                    YTPlayerUtils.ensureWebPoTokensForPlayback(videoId)
                }.getOrElse { error ->
                    if (error is CancellationException) throw error
                    Timber.tag(TAG).w(error, "PoToken warm-up failed for %s; continuing with current auth state", videoId)
                    YouTube.currentPlaybackAuthState()
                }

            val canUseLoggedIn = authState.hasPlaybackLoginContext
            var lastError: Throwable? = null

            for (client in CLIENT_ORDER) {
                val useCookies = canUseLoggedIn && client.supportsCookieAuthentication
                if (client.loginRequired && !useCookies) continue

                val poToken = authState.resolvePlayerPoToken(client, videoId = videoId)
                val playerResponse =
                    YouTube
                        .player(
                            videoId = videoId,
                            client = client,
                            signatureTimestamp = signatureTimestamp,
                            poToken = poToken,
                            setLogin = useCookies,
                            authState = authState,
                        ).onFailure { error ->
                            if (error is CancellationException) throw error
                            lastError = error
                            Timber.tag(TAG).w(error, "Player request failed via %s for %s", client.clientName, videoId)
                        }.getOrNull()
                        ?: continue

                if (playerResponse.playabilityStatus.status != "OK") {
                    Timber.tag(TAG).w(
                        "Skipping %s for %s: playability=%s (%s)",
                        client.clientName,
                        videoId,
                        playerResponse.playabilityStatus.status,
                        playerResponse.playabilityStatus.reason.orEmpty(),
                    )
                    continue
                }

                val m4aCandidates = selectM4aCandidates(playerResponse)
                for (candidate in m4aCandidates) {
                    val urlResult = NewPipeUtils.getStreamUrl(candidate, videoId, client, authState)
                    val failure = urlResult.exceptionOrNull()
                    if (failure != null) {
                        if (failure is CancellationException) throw failure
                        lastError = failure
                        Timber.tag(TAG).w(failure, "Failed to resolve M4A URL (itag=%d) via %s", candidate.itag, client.clientName)
                        continue
                    }
                    val streamUrl = urlResult.getOrThrow()
                    Timber.tag(TAG).i(
                        "Resolved M4A stream via %s: itag=%d mimeType=%s bitrate=%d",
                        client.clientName,
                        candidate.itag,
                        candidate.mimeType,
                        candidate.bitrate,
                    )
                    return@runCatching ResolvedM4aStream(format = candidate, streamUrl = streamUrl)
                }
            }

            throw lastError ?: IllegalStateException("No playable M4A (audio/mp4) stream found for $videoId")
        }

    internal fun selectM4aCandidates(
        playerResponse: PlayerResponse,
    ): List<PlayerResponse.StreamingData.Format> =
        playerResponse.streamingData
            ?.adaptiveFormats
            ?.asSequence()
            ?.filter { it.isAudio && it.bitrate > 0 }
            ?.filter { it.url != null || it.signatureCipher != null || it.cipher != null }
            ?.filter { format ->
                format.mimeType.startsWith("audio/mp4", ignoreCase = true) ||
                    format.mimeType.contains("mp4a", ignoreCase = true) ||
                    format.itag in M4A_ITAGS
            }?.sortedWith(
                compareByDescending<PlayerResponse.StreamingData.Format> { it.url != null }
                    .thenByDescending { it.itag == 140 }
                    .thenByDescending { it.bitrate }
                    .thenByDescending { it.audioSampleRate ?: 0 },
            )?.toList()
            .orEmpty()
}
