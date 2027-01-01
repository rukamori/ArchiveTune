/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import moe.rukamori.archivetune.equalizer.BiquadCoefficients
import moe.rukamori.archivetune.equalizer.ParametricEqSpec
import moe.rukamori.archivetune.equalizer.toBiquad
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.tanh

@OptIn(UnstableApi::class)
internal class ParametricEqAudioProcessor(
    private val specProvider: () -> ParametricEqSpec?,
) : BaseAudioProcessor() {
    private var appliedSpec: ParametricEqSpec? = null
    private var appliedSampleRate = 0
    private var appliedChannelCount = 0
    private var coefficients = emptyArray<BiquadCoefficients>()
    private var preampGain = 1.0
    private var z1 = DoubleArray(0)
    private var z2 = DoubleArray(0)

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
        val spec = specProvider()
        if (spec !== appliedSpec || format.sampleRate != appliedSampleRate || channelCount != appliedChannelCount) {
            apply(spec, format.sampleRate, channelCount)
        }
        val output = replaceOutputBuffer(remaining)
        if (appliedSpec == null) {
            output.put(inputBuffer)
            output.flip()
            return
        }
        var channel = 0
        if (format.encoding == C.ENCODING_PCM_16BIT) {
            while (inputBuffer.remaining() >= Short.SIZE_BYTES) {
                val processed = process(inputBuffer.getShort() / PCM_16_SCALE, channel)
                output.putShort((processed * PCM_16_SCALE).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                channel = if (channel + 1 == channelCount) 0 else channel + 1
            }
        } else {
            while (inputBuffer.remaining() >= Float.SIZE_BYTES) {
                output.putFloat(process(inputBuffer.getFloat().toDouble(), channel).toFloat())
                channel = if (channel + 1 == channelCount) 0 else channel + 1
            }
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    override fun onReset() {
        appliedSpec = null
        appliedSampleRate = 0
        appliedChannelCount = 0
        coefficients = emptyArray()
        preampGain = 1.0
        z1 = DoubleArray(0)
        z2 = DoubleArray(0)
    }

    private fun process(
        input: Double,
        channel: Int,
    ): Double {
        var sample = input * preampGain
        val offset = channel * coefficients.size
        for (index in coefficients.indices) {
            val biquad = coefficients[index]
            val state = offset + index
            val output = biquad.b0 * sample + z1[state]
            z1[state] = biquad.b1 * sample - biquad.a1 * output + z2[state]
            z2[state] = biquad.b2 * sample - biquad.a2 * output
            sample = output
        }
        return if (appliedSpec?.limitPeaks == true) softLimit(sample) else sample
    }

    private fun softLimit(sample: Double): Double {
        val magnitude = abs(sample)
        if (magnitude <= LIMITER_KNEE) return sample
        val range = 1.0 - LIMITER_KNEE
        return sign(sample) * (LIMITER_KNEE + range * tanh((magnitude - LIMITER_KNEE) / range))
    }

    private fun apply(
        spec: ParametricEqSpec?,
        sampleRate: Int,
        channelCount: Int,
    ) {
        val next =
            if (spec == null || sampleRate <= 0) {
                emptyArray()
            } else {
                Array(spec.filters.size) { spec.filters[it].toBiquad(sampleRate) }
            }
        val stateSize = next.size * channelCount
        if (stateSize != z1.size || sampleRate != appliedSampleRate || channelCount != appliedChannelCount) {
            z1 = DoubleArray(stateSize)
            z2 = DoubleArray(stateSize)
        }
        coefficients = next
        preampGain = 10.0.pow((spec?.preampDb ?: 0f) / 20.0)
        appliedSpec = spec
        appliedSampleRate = sampleRate
        appliedChannelCount = channelCount
    }

    private companion object {
        const val PCM_16_SCALE = 32768.0
        const val LIMITER_KNEE = 0.9
    }
}
