/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import moe.rukamori.archivetune.playback.EqualizerJson

@Serializable
enum class AutoEqForm {
    OVER_EAR,
    IN_EAR,
    EARBUD,
}

data class AutoEqEntry(
    val path: String,
    val name: String,
    val brand: String,
    val model: String,
    val source: String,
    val form: AutoEqForm,
) {
    val searchKey: String = "$name $source".lowercase()
}

@Serializable
enum class ParametricFilterType {
    PEAKING,
    LOW_SHELF,
    HIGH_SHELF,
}

@Serializable
data class ParametricFilter(
    val type: ParametricFilterType,
    val frequencyHz: Float,
    val gainDb: Float,
    val q: Float,
)

@Serializable
data class AutoEqProfile(
    val path: String,
    val brand: String,
    val model: String,
    val source: String,
    val form: AutoEqForm,
    val preampDb: Float,
    val filters: List<ParametricFilter>,
)

enum class AutoEqTone(
    val storageValue: String,
    val filters: List<ParametricFilter>,
) {
    NEUTRAL("neutral", emptyList()),
    BASS(
        "bass",
        listOf(ParametricFilter(ParametricFilterType.LOW_SHELF, 105f, 5f, 0.7f)),
    ),
    TREBLE(
        "treble",
        listOf(ParametricFilter(ParametricFilterType.HIGH_SHELF, 6000f, 4f, 0.7f)),
    ),
    V_SHAPE(
        "v_shape",
        listOf(
            ParametricFilter(ParametricFilterType.LOW_SHELF, 105f, 4f, 0.7f),
            ParametricFilter(ParametricFilterType.PEAKING, 1000f, -2f, 0.8f),
            ParametricFilter(ParametricFilterType.HIGH_SHELF, 8000f, 3.5f, 0.7f),
        ),
    ),
    ;

    companion object {
        fun fromStorage(value: String?): AutoEqTone = entries.firstOrNull { it.storageValue == value } ?: NEUTRAL
    }
}

data class AutoEqSettings(
    val enabled: Boolean,
    val profile: AutoEqProfile?,
    val tone: AutoEqTone,
)

internal fun decodeAutoEqSettings(
    enabled: Boolean,
    profileJson: String?,
    tone: String?,
): AutoEqSettings =
    AutoEqSettings(
        enabled = enabled,
        profile =
            profileJson?.let { raw ->
                try {
                    EqualizerJson.json.decodeFromString<AutoEqProfile>(raw)
                } catch (_: SerializationException) {
                    null
                }
            },
        tone = AutoEqTone.fromStorage(tone),
    )
