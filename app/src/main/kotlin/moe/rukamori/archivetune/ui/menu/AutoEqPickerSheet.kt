/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package moe.rukamori.archivetune.ui.menu

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.equalizer.AutoEqEntry
import moe.rukamori.archivetune.equalizer.AutoEqForm
import moe.rukamori.archivetune.ui.component.BackAwareModalBottomSheet
import moe.rukamori.archivetune.viewmodels.AutoEqCatalogUiState
import moe.rukamori.archivetune.viewmodels.AutoEqListItem
import moe.rukamori.archivetune.viewmodels.AutoEqPickerUiState
import moe.rukamori.archivetune.viewmodels.AutoEqSelectionUiModel

@Composable
internal fun AutoEqPickerSheet(
    state: AutoEqPickerUiState,
    selection: AutoEqSelectionUiModel?,
    onQueryChange: (String) -> Unit,
    onCategoryChange: (AutoEqForm?) -> Unit,
    onProfileClick: (AutoEqEntry) -> Unit,
    onRetry: () -> Unit,
    onClearProfile: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    val updateQuery: (String) -> Unit = {
        query = it
        onQueryChange(it)
    }
    BackAwareModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.94f).imePadding().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val title = stringResource(R.string.eq_auto_title)
            val totalCount = (state.catalog as? AutoEqCatalogUiState.Ready)?.totalCount
            EqOverline(
                if (totalCount == null) {
                    title
                } else {
                    "$title · ${pluralStringResource(R.plurals.eq_auto_profile_count, totalCount, totalCount)}"
                },
            )
            Text(
                text = stringResource(R.string.eq_auto_select_headphones_title),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            OutlinedTextField(
                value = query,
                onValueChange = updateQuery,
                placeholder = { Text(text = stringResource(R.string.eq_auto_search)) },
                leadingIcon = { Icon(painter = painterResource(R.drawable.search), contentDescription = null) },
                trailingIcon =
                    if (query.isEmpty()) {
                        null
                    } else {
                        {
                            IconButton(onClick = { updateQuery("") }, shapes = IconButtonDefaults.shapes()) {
                                Icon(
                                    painter = painterResource(R.drawable.close),
                                    contentDescription = stringResource(R.string.eq_auto_clear_search),
                                )
                            }
                        }
                    },
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                EqPillChip(
                    label = stringResource(R.string.eq_auto_all),
                    selected = state.category == null,
                    onClick = { onCategoryChange(null) },
                )
                AutoEqForm.entries.forEach { form ->
                    EqPillChip(
                        label =
                            if (form == AutoEqForm.IN_EAR) {
                                stringResource(R.string.eq_auto_iem)
                            } else {
                                autoEqFormLabel(form)
                            },
                        selected = state.category == form,
                        onClick = { onCategoryChange(form) },
                    )
                }
            }
            if (selection != null) {
                SelectedProfileCard(selection)
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                CatalogContent(
                    catalog = state.catalog,
                    selectedPath = selection?.path,
                    pendingPath = state.pendingPath,
                    onProfileClick = onProfileClick,
                    onRetry = onRetry,
                )
            }
            if (state.selectionFailed) {
                Text(
                    text = stringResource(R.string.eq_auto_profile_failed),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.error,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = onClearProfile,
                    enabled = selection != null,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                ) {
                    Text(text = stringResource(R.string.eq_auto_clear_profile))
                }
                Button(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                ) {
                    Text(text = stringResource(android.R.string.cancel))
                }
            }
        }
    }
}

@Composable
private fun SelectedProfileCard(selection: AutoEqSelectionUiModel) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colors.inverseSurface,
        contentColor = colors.inverseOnSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            EarBadge(size = 52.dp, tint = colors.inverseOnSurface)
            Column(modifier = Modifier.weight(1f)) {
                EqOverlineOnContainer(selection.brand)
                Text(
                    text = selection.model,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${autoEqFormLabel(selection.form)} · ${selection.source}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Icon(
                painter = painterResource(R.drawable.check),
                contentDescription = stringResource(R.string.eq_auto_selected),
            )
        }
    }
}

@Composable
private fun EqOverlineOnContainer(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CatalogContent(
    catalog: AutoEqCatalogUiState,
    selectedPath: String?,
    pendingPath: String?,
    onProfileClick: (AutoEqEntry) -> Unit,
    onRetry: () -> Unit,
) {
    when (catalog) {
        AutoEqCatalogUiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator(modifier = Modifier.size(56.dp))
            }
        }

        AutoEqCatalogUiState.Error -> {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                Text(text = stringResource(R.string.eq_auto_catalog_failed), textAlign = TextAlign.Center)
                FilledTonalButton(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                    Text(text = stringResource(R.string.eq_auto_retry))
                }
            }
        }

        is AutoEqCatalogUiState.Ready -> {
            if (catalog.items.size == 0) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.eq_auto_no_results),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(
                        count = catalog.items.size,
                        key = { index ->
                            when (val item = catalog.items[index]) {
                                is AutoEqListItem.Brand -> "brand:${item.key}"
                                is AutoEqListItem.Profile -> "profile:${item.entry.path}"
                            }
                        },
                        contentType = { index -> if (catalog.items[index] is AutoEqListItem.Brand) "brand" else "profile" },
                    ) { index ->
                        when (val item = catalog.items[index]) {
                            is AutoEqListItem.Brand -> {
                                EqOverline(
                                    text = item.name,
                                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
                                )
                            }

                            is AutoEqListItem.Profile -> {
                                ProfileRow(
                                    entry = item.entry,
                                    selected = item.entry.path == selectedPath,
                                    pending = item.entry.path == pendingPath,
                                    onClick = { onProfileClick(item.entry) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileRow(
    entry: AutoEqEntry,
    selected: Boolean,
    pending: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        EarBadge(size = 48.dp, tint = colors.onSurfaceVariant)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = entry.model,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = autoEqFormLabel(entry.form), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Surface(shape = CircleShape, color = colors.surfaceContainerHighest) {
            EqOverline(text = entry.source, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        }
        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (pending) {
                LoadingIndicator(modifier = Modifier.size(28.dp))
            } else {
                RadioButton(selected = selected, onClick = null)
            }
        }
    }
}
