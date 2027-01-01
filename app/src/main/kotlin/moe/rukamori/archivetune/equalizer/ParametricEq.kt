/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class ParametricEqSpec(
    val filters: List<ParametricFilter>,
    val preampDb: Float,
    val limitPeaks: Boolean = false,
)

internal class BiquadCoefficients(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double,
) {
    fun magnitudeDb(
        frequencyHz: Double,
        sampleRate: Int,
    ): Double {
        val omega = 2.0 * PI * frequencyHz / sampleRate
        val cosOmega = cos(omega)
        val cosDoubleOmega = cos(2.0 * omega)
        val numerator = b0 * b0 + b1 * b1 + b2 * b2 + 2.0 * (b0 * b1 + b1 * b2) * cosOmega + 2.0 * b0 * b2 * cosDoubleOmega
        val denominator = 1.0 + a1 * a1 + a2 * a2 + 2.0 * (a1 + a1 * a2) * cosOmega + 2.0 * a2 * cosDoubleOmega
        return 10.0 * log10(max(numerator / denominator, 1e-12))
    }
}

internal fun ParametricFilter.toBiquad(sampleRate: Int): BiquadCoefficients {
    val amplitude = 10.0.pow(gainDb / 40.0)
    val omega = 2.0 * PI * frequencyHz.toDouble().coerceAtMost(sampleRate * MAX_FREQUENCY_RATIO) / sampleRate
    val cosOmega = cos(omega)
    val alpha = sin(omega) / (2.0 * q)
    val shelfAlpha = 2.0 * sqrt(amplitude) * alpha
    val plus = amplitude + 1.0
    val minus = amplitude - 1.0
    return when (type) {
        ParametricFilterType.PEAKING -> {
            val a0 = 1.0 + alpha / amplitude
            BiquadCoefficients(
                b0 = (1.0 + alpha * amplitude) / a0,
                b1 = -2.0 * cosOmega / a0,
                b2 = (1.0 - alpha * amplitude) / a0,
                a1 = -2.0 * cosOmega / a0,
                a2 = (1.0 - alpha / amplitude) / a0,
            )
        }

        ParametricFilterType.LOW_SHELF -> {
            val a0 = plus + minus * cosOmega + shelfAlpha
            BiquadCoefficients(
                b0 = amplitude * (plus - minus * cosOmega + shelfAlpha) / a0,
                b1 = 2.0 * amplitude * (minus - plus * cosOmega) / a0,
                b2 = amplitude * (plus - minus * cosOmega - shelfAlpha) / a0,
                a1 = -2.0 * (minus + plus * cosOmega) / a0,
                a2 = (plus + minus * cosOmega - shelfAlpha) / a0,
            )
        }

        ParametricFilterType.HIGH_SHELF -> {
            val a0 = plus - minus * cosOmega + shelfAlpha
            BiquadCoefficients(
                b0 = amplitude * (plus + minus * cosOmega + shelfAlpha) / a0,
                b1 = -2.0 * amplitude * (minus + plus * cosOmega) / a0,
                b2 = amplitude * (plus + minus * cosOmega - shelfAlpha) / a0,
                a1 = 2.0 * (minus - plus * cosOmega) / a0,
                a2 = (plus - minus * cosOmega - shelfAlpha) / a0,
            )
        }
    }
}

internal fun logFrequencies(count: Int): DoubleArray =
    DoubleArray(count) { index ->
        MIN_AUDIBLE_HZ * (MAX_AUDIBLE_HZ / MIN_AUDIBLE_HZ).pow(index.toDouble() / (count - 1))
    }

internal fun peakGainDb(filters: List<ParametricFilter>): Double {
    val biquads = filters.map { it.toBiquad(REFERENCE_SAMPLE_RATE) }
    return logFrequencies(PEAK_SEARCH_POINTS).maxOf { frequency ->
        biquads.sumOf { it.magnitudeDb(frequency, REFERENCE_SAMPLE_RATE) }
    }
}

internal fun AutoEqProfile.toSpec(tone: AutoEqTone): ParametricEqSpec {
    if (tone.filters.isEmpty()) return ParametricEqSpec(filters, preampDb)
    val combined = filters + tone.filters
    val addedPeak = (peakGainDb(combined) - peakGainDb(filters)).coerceAtLeast(0.0)
    return ParametricEqSpec(combined, (preampDb - addedPeak).toFloat())
}

internal fun AutoEqSettings.activeSpec(): ParametricEqSpec? = profile?.takeIf { enabled }?.toSpec(tone)

internal const val REFERENCE_SAMPLE_RATE = 48_000
internal const val MIN_AUDIBLE_HZ = 20.0
internal const val MAX_AUDIBLE_HZ = 20_000.0
private const val MAX_FREQUENCY_RATIO = 0.45
private const val PEAK_SEARCH_POINTS = 256
