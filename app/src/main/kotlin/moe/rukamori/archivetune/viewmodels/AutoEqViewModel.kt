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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.equalizer.AutoEqEntry
import moe.rukamori.archivetune.equalizer.AutoEqForm
import moe.rukamori.archivetune.equalizer.AutoEqSettings
import moe.rukamori.archivetune.equalizer.AutoEqTone
import moe.rukamori.archivetune.equalizer.LoadAutoEqCatalogUseCase
import moe.rukamori.archivetune.equalizer.MAX_AUDIBLE_HZ
import moe.rukamori.archivetune.equalizer.MIN_AUDIBLE_HZ
import moe.rukamori.archivetune.equalizer.ObserveAutoEqUseCase
import moe.rukamori.archivetune.equalizer.REFERENCE_SAMPLE_RATE
import moe.rukamori.archivetune.equalizer.UpdateAutoEqUseCase
import moe.rukamori.archivetune.equalizer.logFrequencies
import moe.rukamori.archivetune.equalizer.toBiquad
import moe.rukamori.archivetune.equalizer.toSpec
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.ln

@Immutable
data class AutoEqCurveUiModel(
    val totalDb: List<Float>,
    val bands: List<AutoEqBandUiModel>,
    val rangeDb: Int,
)

@Immutable
data class AutoEqBandUiModel(
    val gainDb: List<Float>,
    val position: Float,
)

@Immutable
data class AutoEqSelectionUiModel(
    val path: String,
    val brand: String,
    val model: String,
    val source: String,
    val form: AutoEqForm,
    val preampDb: Float,
)

@Immutable
data class AutoEqCardUiState(
    val enabled: Boolean = false,
    val selection: AutoEqSelectionUiModel? = null,
    val tone: AutoEqTone = AutoEqTone.NEUTRAL,
    val curve: AutoEqCurveUiModel = AutoEqCurveUiModel(emptyList(), emptyList(), DEFAULT_RANGE_DB),
)

sealed interface AutoEqListItem {
    data class Brand(
        val key: String,
        val name: String,
    ) : AutoEqListItem

    data class Profile(
        val entry: AutoEqEntry,
    ) : AutoEqListItem
}

@Immutable
data class AutoEqListItems(
    private val values: List<AutoEqListItem>,
) {
    val size: Int get() = values.size

    operator fun get(index: Int): AutoEqListItem = values[index]
}

sealed interface AutoEqCatalogUiState {
    data object Loading : AutoEqCatalogUiState

    data class Ready(
        val items: AutoEqListItems,
        val totalCount: Int,
    ) : AutoEqCatalogUiState

    data object Error : AutoEqCatalogUiState
}

@Immutable
data class AutoEqPickerUiState(
    val visible: Boolean = false,
    val catalog: AutoEqCatalogUiState = AutoEqCatalogUiState.Loading,
    val category: AutoEqForm? = null,
    val pendingPath: String? = null,
    val selectionFailed: Boolean = false,
)

private sealed interface CatalogResult {
    data object Loading : CatalogResult

    data class Loaded(
        val entries: List<AutoEqEntry>,
    ) : CatalogResult

    data object Failed : CatalogResult
}

private data class PickerControls(
    val visible: Boolean = false,
    val category: AutoEqForm? = null,
    val pendingPath: String? = null,
    val selectionFailed: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AutoEqViewModel
    @Inject
    constructor(
        observeAutoEq: ObserveAutoEqUseCase,
        private val loadCatalog: LoadAutoEqCatalogUseCase,
        private val updateAutoEq: UpdateAutoEqUseCase,
    ) : ViewModel() {
        private val failureFlow = MutableSharedFlow<Int>(extraBufferCapacity = 1)
        val failures = failureFlow.asSharedFlow()

        private val catalogResult = MutableStateFlow<CatalogResult>(CatalogResult.Loading)
        private val queryFlow = MutableStateFlow("")
        private val controls = MutableStateFlow(PickerControls())
        private var catalogJob: Job? = null
        private var selectionJob: Job? = null

        val card: StateFlow<AutoEqCardUiState> =
            observeAutoEq()
                .map { it.toCardUiState() }
                .flowOn(Dispatchers.Default)
                .catch { throwable ->
                    if (throwable is CancellationException) throw throwable
                    failureFlow.emit(R.string.error_unknown)
                }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoEqCardUiState())

        private val filteredCatalog =
            combine(
                catalogResult,
                queryFlow,
                controls.map { it.category }.distinctUntilChanged(),
            ) { result, query, category -> Triple(result, query, category) }
                .mapLatest { (result, query, category) ->
                    when (result) {
                        CatalogResult.Loading -> AutoEqCatalogUiState.Loading
                        CatalogResult.Failed -> AutoEqCatalogUiState.Error
                        is CatalogResult.Loaded ->
                            AutoEqCatalogUiState.Ready(
                                items = result.entries.toListItems(query, category),
                                totalCount = result.entries.size,
                            )
                    }
                }.flowOn(Dispatchers.Default)

        val picker: StateFlow<AutoEqPickerUiState> =
            combine(filteredCatalog, controls) { catalog, current ->
                AutoEqPickerUiState(
                    visible = current.visible,
                    catalog = catalog,
                    category = current.category,
                    pendingPath = current.pendingPath,
                    selectionFailed = current.selectionFailed,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AutoEqPickerUiState())

        fun openPicker() {
            queryFlow.value = ""
            controls.value = PickerControls(visible = true)
            loadCatalogIfNeeded()
        }

        fun dismissPicker() {
            selectionJob?.cancel()
            controls.update { it.copy(visible = false, pendingPath = null, selectionFailed = false) }
        }

        fun retryCatalog() = loadCatalogIfNeeded()

        fun updateQuery(value: String) {
            queryFlow.value = value
        }

        fun selectCategory(category: AutoEqForm?) {
            controls.update { it.copy(category = category) }
        }

        fun selectProfile(entry: AutoEqEntry) {
            selectionJob?.cancel()
            controls.update { it.copy(pendingPath = entry.path, selectionFailed = false) }
            selectionJob =
                viewModelScope.launch {
                    try {
                        updateAutoEq.selectProfile(entry)
                        controls.update { it.copy(visible = false, pendingPath = null) }
                    } catch (exception: Exception) {
                        if (exception is CancellationException) throw exception
                        controls.update { it.copy(pendingPath = null, selectionFailed = true) }
                    }
                }
        }

        fun setEnabled(enabled: Boolean) = launchUpdate { updateAutoEq.setEnabled(enabled) }

        fun setTone(tone: AutoEqTone) = launchUpdate { updateAutoEq.setTone(tone) }

        fun clearProfile() {
            selectionJob?.cancel()
            controls.update { it.copy(pendingPath = null, selectionFailed = false) }
            launchUpdate { updateAutoEq.clearProfile() }
        }

        private fun loadCatalogIfNeeded() {
            if (catalogResult.value is CatalogResult.Loaded || catalogJob?.isActive == true) return
            catalogResult.value = CatalogResult.Loading
            catalogJob =
                viewModelScope.launch {
                    try {
                        catalogResult.value = CatalogResult.Loaded(loadCatalog())
                    } catch (exception: Exception) {
                        if (exception is CancellationException) throw exception
                        catalogResult.value = CatalogResult.Failed
                    }
                }
        }

        private fun launchUpdate(block: suspend () -> Unit) {
            viewModelScope.launch {
                try {
                    block()
                } catch (exception: Exception) {
                    if (exception is CancellationException) throw exception
                    failureFlow.emit(R.string.error_unknown)
                }
            }
        }
    }

private fun List<AutoEqEntry>.toListItems(
    query: String,
    category: AutoEqForm?,
): AutoEqListItems {
    val tokens = query.lowercase().split(' ').filter { it.isNotBlank() }
    val items = ArrayList<AutoEqListItem>()
    var previousBrand: String? = null
    for (entry in this) {
        if (category != null && entry.form != category) continue
        if (!tokens.all { entry.searchKey.contains(it) }) continue
        val brandKey = entry.brand.lowercase()
        if (brandKey != previousBrand) {
            items.add(AutoEqListItem.Brand(brandKey, entry.brand))
            previousBrand = brandKey
        }
        items.add(AutoEqListItem.Profile(entry))
    }
    return AutoEqListItems(items)
}

private fun AutoEqSettings.toCardUiState(): AutoEqCardUiState {
    val current = profile ?: return AutoEqCardUiState(tone = tone)
    val spec = current.toSpec(tone)
    val frequencies = logFrequencies(CURVE_POINTS)
    val responses =
        spec.filters.map { filter ->
            val biquad = filter.toBiquad(REFERENCE_SAMPLE_RATE)
            filter to frequencies.map { biquad.magnitudeDb(it, REFERENCE_SAMPLE_RATE).toFloat() }
        }
    val total = List(CURVE_POINTS) { index -> responses.sumOf { it.second[index].toDouble() }.toFloat() }
    val peak = total.maxOfOrNull { abs(it) } ?: 0f
    val bands =
        responses.map { (filter, gains) ->
            val position = ln(filter.frequencyHz / MIN_AUDIBLE_HZ) / ln(MAX_AUDIBLE_HZ / MIN_AUDIBLE_HZ)
            AutoEqBandUiModel(gains, position.toFloat().coerceIn(0f, 1f))
        }
    return AutoEqCardUiState(
        enabled = enabled,
        selection =
            AutoEqSelectionUiModel(
                path = current.path,
                brand = current.brand,
                model = current.model,
                source = current.source,
                form = current.form,
                preampDb = spec.preampDb,
            ),
        tone = tone,
        curve =
            AutoEqCurveUiModel(
                totalDb = total,
                bands = bands,
                rangeDb = maxOf(DEFAULT_RANGE_DB, ceil(peak / RANGE_STEP_DB).toInt() * RANGE_STEP_DB),
            ),
    )
}

private const val CURVE_POINTS = 128
private const val DEFAULT_RANGE_DB = 10
private const val RANGE_STEP_DB = 5
