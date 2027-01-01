/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * Reverb tuning follows Freeverb by Jezar at Dreampoint (public domain).
 */

package moe.rukamori.archivetune.playback

import moe.rukamori.archivetune.equalizer.BiquadCoefficients
import moe.rukamori.archivetune.equalizer.EngineEffect
import moe.rukamori.archivetune.equalizer.EngineEffectState
import moe.rukamori.archivetune.equalizer.EngineEffectsSettings
import moe.rukamori.archivetune.equalizer.ReverbRoom
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

internal class EngineEffectsChain(
    val sampleRate: Int,
    val channelCount: Int,
) {
    val frame = DoubleArray(channelCount)

    private val reverb = Reverb(sampleRate)
    private val stages: List<Pair<EngineEffect, EffectStage>> =
        listOf(
            EngineEffect.RUMBLE_FILTER to RumbleFilter(sampleRate, channelCount),
            EngineEffect.NOISE_REDUCTION to HissReducer(sampleRate, channelCount),
            EngineEffect.WARMTH to Saturator(),
            EngineEffect.COMPRESSOR to Compressor(sampleRate),
            EngineEffect.STEREO_WIDTH to StereoWidth(),
            EngineEffect.BALANCE to Balance(),
            EngineEffect.CROSSFEED to Crossfeed(sampleRate),
            EngineEffect.ECHO to Echo(sampleRate, channelCount),
            EngineEffect.REVERB to reverb,
        )
    private val limiter = PeakLimiter(sampleRate)

    fun update(settings: EngineEffectsSettings) {
        reverb.room = settings.reverbRoom
        stages.forEach { (effect, stage) -> stage.configure(settings.state(effect)) }
    }

    fun process() {
        for (index in stages.indices) {
            val stage = stages[index].second
            if (stage.enabled) stage.process(frame)
        }
        limiter.process(frame)
    }

    fun reset() {
        stages.forEach { (_, stage) -> stage.reset() }
        limiter.reset()
    }
}

private abstract class EffectStage {
    var enabled = false
        private set

    fun configure(state: EngineEffectState) {
        if (state.enabled && !enabled) reset()
        enabled = state.enabled
        if (enabled) apply(state.value)
    }

    protected abstract fun apply(value: Int)

    abstract fun process(frame: DoubleArray)

    open fun reset() = Unit
}

private class RumbleFilter(
    private val sampleRate: Int,
    channelCount: Int,
) : EffectStage() {
    private var coefficients = BiquadCoefficients(1.0, 0.0, 0.0, 0.0, 0.0)
    private val z1 = DoubleArray(channelCount)
    private val z2 = DoubleArray(channelCount)

    override fun apply(value: Int) {
        val omega = 2.0 * PI * value / sampleRate
        val cosOmega = cos(omega)
        val alpha = sin(omega) / (2.0 * BUTTERWORTH_Q)
        val a0 = 1.0 + alpha
        coefficients =
            BiquadCoefficients(
                b0 = (1.0 + cosOmega) / 2.0 / a0,
                b1 = -(1.0 + cosOmega) / a0,
                b2 = (1.0 + cosOmega) / 2.0 / a0,
                a1 = -2.0 * cosOmega / a0,
                a2 = (1.0 - alpha) / a0,
            )
    }

    override fun process(frame: DoubleArray) {
        for (channel in frame.indices) {
            val input = frame[channel]
            val output = coefficients.b0 * input + z1[channel]
            z1[channel] = coefficients.b1 * input - coefficients.a1 * output + z2[channel]
            z2[channel] = coefficients.b2 * input - coefficients.a2 * output
            frame[channel] = output
        }
    }

    override fun reset() {
        z1.fill(0.0)
        z2.fill(0.0)
    }
}

private class HissReducer(
    sampleRate: Int,
    channelCount: Int,
) : EffectStage() {
    private val split = 1.0 - exp(-2.0 * PI * HISS_SPLIT_HZ / sampleRate)
    private val attack = timeCoefficient(0.002, sampleRate)
    private val release = timeCoefficient(0.12, sampleRate)
    private val smoothing = 1.0 - timeCoefficient(0.005, sampleRate)
    private val low = DoubleArray(channelCount)
    private var threshold = 0.0
    private var floor = 1.0
    private var envelope = 0.0
    private var gain = 1.0

    override fun apply(value: Int) {
        val strength = value / 100.0
        threshold = decibelsToGain(-60.0 + 24.0 * strength)
        floor = decibelsToGain(-18.0 * strength)
    }

    override fun process(frame: DoubleArray) {
        var peak = 0.0
        for (channel in frame.indices) {
            low[channel] += split * (frame[channel] - low[channel])
            peak = max(peak, abs(frame[channel] - low[channel]))
        }
        val coefficient = if (peak > envelope) attack else release
        envelope = peak + (envelope - peak) * coefficient
        val target = if (envelope >= threshold) 1.0 else max(floor, (envelope / threshold).pow(2))
        gain += (target - gain) * smoothing
        for (channel in frame.indices) {
            frame[channel] = low[channel] + (frame[channel] - low[channel]) * gain
        }
    }

    override fun reset() {
        low.fill(0.0)
        envelope = 0.0
        gain = 1.0
    }
}

private class Saturator : EffectStage() {
    private var drive = 1.0

    override fun apply(value: Int) {
        drive = 0.01 + 1.5 * value / 100.0
    }

    override fun process(frame: DoubleArray) {
        for (channel in frame.indices) {
            frame[channel] = tanh(drive * frame[channel]) / drive
        }
    }
}

private class Compressor(
    sampleRate: Int,
) : EffectStage() {
    private val attack = timeCoefficient(0.01, sampleRate)
    private val release = timeCoefficient(0.15, sampleRate)
    private var thresholdDb = 0.0
    private var slope = 0.0
    private var makeupDb = 0.0
    private var reductionDb = 0.0

    override fun apply(value: Int) {
        val amount = value / 100.0
        val ratio = 1.5 + 4.5 * amount
        thresholdDb = -6.0 - 24.0 * amount
        slope = 1.0 / ratio - 1.0
        makeupDb = thresholdDb * slope / 2.0
    }

    override fun process(frame: DoubleArray) {
        var peak = MINIMUM_LEVEL
        for (channel in frame.indices) peak = max(peak, abs(frame[channel]))
        val over = 20.0 * log10(peak) - thresholdDb
        val target =
            when {
                2.0 * over <= -KNEE_DB -> 0.0
                2.0 * over >= KNEE_DB -> slope * over
                else -> slope * (over + KNEE_DB / 2.0).pow(2) / (2.0 * KNEE_DB)
            }
        val coefficient = if (target < reductionDb) attack else release
        reductionDb = target + (reductionDb - target) * coefficient
        val gain = decibelsToGain(reductionDb + makeupDb)
        for (channel in frame.indices) frame[channel] *= gain
    }

    override fun reset() {
        reductionDb = 0.0
    }
}

private class StereoWidth : EffectStage() {
    private var width = 1.0

    override fun apply(value: Int) {
        width = value / 100.0
    }

    override fun process(frame: DoubleArray) {
        if (frame.size != 2) return
        val mid = (frame[0] + frame[1]) / 2.0
        val side = (frame[0] - frame[1]) / 2.0 * width
        frame[0] = mid + side
        frame[1] = mid - side
    }
}

private class Balance : EffectStage() {
    private var leftGain = 1.0
    private var rightGain = 1.0

    override fun apply(value: Int) {
        val balance = value / 100.0
        leftGain = 1.0 - balance.coerceAtLeast(0.0)
        rightGain = 1.0 + balance.coerceAtMost(0.0)
    }

    override fun process(frame: DoubleArray) {
        if (frame.size != 2) return
        frame[0] *= leftGain
        frame[1] *= rightGain
    }
}

private class Crossfeed(
    sampleRate: Int,
) : EffectStage() {
    private val coefficient = 1.0 - exp(-2.0 * PI * CROSSFEED_CUTOFF_HZ / sampleRate)
    private var feed = 0.0
    private var lowLeft = 0.0
    private var lowRight = 0.0

    override fun apply(value: Int) {
        feed = 0.5 * value / 100.0
    }

    override fun process(frame: DoubleArray) {
        if (frame.size != 2) return
        val left = frame[0]
        val right = frame[1]
        lowLeft += coefficient * (left - lowLeft)
        lowRight += coefficient * (right - lowRight)
        frame[0] = (left + feed * lowRight) / (1.0 + feed)
        frame[1] = (right + feed * lowLeft) / (1.0 + feed)
    }

    override fun reset() {
        lowLeft = 0.0
        lowRight = 0.0
    }
}

private class Echo(
    sampleRate: Int,
    channelCount: Int,
) : EffectStage() {
    private val lines = Array(channelCount) { DoubleArray((ECHO_DELAY_SECONDS * sampleRate).toInt().coerceAtLeast(1)) }
    private var position = 0
    private var wet = 0.0

    override fun apply(value: Int) {
        wet = 0.6 * value / 100.0
    }

    override fun process(frame: DoubleArray) {
        for (channel in frame.indices) {
            val line = lines[channel]
            val delayed = line[position]
            line[position] = frame[channel] + delayed * ECHO_FEEDBACK
            frame[channel] += delayed * wet
        }
        position = (position + 1) % lines[0].size
    }

    override fun reset() {
        lines.forEach { it.fill(0.0) }
        position = 0
    }
}

private class Reverb(
    sampleRate: Int,
) : EffectStage() {
    var room = ReverbRoom.ROOM

    private val leftCombs = COMB_LENGTHS.map { CombFilter(scaled(it, sampleRate)) }
    private val rightCombs = COMB_LENGTHS.map { CombFilter(scaled(it + STEREO_SPREAD, sampleRate)) }
    private val leftAllPasses = ALL_PASS_LENGTHS.map { AllPassFilter(scaled(it, sampleRate)) }
    private val rightAllPasses = ALL_PASS_LENGTHS.map { AllPassFilter(scaled(it + STEREO_SPREAD, sampleRate)) }
    private var feedback = 0.0
    private var damping = 0.0
    private var wet = 0.0
    private var dry = 1.0

    override fun apply(value: Int) {
        val (size, damp) =
            when (room) {
                ReverbRoom.ROOM -> 0.4 to 0.5
                ReverbRoom.HALL -> 0.82 to 0.35
                ReverbRoom.PLATE -> 0.7 to 0.1
                ReverbRoom.CATHEDRAL -> 0.93 to 0.25
            }
        val mix = value / 100.0
        feedback = size * 0.28 + 0.7
        damping = damp * 0.4
        wet = mix * 3.0
        dry = 1.0 - 0.3 * mix
    }

    override fun process(frame: DoubleArray) {
        val rightChannel = if (frame.size > 1) 1 else 0
        val input = (frame[0] + frame[rightChannel]) * REVERB_INPUT_GAIN
        var left = 0.0
        var right = 0.0
        for (index in leftCombs.indices) {
            left += leftCombs[index].process(input, feedback, damping)
            right += rightCombs[index].process(input, feedback, damping)
        }
        for (index in leftAllPasses.indices) {
            left = leftAllPasses[index].process(left)
            right = rightAllPasses[index].process(right)
        }
        frame[0] = frame[0] * dry + left * wet
        if (frame.size > 1) frame[1] = frame[1] * dry + right * wet
    }

    override fun reset() {
        leftCombs.forEach(CombFilter::reset)
        rightCombs.forEach(CombFilter::reset)
        leftAllPasses.forEach(AllPassFilter::reset)
        rightAllPasses.forEach(AllPassFilter::reset)
    }

    private fun scaled(
        length: Int,
        sampleRate: Int,
    ): Int = (length.toLong() * sampleRate / FREEVERB_SAMPLE_RATE).toInt().coerceAtLeast(1)
}

private class CombFilter(
    length: Int,
) {
    private val buffer = DoubleArray(length)
    private var position = 0
    private var store = 0.0

    fun process(
        input: Double,
        feedback: Double,
        damping: Double,
    ): Double {
        val output = buffer[position]
        store = output * (1.0 - damping) + store * damping
        buffer[position] = input + store * feedback
        position = (position + 1) % buffer.size
        return output
    }

    fun reset() {
        buffer.fill(0.0)
        position = 0
        store = 0.0
    }
}

private class AllPassFilter(
    length: Int,
) {
    private val buffer = DoubleArray(length)
    private var position = 0

    fun process(input: Double): Double {
        val delayed = buffer[position]
        buffer[position] = input + delayed * 0.5
        position = (position + 1) % buffer.size
        return delayed - input
    }

    fun reset() {
        buffer.fill(0.0)
        position = 0
    }
}

private class PeakLimiter(
    sampleRate: Int,
) {
    private val release = timeCoefficient(0.1, sampleRate)
    private var gain = 1.0

    fun process(frame: DoubleArray) {
        var peak = 0.0
        for (channel in frame.indices) peak = max(peak, abs(frame[channel]))
        val target = if (peak > LIMITER_CEILING) LIMITER_CEILING / peak else 1.0
        gain = if (target < gain) target else target + (gain - target) * release
        for (channel in frame.indices) frame[channel] *= gain
    }

    fun reset() {
        gain = 1.0
    }
}

private fun timeCoefficient(
    seconds: Double,
    sampleRate: Int,
): Double = exp(-1.0 / (seconds * sampleRate))

private fun decibelsToGain(decibels: Double): Double = 10.0.pow(decibels / 20.0)

private const val BUTTERWORTH_Q = 0.7071
private const val HISS_SPLIT_HZ = 4_000.0
private const val KNEE_DB = 6.0
private const val MINIMUM_LEVEL = 1e-6
private const val CROSSFEED_CUTOFF_HZ = 700.0
private const val ECHO_DELAY_SECONDS = 0.32
private const val ECHO_FEEDBACK = 0.35
private const val FREEVERB_SAMPLE_RATE = 44_100
private const val STEREO_SPREAD = 23
private const val REVERB_INPUT_GAIN = 0.015
private const val LIMITER_CEILING = 0.98
private val COMB_LENGTHS = listOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
private val ALL_PASS_LENGTHS = listOf(556, 441, 341, 225)
