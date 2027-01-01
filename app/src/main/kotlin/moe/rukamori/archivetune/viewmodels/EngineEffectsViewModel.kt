/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.viewmodels

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.equalizer.EngineEffect
import moe.rukamori.archivetune.equalizer.ObserveEngineEffectsUseCase
import moe.rukamori.archivetune.equalizer.ReverbRoom
import moe.rukamori.archivetune.equalizer.UpdateEngineEffectsUseCase
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject

@Immutable
data class EngineEffectUiModel(
    val effect: EngineEffect,
    val enabled: Boolean,
    val value: Int,
)

@Immutable
data class EngineEffectUiModels(
    private val values: List<EngineEffectUiModel>,
) {
    operator fun get(effect: EngineEffect): EngineEffectUiModel? = values.firstOrNull { it.effect == effect }
}

@Immutable
data class EngineEffectsUiState(
    val enhancedEngine: Boolean = false,
    val controlsEnabled: Boolean = false,
    val effects: EngineEffectUiModels = EngineEffectUiModels(emptyList()),
    val reverbRoom: ReverbRoom = ReverbRoom.ROOM,
)

@HiltViewModel
class EngineEffectsViewModel
    @Inject
    constructor(
        observeEngineEffects: ObserveEngineEffectsUseCase,
        private val updateEngineEffects: UpdateEngineEffectsUseCase,
    ) : ViewModel() {
        private val failureFlow = MutableSharedFlow<Int>(extraBufferCapacity = 1)
        val failures = failureFlow.asSharedFlow()

        private val draft = MutableStateFlow<Map<EngineEffect, Int>>(emptyMap())

        val state: StateFlow<EngineEffectsUiState> =
            combine(observeEngineEffects(), draft) { snapshot, values ->
                EngineEffectsUiState(
                    enhancedEngine = snapshot.enhancedEngine,
                    controlsEnabled = snapshot.soundShapingEnabled,
                    effects =
                        EngineEffectUiModels(
                            EngineEffect.entries.map { effect ->
                                val stored = snapshot.settings.state(effect)
                                EngineEffectUiModel(effect, stored.enabled, values[effect] ?: stored.value)
                            },
                        ),
                    reverbRoom = snapshot.settings.reverbRoom,
                )
            }.catch { throwable ->
                if (throwable !is IOException) throw throwable
                Timber.w(throwable, "Unable to read engine effects")
                failureFlow.emit(R.string.error_unknown)
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EngineEffectsUiState())

        fun setEnabled(
            effect: EngineEffect,
            enabled: Boolean,
        ) = persist { updateEngineEffects.setEnabled(effect, enabled) }

        fun updateValueDraft(
            effect: EngineEffect,
            value: Int,
        ) = draft.update { it + (effect to value) }

        fun commitValue(effect: EngineEffect) {
            val value = draft.value[effect] ?: return
            persist(onFailure = { draft.update { it - effect } }) { updateEngineEffects.setValue(effect, value) }
        }

        fun setReverbRoom(room: ReverbRoom) = persist { updateEngineEffects.setReverbRoom(room) }

        private fun persist(
            onFailure: () -> Unit = {},
            block: suspend () -> Unit,
        ) {
            viewModelScope.launch {
                try {
                    block()
                } catch (exception: IOException) {
                    Timber.w(exception, "Unable to save engine effects")
                    onFailure()
                    failureFlow.emit(R.string.error_unknown)
                }
            }
        }
    }
