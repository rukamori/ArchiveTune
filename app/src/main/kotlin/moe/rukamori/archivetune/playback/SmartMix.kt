/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

enum class SmartMixStyle {
    SMOOTH,
    RISE,
    FILTER,
    TAPE,
}

enum class SmartMixFilterMode {
    NONE,
    LOW_PASS,
    HIGH_PASS,
}

@Immutable
data class SmartMixFilter(
    val mode: SmartMixFilterMode,
    val cutoffHz: Float,
) {
    companion object {
        val None = SmartMixFilter(SmartMixFilterMode.NONE, 0f)
    }
}

@Immutable
data class SmartMixFrame(
    val outgoingGain: Float,
    val incomingGain: Float,
    val outgoingFilter: SmartMixFilter,
    val incomingFilter: SmartMixFilter,
    val outgoingSpeed: Float,
)

object SmartMixCurves {
    const val MIN_FILTER_HZ = 20f
    const val MAX_FILTER_HZ = 20_000f
    const val MIN_TAPE_SPEED = 0.35f

    fun frame(
        style: SmartMixStyle,
        progress: Float,
    ): SmartMixFrame {
        val p = progress.coerceIn(0f, 1f)
        return when (style) {
            SmartMixStyle.SMOOTH ->
                SmartMixFrame(
                    outgoingGain = equalPowerOut(p),
                    incomingGain = equalPowerIn(p),
                    outgoingFilter = SmartMixFilter.None,
                    incomingFilter = SmartMixFilter.None,
                    outgoingSpeed = 1f,
                )

            SmartMixStyle.RISE ->
                SmartMixFrame(
                    outgoingGain = equalPowerOut(smoothStep(0.25f, 1f, p)),
                    incomingGain = equalPowerIn(smoothStep(0f, 0.6f, p)),
                    outgoingFilter =
                        SmartMixFilter(
                            mode = SmartMixFilterMode.LOW_PASS,
                            cutoffHz = logSweep(MAX_FILTER_HZ, 650f, smoothStep(0f, 0.9f, p)),
                        ),
                    incomingFilter = SmartMixFilter.None,
                    outgoingSpeed = 1f,
                )

            SmartMixStyle.FILTER ->
                SmartMixFrame(
                    outgoingGain = equalPowerOut(smoothStep(0.35f, 1f, p)),
                    incomingGain = equalPowerIn(smoothStep(0f, 0.55f, p)),
                    outgoingFilter =
                        SmartMixFilter(
                            mode = SmartMixFilterMode.HIGH_PASS,
                            cutoffHz = logSweep(MIN_FILTER_HZ, 1_200f, smoothStep(0.1f, 0.85f, p)),
                        ),
                    incomingFilter =
                        SmartMixFilter(
                            mode = SmartMixFilterMode.HIGH_PASS,
                            cutoffHz = logSweep(900f, MIN_FILTER_HZ, smoothStep(0.4f, 0.7f, p)),
                        ),
                    outgoingSpeed = 1f,
                )

            SmartMixStyle.TAPE ->
                SmartMixFrame(
                    outgoingGain = equalPowerOut(smoothStep(0.3f, 0.85f, p)),
                    incomingGain = equalPowerIn(smoothStep(0.2f, 1f, p)),
                    outgoingFilter = SmartMixFilter.None,
                    incomingFilter = SmartMixFilter.None,
                    outgoingSpeed = 1f - (1f - MIN_TAPE_SPEED) * smoothStep(0f, 0.75f, p),
                )
        }
    }

    fun usesFilters(style: SmartMixStyle): Boolean = style == SmartMixStyle.RISE || style == SmartMixStyle.FILTER

    private fun equalPowerOut(p: Float): Float = cos(p * HALF_PI).toFloat().coerceIn(0f, 1f)

    private fun equalPowerIn(p: Float): Float = sin(p * HALF_PI).toFloat().coerceIn(0f, 1f)

    private fun smoothStep(
        edge0: Float,
        edge1: Float,
        value: Float,
    ): Float {
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun logSweep(
        fromHz: Float,
        toHz: Float,
        t: Float,
    ): Float = fromHz * (toHz / fromHz).pow(t.coerceIn(0f, 1f))

    private const val HALF_PI = PI / 2.0
}

@Immutable
data class SmartMixTrack(
    val mediaId: String,
    val title: String?,
    val artist: String?,
    val artworkUri: String?,
)

@Immutable
sealed interface SmartMixStatus {
    data object Off : SmartMixStatus

    data object Waiting : SmartMixStatus

    data class Queued(
        val outgoing: SmartMixTrack,
        val incoming: SmartMixTrack,
        val fadeDurationMs: Long,
    ) : SmartMixStatus

    data class Mixing(
        val outgoing: SmartMixTrack,
        val incoming: SmartMixTrack,
        val style: SmartMixStyle,
        val progress: Float,
    ) : SmartMixStatus
}

internal fun MediaItem.toSmartMixTrack(): SmartMixTrack =
    SmartMixTrack(
        mediaId = mediaId,
        title = mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() },
        artist = mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() },
        artworkUri = mediaMetadata.artworkUri?.toString(),
    )
