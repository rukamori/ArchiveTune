/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import android.content.Context
import androidx.datastore.preferences.core.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import moe.rukamori.archivetune.constants.EngineEffectsJsonKey
import moe.rukamori.archivetune.constants.EqualizerEnabledKey
import moe.rukamori.archivetune.constants.PlaybackEngine
import moe.rukamori.archivetune.constants.PlaybackEngineKey
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.playback.EqualizerJson
import moe.rukamori.archivetune.utils.dataStore
import javax.inject.Inject
import javax.inject.Singleton

data class EngineEffectsSnapshot(
    val enhancedEngine: Boolean,
    val soundShapingEnabled: Boolean,
    val settings: EngineEffectsSettings,
)

@Singleton
class EngineEffectsRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        fun observe(): Flow<EngineEffectsSnapshot> =
            context.dataStore.data
                .map { preferences ->
                    EngineEffectsSnapshot(
                        enhancedEngine = preferences[PlaybackEngineKey].toEnum(PlaybackEngine.SYSTEM) == PlaybackEngine.ENHANCED,
                        soundShapingEnabled = preferences[EqualizerEnabledKey] ?: false,
                        settings = decodeEngineEffects(preferences[EngineEffectsJsonKey]),
                    )
                }.distinctUntilChanged()
                .flowOn(Dispatchers.IO)

        suspend fun setEnabled(
            effect: EngineEffect,
            enabled: Boolean,
        ) = update { settings ->
            settings.copy(effects = settings.effects + (effect to settings.state(effect).copy(enabled = enabled)))
        }

        suspend fun setValue(
            effect: EngineEffect,
            value: Int,
        ) = update { settings ->
            settings.copy(effects = settings.effects + (effect to settings.state(effect).copy(value = value.coerceIn(effect.range))))
        }

        suspend fun setReverbRoom(room: ReverbRoom) = update { settings -> settings.copy(reverbRoom = room) }

        private suspend fun update(transform: (EngineEffectsSettings) -> EngineEffectsSettings) {
            withContext(Dispatchers.IO) {
                context.dataStore.edit { preferences ->
                    val updated = transform(decodeEngineEffects(preferences[EngineEffectsJsonKey]))
                    preferences[EngineEffectsJsonKey] = EqualizerJson.json.encodeToString(updated)
                }
            }
        }
    }
