/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalComposeUiApi::class)

package moe.rukamori.archivetune.logcat.floating

import android.view.MotionEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.logcat.LogcatLevel
import moe.rukamori.archivetune.ui.screens.settings.LogcatEmptyState
import moe.rukamori.archivetune.ui.screens.settings.LogcatEntryItem
import moe.rukamori.archivetune.ui.screens.settings.LogcatErrorState
import moe.rukamori.archivetune.ui.screens.settings.LogcatLevelFilters
import moe.rukamori.archivetune.viewmodels.LogcatUiEntries
import kotlin.math.hypot

@Immutable
internal data class FloatingLogUiState(
    val entries: LogcatUiEntries?,
    val selectedLevels: Set<LogcatLevel>,
    val errorCount: Int,
    val isPaused: Boolean,
    val isMinimized: Boolean,
    val hasFailed: Boolean,
)

@Composable
internal fun FloatingLogWindow(
    state: FloatingLogUiState,
    onMove: (Float, Float) -> Unit,
    onResize: (Float, Float) -> Unit,
    onToggleLevel: (LogcatLevel) -> Unit,
    onTogglePaused: () -> Unit,
    onClear: () -> Unit,
    onMinimize: () -> Unit,
    onExpand: () -> Unit,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onCopy: (String) -> Unit,
    onToggleExpanded: (String) -> Unit,
) {
    if (state.isMinimized) {
        FloatingLogBubble(
            errorCount = state.errorCount,
            onMove = onMove,
            onExpand = onExpand,
        )
        return
    }
    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box {
            Column(modifier = Modifier.fillMaxSize()) {
                FloatingLogHeader(
                    isPaused = state.isPaused,
                    onMove = onMove,
                    onTogglePaused = onTogglePaused,
                    onClear = onClear,
                    onMinimize = onMinimize,
                    onClose = onClose,
                )
                LogcatLevelFilters(
                    selectedLevels = state.selectedLevels,
                    onToggleLevel = onToggleLevel,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                Box(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    val entries = state.entries
                    when {
                        state.hasFailed -> {
                            LogcatErrorState(
                                message = stringResource(R.string.error_unknown),
                                onRetry = onRetry,
                                modifier = Modifier.verticalScroll(rememberScrollState()),
                            )
                        }

                        entries == null -> {
                            LoadingIndicator(modifier = Modifier.size(48.dp))
                        }

                        entries.isEmpty() -> {
                            LogcatEmptyState(
                                modifier =
                                    Modifier
                                        .fillMaxSize()
                                        .verticalScroll(rememberScrollState()),
                            )
                        }

                        else -> {
                            FloatingLogList(
                                entries = entries,
                                onCopy = onCopy,
                                onToggleExpanded = onToggleExpanded,
                            )
                        }
                    }
                }
            }
            FloatingLogResizeHandle(
                onResize = onResize,
                modifier = Modifier.align(Alignment.BottomEnd),
            )
        }
    }
}

@Composable
private fun FloatingLogHeader(
    isPaused: Boolean,
    onMove: (Float, Float) -> Unit,
    onTogglePaused: () -> Unit,
    onClear: () -> Unit,
    onMinimize: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier =
                    Modifier
                        .weight(1f)
                        .height(48.dp)
                        .rawDrag(onDrag = onMove)
                        .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.drag_handle),
                    contentDescription = null,
                )
                Text(
                    text = stringResource(R.string.debug_logs),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onTogglePaused) {
                Icon(
                    painter = painterResource(if (isPaused) R.drawable.play else R.drawable.pause),
                    contentDescription =
                        stringResource(if (isPaused) R.string.resume_logs else R.string.widget_pause),
                )
            }
            IconButton(onClick = onClear) {
                Icon(
                    painter = painterResource(R.drawable.clear_all),
                    contentDescription = stringResource(R.string.clear),
                )
            }
            IconButton(onClick = onMinimize) {
                Icon(
                    painter = painterResource(R.drawable.remove),
                    contentDescription = stringResource(R.string.floating_log_minimize),
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    painter = painterResource(R.drawable.close),
                    contentDescription = stringResource(R.string.close),
                )
            }
        }
    }
}

@Composable
private fun FloatingLogList(
    entries: LogcatUiEntries,
    onCopy: (String) -> Unit,
    onToggleExpanded: (String) -> Unit,
) {
    val listState = rememberLazyListState()
    var followLatest by remember { mutableStateOf(true) }
    val userScrollConnection =
        remember {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource,
                ): Offset {
                    if (source == NestedScrollSource.UserInput && (consumed.y != 0f || available.y != 0f)) {
                        followLatest = false
                    }
                    return Offset.Zero
                }
            }
        }

    LaunchedEffect(entries.lastOrNull()?.id, followLatest) {
        if (followLatest && entries.isNotEmpty()) {
            listState.scrollToItem(entries.lastIndex)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier =
                Modifier
                    .fillMaxSize()
                    .nestedScroll(userScrollConnection),
            contentPadding = PaddingValues(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(
                items = entries,
                key = { _, entry -> entry.id },
                contentType = { _, entry -> entry.level },
            ) { index, entry ->
                LogcatEntryItem(
                    entry = entry,
                    index = index,
                    count = entries.size,
                    onCopy = onCopy,
                    onToggleExpanded = onToggleExpanded,
                )
            }
        }
        if (!followLatest) {
            SmallFloatingActionButton(
                onClick = { followLatest = true },
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.arrow_downward),
                    contentDescription = stringResource(R.string.jump_to_latest_log),
                )
            }
        }
    }
}

@Composable
private fun FloatingLogBubble(
    errorCount: Int,
    onMove: (Float, Float) -> Unit,
    onExpand: () -> Unit,
) {
    val description = pluralStringResource(R.plurals.floating_log_error_count, errorCount, errorCount)
    val expandLabel = stringResource(R.string.floating_log_expand)
    Surface(
        modifier =
            Modifier
                .fillMaxSize()
                .rawDrag(onDrag = onMove, onTap = onExpand)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    contentDescription = description
                    onClick(label = expandLabel) {
                        onExpand()
                        true
                    }
                },
        shape = CircleShape,
        color =
            if (errorCount > 0) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                painter = painterResource(R.drawable.manage_search),
                contentDescription = null,
            )
            Text(
                text = errorCount.toString(),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FloatingLogResizeHandle(
    onResize: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val description = stringResource(R.string.floating_log_resize)
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(
        modifier =
            modifier
                .size(32.dp)
                .rawDrag(onDrag = onResize)
                .semantics { contentDescription = description },
    ) {
        val stroke = 2.dp.toPx()
        val inset = 8.dp.toPx()
        drawLine(
            color = color,
            start = Offset(inset, size.height - inset),
            end = Offset(size.width - inset, inset),
            strokeWidth = stroke,
        )
        drawLine(
            color = color,
            start = Offset(size.width / 2, size.height - inset),
            end = Offset(size.width - inset, size.height / 2),
            strokeWidth = stroke,
        )
    }
}

@Composable
private fun Modifier.rawDrag(
    onDrag: (Float, Float) -> Unit,
    onTap: () -> Unit = {},
): Modifier {
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val gesture = remember { RawDragGesture() }
    return pointerInteropFilter { event ->
        gesture.onTouchEvent(event, touchSlop, onDrag, onTap)
    }
}

private class RawDragGesture {
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragging = false

    fun onTouchEvent(
        event: MotionEvent,
        touchSlop: Float,
        onDrag: (Float, Float) -> Unit,
        onTap: () -> Unit,
    ): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                lastX = downX
                lastY = downY
                dragging = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (!dragging && hypot(event.rawX - downX, event.rawY - downY) > touchSlop) {
                    dragging = true
                }
                if (dragging) {
                    onDrag(event.rawX - lastX, event.rawY - lastY)
                    lastX = event.rawX
                    lastY = event.rawY
                }
            }

            MotionEvent.ACTION_UP -> {
                if (!dragging) onTap()
            }
        }
        return true
    }
}
