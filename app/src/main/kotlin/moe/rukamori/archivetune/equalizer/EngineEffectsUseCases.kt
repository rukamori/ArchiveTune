/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveEngineEffectsUseCase
    @Inject
    constructor(
        private val repository: EngineEffectsRepository,
    ) {
        operator fun invoke(): Flow<EngineEffectsSnapshot> = repository.observe()
    }

class UpdateEngineEffectsUseCase
    @Inject
    constructor(
        private val repository: EngineEffectsRepository,
    ) {
        suspend fun setEnabled(
            effect: EngineEffect,
            enabled: Boolean,
        ) = repository.setEnabled(effect, enabled)

        suspend fun setValue(
            effect: EngineEffect,
            value: Int,
        ) = repository.setValue(effect, value)

        suspend fun setReverbRoom(room: ReverbRoom) = repository.setReverbRoom(room)
    }
