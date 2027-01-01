/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import moe.rukamori.archivetune.constants.EqualizerBandCount
import moe.rukamori.archivetune.playback.EqCapabilities
import moe.rukamori.archivetune.playback.EqSettings

private const val GRAPHIC_EQ_MIN_LEVEL_MB = -1500
private const val GRAPHIC_EQ_MAX_LEVEL_MB = 1500

private val TenBandFrequenciesHz = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
private val SixteenBandFrequenciesHz =
    listOf(20, 32, 50, 80, 125, 200, 315, 500, 800, 1250, 2000, 3150, 5000, 8000, 12500, 20000)
private val ThirtyTwoBandFrequenciesHz =
    listOf(
        16, 20, 25, 31, 40, 50, 63, 80, 100, 125, 160, 200, 250, 315, 400, 500,
        630, 800, 1000, 1250, 1600, 2000, 2500, 3150, 4000, 5000, 6300, 8000, 10000, 12500, 16000, 20000,
    )

private val EqualizerBandCount.centerFrequenciesHz: List<Int>
    get() =
        when (this) {
            EqualizerBandCount.TEN -> TenBandFrequenciesHz
            EqualizerBandCount.SIXTEEN -> SixteenBandFrequenciesHz
            EqualizerBandCount.THIRTY_TWO -> ThirtyTwoBandFrequenciesHz
        }

private val EqualizerBandCount.q: Float
    get() =
        when (this) {
            EqualizerBandCount.TEN -> 1.414f
            EqualizerBandCount.SIXTEEN -> 2.145f
            EqualizerBandCount.THIRTY_TWO -> 4.318f
        }

internal fun EqualizerBandCount.toCapabilities(systemPresets: List<String>): EqCapabilities =
    EqCapabilities(
        bandCount = bands,
        minBandLevelMb = GRAPHIC_EQ_MIN_LEVEL_MB,
        maxBandLevelMb = GRAPHIC_EQ_MAX_LEVEL_MB,
        centerFreqHz = centerFrequenciesHz,
        systemPresets = systemPresets,
    )

internal fun graphicEqSpec(
    settings: EqSettings,
    bandCount: EqualizerBandCount,
): ParametricEqSpec? {
    if (!settings.enabled) return null
    val levels = resampleLevels(settings.bandLevelsMb, bandCount.bands)
    val filters =
        bandCount.centerFrequenciesHz.mapIndexedNotNull { index, frequencyHz ->
            val levelMb = levels[index].coerceIn(GRAPHIC_EQ_MIN_LEVEL_MB, GRAPHIC_EQ_MAX_LEVEL_MB)
            if (levelMb == 0) {
                null
            } else {
                ParametricFilter(ParametricFilterType.PEAKING, frequencyHz.toFloat(), levelMb / 100f, bandCount.q)
            }
        }
    if (filters.isEmpty()) return null
    val preampDb = if (settings.autoHeadroomEnabled) -peakGainDb(filters).coerceAtLeast(0.0) else 0.0
    return ParametricEqSpec(filters, preampDb.toFloat(), limitPeaks = !settings.autoHeadroomEnabled)
}

internal fun mergeEqSpecs(
    headphone: ParametricEqSpec?,
    graphic: ParametricEqSpec?,
): ParametricEqSpec? {
    if (headphone == null) return graphic
    if (graphic == null) return headphone
    return ParametricEqSpec(
        filters = headphone.filters + graphic.filters,
        preampDb = headphone.preampDb + graphic.preampDb,
        limitPeaks = graphic.limitPeaks,
    )
}
