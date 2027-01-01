/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.equalizer

import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

class ObserveAutoEqUseCase
    @Inject
    constructor(
        private val repository: AutoEqRepository,
    ) {
        operator fun invoke(): Flow<AutoEqSettings> = repository.settings
    }

class LoadAutoEqCatalogUseCase
    @Inject
    constructor(
        private val repository: AutoEqRepository,
    ) {
        suspend operator fun invoke(): List<AutoEqEntry> = repository.loadCatalog()
    }

class UpdateAutoEqUseCase
    @Inject
    constructor(
        private val repository: AutoEqRepository,
    ) {
        suspend fun selectProfile(entry: AutoEqEntry) = repository.selectProfile(entry)

        suspend fun setEnabled(enabled: Boolean) = repository.setEnabled(enabled)

        suspend fun setTone(tone: AutoEqTone) = repository.setTone(tone)

        suspend fun clearProfile() = repository.clearProfile()
    }
