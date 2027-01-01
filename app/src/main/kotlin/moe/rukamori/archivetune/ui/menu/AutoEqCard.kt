/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.menu

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.equalizer.AutoEqForm
import moe.rukamori.archivetune.equalizer.AutoEqTone
import moe.rukamori.archivetune.viewmodels.AutoEqCardUiState
import moe.rukamori.archivetune.viewmodels.AutoEqCurveUiModel
import java.util.Locale

@Composable
internal fun AutoEqCard(
    state: AutoEqCardUiState,
    onOpenPicker: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onToneChange: (AutoEqTone) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val selection = state.selection
    val title = stringResource(R.string.eq_auto_title)
    val header =
        if (selection == null) {
            title
        } else {
            listOf(title, selection.source, stringResource(R.string.eq_auto_preamp, selection.preampDb)).joinToString(" · ")
        }
    val enableDescription = stringResource(R.string.eq_auto_enable)
    Surface(modifier = modifier, shape = MaterialTheme.shapes.extraLargeIncreased, color = colors.surfaceContainerLow) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            EqOverline(header)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    onClick = onOpenPicker,
                    shape = MaterialTheme.shapes.large,
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        EarBadge(size = 52.dp, tint = colors.onSurfaceVariant)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = selection?.model ?: stringResource(R.string.eq_auto_select_headphones),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text =
                                    if (selection == null) {
                                        stringResource(R.string.eq_auto_database_hint)
                                    } else {
                                        listOfNotNull(
                                            selection.brand,
                                            autoEqFormLabel(selection.form),
                                            if (selection.form == AutoEqForm.IN_EAR) stringResource(R.string.eq_auto_iem) else null,
                                        ).joinToString(" · ")
                                    },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Icon(painter = painterResource(R.drawable.navigate_next), contentDescription = null)
                    }
                }
                Switch(
                    checked = state.enabled,
                    onCheckedChange = onEnabledChange,
                    enabled = selection != null,
                    modifier = Modifier.semantics { contentDescription = enableDescription },
                )
            }
            AutoEqCurveGraph(
                curve = state.curve,
                active = state.enabled,
                modifier = Modifier.fillMaxWidth().height(CurveGraphHeight),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AutoEqTone.entries.forEach { tone ->
                    EqPillChip(
                        label =
                            stringResource(
                                when (tone) {
                                    AutoEqTone.NEUTRAL -> R.string.eq_auto_tone_neutral
                                    AutoEqTone.BASS -> R.string.eq_auto_tone_bass
                                    AutoEqTone.TREBLE -> R.string.eq_auto_tone_treble
                                    AutoEqTone.V_SHAPE -> R.string.eq_auto_tone_v_shape
                                },
                            ),
                        selected = state.tone == tone,
                        enabled = selection != null,
                        onClick = { onToneChange(tone) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun EqOverline(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace, letterSpacing = 2.sp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
internal fun EqPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = { if (!selected) onClick() },
        enabled = enabled,
        shape = CircleShape,
        color = if (selected) colors.inverseSurface else Color.Transparent,
        contentColor = if (selected) colors.inverseOnSurface else colors.onSurface,
        border = if (selected) null else BorderStroke(1.dp, colors.outline),
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .alpha(if (enabled) 1f else 0.38f)
                .semantics { role = Role.RadioButton },
    ) {
        Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(text = label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun EarBadge(
    size: Dp,
    tint: Color,
) {
    Box(
        modifier = Modifier.size(size).border(1.dp, tint.copy(alpha = 0.4f), MaterialTheme.shapes.medium),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painter = painterResource(R.drawable.ear), contentDescription = null, tint = tint, modifier = Modifier.size(size / 2))
    }
}

@Composable
internal fun autoEqFormLabel(form: AutoEqForm): String =
    stringResource(
        when (form) {
            AutoEqForm.OVER_EAR -> R.string.eq_auto_over_ear
            AutoEqForm.IN_EAR -> R.string.eq_auto_in_ear
            AutoEqForm.EARBUD -> R.string.eq_auto_earbud
        },
    )

@Composable
private fun AutoEqCurveGraph(
    curve: AutoEqCurveUiModel,
    active: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val lineColor = if (active) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.7f)
    val bandAlpha = if (active) 0.28f else 0.14f
    val labelColor = colors.onSurfaceVariant
    val gridColor = colors.outlineVariant
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
    val maximumLabel = stringResource(R.string.eq_auto_range_positive, curve.rangeDb)
    val minimumLabel = stringResource(R.string.eq_auto_range_negative, curve.rangeDb)
    val lowLabel = stringResource(R.string.eq_auto_frequency_low)
    val midLabel = stringResource(R.string.eq_auto_frequency_mid)
    val highLabel = stringResource(R.string.eq_auto_frequency_high)
    val top = remember(textMeasurer, maximumLabel, labelStyle) { textMeasurer.measure(maximumLabel, labelStyle) }
    val bottom = remember(textMeasurer, minimumLabel, labelStyle) { textMeasurer.measure(minimumLabel, labelStyle) }
    val low = remember(textMeasurer, lowLabel, labelStyle) { textMeasurer.measure(lowLabel, labelStyle) }
    val mid = remember(textMeasurer, midLabel, labelStyle) { textMeasurer.measure(midLabel, labelStyle) }
    val high = remember(textMeasurer, highLabel, labelStyle) { textMeasurer.measure(highLabel, labelStyle) }
    val description = stringResource(R.string.eq_response_curve)
    Canvas(modifier = modifier.semantics { contentDescription = description }) {
        val gap = 8.dp.toPx()
        val left = top.size.width + gap
        val right = size.width - bottom.size.width - gap
        val plotBottom = size.height - low.size.height - gap
        val width = (right - left).coerceAtLeast(1f)
        val zero = plotBottom / 2f

        fun y(gainDb: Float): Float = zero - zero * (gainDb / curve.rangeDb).coerceIn(-1f, 1f)

        fun x(
            index: Int,
            count: Int,
        ): Float = left + width * index / (count - 1)

        fun path(values: List<Float>): Path =
            Path().apply {
                values.forEachIndexed { index, value ->
                    if (index == 0) moveTo(x(index, values.size), y(value)) else lineTo(x(index, values.size), y(value))
                }
            }

        drawLine(gridColor, Offset(left, zero), Offset(right, zero), 1.dp.toPx())
        curve.bands.forEach { band ->
            val fill =
                path(band.gainDb).apply {
                    lineTo(right, zero)
                    lineTo(left, zero)
                    close()
                }
            drawPath(fill, Color.hsv(band.position * 300f, 0.6f, 0.85f, bandAlpha))
        }
        if (curve.totalDb.size > 1) {
            drawPath(
                path = path(curve.totalDb),
                color = lineColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        drawText(top, labelColor, Offset(0f, 0f))
        drawText(bottom, labelColor, Offset(size.width - bottom.size.width, plotBottom - bottom.size.height))
        val labelTop = size.height - low.size.height
        drawText(low, labelColor, Offset(left, labelTop))
        drawText(mid, labelColor, Offset(left + width * MID_FREQUENCY_POSITION - mid.size.width / 2f, labelTop))
        drawText(high, labelColor, Offset(right - high.size.width, labelTop))
    }
}

private val CurveGraphHeight = 112.dp
private const val MID_FREQUENCY_POSITION = 0.566f
