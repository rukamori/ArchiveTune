/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@OptIn(UnstableApi::class)
internal class SmartMixAudioProcessor : BaseAudioProcessor() {
    @Volatile
    private var requestedFilter: SmartMixFilter = SmartMixFilter.None

    @Volatile
    var levelRms: Float = 0f
        private set

    @Volatile
    var levelUpdatedAtMs: Long = 0L
        private set

    private var appliedMode = SmartMixFilterMode.NONE
    private var appliedCutoffHz = 0f
    private var appliedSampleRate = 0
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var z1 = FloatArray(0)
    private var z2 = FloatArray(0)

    fun setFilter(filter: SmartMixFilter) {
        requestedFilter = filter
    }

    fun clearFilter() {
        requestedFilter = SmartMixFilter.None
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> inputAudioFormat
            else -> AudioFormat.NOT_SET
        }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val format = inputAudioFormat
        val channelCount = format.channelCount.coerceAtLeast(1)
        if (z1.size != channelCount) {
            z1 = FloatArray(channelCount)
            z2 = FloatArray(channelCount)
        }
        applyRequestedFilter(format.sampleRate)
        val filtering = appliedMode != SmartMixFilterMode.NONE
        val output = replaceOutputBuffer(remaining)
        var sumSquares = 0.0
        var sampleCount = 0
        var channel = 0
        if (format.encoding == C.ENCODING_PCM_16BIT) {
            while (inputBuffer.remaining() >= Short.SIZE_BYTES) {
                val sample = inputBuffer.getShort() / PCM_16_SCALE
                sumSquares += sample * sample
                sampleCount++
                val processed = if (filtering) filterSample(sample, channel) else sample
                output.putShort((processed * PCM_16_MAX).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                channel = if (channel + 1 == channelCount) 0 else channel + 1
            }
        } else {
            while (inputBuffer.remaining() >= Float.SIZE_BYTES) {
                val sample = inputBuffer.getFloat()
                sumSquares += sample * sample
                sampleCount++
                output.putFloat(if (filtering) filterSample(sample, channel) else sample)
                channel = if (channel + 1 == channelCount) 0 else channel + 1
            }
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
        updateLevel(sumSquares, sampleCount, channelCount, format.sampleRate)
    }

    override fun onReset() {
        requestedFilter = SmartMixFilter.None
        appliedMode = SmartMixFilterMode.NONE
        appliedCutoffHz = 0f
        appliedSampleRate = 0
        z1 = FloatArray(0)
        z2 = FloatArray(0)
        levelRms = 0f
        levelUpdatedAtMs = 0L
    }

    private fun filterSample(
        input: Float,
        channel: Int,
    ): Float {
        val output = b0 * input + z1[channel]
        z1[channel] = b1 * input - a1 * output + z2[channel]
        z2[channel] = b2 * input - a2 * output
        return output
    }

    private fun applyRequestedFilter(sampleRate: Int) {
        val filter = requestedFilter
        if (filter.mode == SmartMixFilterMode.NONE || sampleRate <= 0) {
            if (appliedMode != SmartMixFilterMode.NONE) {
                appliedMode = SmartMixFilterMode.NONE
                z1.fill(0f)
                z2.fill(0f)
            }
            return
        }
        val nyquistLimit = sampleRate * 0.45f
        val cutoff = filter.cutoffHz.coerceIn(SmartMixCurves.MIN_FILTER_HZ, nyquistLimit)
        val modeChanged = filter.mode != appliedMode
        if (!modeChanged && sampleRate == appliedSampleRate && abs(cutoff - appliedCutoffHz) <= appliedCutoffHz * CUTOFF_EPSILON) return
        if (modeChanged) {
            z1.fill(0f)
            z2.fill(0f)
        }
        val omega = 2.0 * PI * cutoff / sampleRate
        val cosOmega = cos(omega)
        val alpha = sin(omega) / (2.0 * BUTTERWORTH_Q)
        val a0 = 1.0 + alpha
        val (nb0, nb1, nb2) =
            if (filter.mode == SmartMixFilterMode.LOW_PASS) {
                Triple((1.0 - cosOmega) / 2.0, 1.0 - cosOmega, (1.0 - cosOmega) / 2.0)
            } else {
                Triple((1.0 + cosOmega) / 2.0, -(1.0 + cosOmega), (1.0 + cosOmega) / 2.0)
            }
        b0 = (nb0 / a0).toFloat()
        b1 = (nb1 / a0).toFloat()
        b2 = (nb2 / a0).toFloat()
        a1 = (-2.0 * cosOmega / a0).toFloat()
        a2 = ((1.0 - alpha) / a0).toFloat()
        appliedMode = filter.mode
        appliedCutoffHz = cutoff
        appliedSampleRate = sampleRate
    }

    private fun updateLevel(
        sumSquares: Double,
        sampleCount: Int,
        channelCount: Int,
        sampleRate: Int,
    ) {
        if (sampleCount == 0 || sampleRate <= 0) return
        val bufferRms = sqrt(sumSquares / sampleCount).toFloat()
        val bufferSeconds = sampleCount.toDouble() / channelCount / sampleRate
        val smoothing = (1.0 - exp(-bufferSeconds / LEVEL_TIME_CONSTANT_SECONDS)).toFloat()
        levelRms += (bufferRms - levelRms) * smoothing
        levelUpdatedAtMs = SystemClock.elapsedRealtime()
    }

    private companion object {
        const val PCM_16_SCALE = 32768f
        const val PCM_16_MAX = 32767f
        const val BUTTERWORTH_Q = 0.7071067811865476
        const val CUTOFF_EPSILON = 0.005f
        const val LEVEL_TIME_CONSTANT_SECONDS = 0.25
    }
}
