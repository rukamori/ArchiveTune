/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import kotlinx.serialization.Serializable
import moe.rukamori.archivetune.playback.EqualizerJson
import timber.log.Timber

@Serializable
enum class EngineEffect(
    val minimum: Int,
    val maximum: Int,
    val defaultValue: Int,
) {
    NOISE_REDUCTION(0, 100, 40),
    RUMBLE_FILTER(20, 120, 40),
    COMPRESSOR(0, 100, 40),
    WARMTH(0, 100, 30),
    STEREO_WIDTH(0, 200, 130),
    BALANCE(-100, 100, 0),
    CROSSFEED(0, 100, 40),
    ECHO(0, 100, 30),
    REVERB(0, 100, 25),
    ;

    val range: IntRange get() = minimum..maximum
}

@Serializable
enum class ReverbRoom {
    ROOM,
    HALL,
    PLATE,
    CATHEDRAL,
}

@Serializable
data class EngineEffectState(
    val enabled: Boolean,
    val value: Int,
)

@Serializable
data class EngineEffectsSettings(
    val effects: Map<EngineEffect, EngineEffectState> = emptyMap(),
    val reverbRoom: ReverbRoom = ReverbRoom.ROOM,
) {
    val hasActiveEffect: Boolean get() = effects.values.any(EngineEffectState::enabled)

    fun state(effect: EngineEffect): EngineEffectState {
        val stored = effects[effect] ?: return EngineEffectState(enabled = false, value = effect.defaultValue)
        return stored.copy(value = stored.value.coerceIn(effect.range))
    }
}

internal fun decodeEngineEffects(raw: String?): EngineEffectsSettings {
    if (raw.isNullOrBlank()) return EngineEffectsSettings()
    return try {
        EqualizerJson.json.decodeFromString<EngineEffectsSettings>(raw)
    } catch (exception: IllegalArgumentException) {
        Timber.w(exception, "Stored engine effects could not be read")
        EngineEffectsSettings()
    }
}
