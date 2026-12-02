/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.component

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import moe.rukamori.archivetune.LocalAnimationsDisabled
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.playback.SmartMixCurves
import moe.rukamori.archivetune.playback.SmartMixFilterMode
import moe.rukamori.archivetune.playback.SmartMixStatus
import moe.rukamori.archivetune.playback.SmartMixStyle
import moe.rukamori.archivetune.playback.SmartMixTrack
import java.util.Locale
import kotlin.math.ln
import kotlin.math.roundToInt

@Composable
fun smartMixStyleLabel(style: SmartMixStyle): String =
    stringResource(
        when (style) {
            SmartMixStyle.SMOOTH -> R.string.smart_mix_style_smooth
            SmartMixStyle.RISE -> R.string.smart_mix_style_rise
            SmartMixStyle.FILTER -> R.string.smart_mix_style_filter
            SmartMixStyle.TAPE -> R.string.smart_mix_style_tape
        },
    )

@Composable
private fun smartMixStyleDescription(style: SmartMixStyle): String =
    stringResource(
        when (style) {
            SmartMixStyle.SMOOTH -> R.string.smart_mix_style_smooth_description
            SmartMixStyle.RISE -> R.string.smart_mix_style_rise_description
            SmartMixStyle.FILTER -> R.string.smart_mix_style_filter_description
            SmartMixStyle.TAPE -> R.string.smart_mix_style_tape_description
        },
    )

@DrawableRes
private fun smartMixStyleIcon(style: SmartMixStyle): Int =
    when (style) {
        SmartMixStyle.SMOOTH -> R.drawable.waves
        SmartMixStyle.RISE -> R.drawable.trending_up
        SmartMixStyle.FILTER -> R.drawable.filter_alt
        SmartMixStyle.TAPE -> R.drawable.speed
    }

@Composable
private fun smartMixSecondsText(durationMs: Long): String {
    val tenths = (durationMs / 100L).toInt()
    val value =
        if (tenths % 10 == 0) {
            (tenths / 10).toString()
        } else {
            String.format(Locale.getDefault(), "%.1f", tenths / 10f)
        }
    return stringResource(R.string.audio_crossfade_seconds, value)
}

@Composable
private fun rememberSmartMixDemoPlayhead(active: Boolean): State<Float>? {
    if (!active || LocalAnimationsDisabled.current) return null
    val transition = rememberInfiniteTransition(label = "smartMixDemo")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(durationMillis = DEMO_SWEEP_MS, delayMillis = DEMO_PAUSE_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
        label = "smartMixDemoPlayhead",
    )
}

@Composable
fun SmartMixCurveGraph(
    style: SmartMixStyle,
    playhead: () -> Float?,
    modifier: Modifier = Modifier,
    outgoingColor: Color = MaterialTheme.colorScheme.primary,
    incomingColor: Color = MaterialTheme.colorScheme.tertiary,
    guideColor: Color = MaterialTheme.colorScheme.outlineVariant,
    playheadColor: Color = MaterialTheme.colorScheme.onSurface,
    strokeWidth: Dp = 3.dp,
    detailed: Boolean = true,
) {
    Spacer(
        modifier =
            modifier.drawWithCache {
                val stroke = strokeWidth.toPx()
                val inset = stroke * 2f
                val width = size.width
                val plotHeight = (size.height - inset * 2f).coerceAtLeast(1f)

                fun yOf(value: Float): Float = inset + plotHeight * (1f - value.coerceIn(0f, 1f))

                val outgoingPath = Path()
                val incomingPath = Path()
                val detailPath = Path()
                val hasDetail = detailed && style != SmartMixStyle.SMOOTH
                for (index in 0..CURVE_SAMPLES) {
                    val t = index / CURVE_SAMPLES.toFloat()
                    val frame = SmartMixCurves.frame(style, t)
                    val x = t * width
                    val detail =
                        when (style) {
                            SmartMixStyle.TAPE -> (1f - frame.outgoingSpeed) / (1f - SmartMixCurves.MIN_TAPE_SPEED)
                            else -> filterAmount(frame.outgoingFilter.mode, frame.outgoingFilter.cutoffHz)
                        }
                    if (index == 0) {
                        outgoingPath.moveTo(x, yOf(frame.outgoingGain))
                        incomingPath.moveTo(x, yOf(frame.incomingGain))
                        detailPath.moveTo(x, yOf(detail))
                    } else {
                        outgoingPath.lineTo(x, yOf(frame.outgoingGain))
                        incomingPath.lineTo(x, yOf(frame.incomingGain))
                        detailPath.lineTo(x, yOf(detail))
                    }
                }
                val baseline = yOf(0f)
                val outgoingFill =
                    Path().apply {
                        addPath(outgoingPath)
                        lineTo(width, baseline)
                        lineTo(0f, baseline)
                        close()
                    }
                val incomingFill =
                    Path().apply {
                        addPath(incomingPath)
                        lineTo(width, baseline)
                        lineTo(0f, baseline)
                        close()
                    }
                val outgoingBrush = Brush.verticalGradient(listOf(outgoingColor.copy(alpha = FILL_ALPHA), Color.Transparent), startY = inset, endY = baseline)
                val incomingBrush = Brush.verticalGradient(listOf(incomingColor.copy(alpha = FILL_ALPHA), Color.Transparent), startY = inset, endY = baseline)
                val curveStroke = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val detailStroke =
                    Stroke(
                        width = stroke * 0.6f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(stroke * 1.6f, stroke * 2.2f)),
                    )
                val guideStroke = 1.dp.toPx()
                val guideDash = PathEffect.dashPathEffect(floatArrayOf(guideStroke * 4f, guideStroke * 4f))

                onDrawBehind {
                    drawLine(guideColor, Offset(0f, baseline), Offset(width, baseline), strokeWidth = guideStroke)
                    if (detailed) {
                        drawLine(guideColor, Offset(0f, yOf(1f)), Offset(width, yOf(1f)), strokeWidth = guideStroke, pathEffect = guideDash)
                    }
                    drawPath(outgoingFill, outgoingBrush)
                    drawPath(incomingFill, incomingBrush)
                    if (hasDetail) drawPath(detailPath, outgoingColor.copy(alpha = DETAIL_ALPHA), style = detailStroke)
                    drawPath(outgoingPath, outgoingColor, style = curveStroke)
                    drawPath(incomingPath, incomingColor, style = curveStroke)
                    val head = playhead() ?: return@onDrawBehind
                    val headProgress = head.coerceIn(0f, 1f)
                    val x = headProgress * width
                    val frame = SmartMixCurves.frame(style, headProgress)
                    drawLine(playheadColor.copy(alpha = PLAYHEAD_ALPHA), Offset(x, inset), Offset(x, baseline), strokeWidth = guideStroke * 1.5f)
                    drawCircle(outgoingColor, radius = stroke * 1.7f, center = Offset(x, yOf(frame.outgoingGain)))
                    drawCircle(incomingColor, radius = stroke * 1.7f, center = Offset(x, yOf(frame.incomingGain)))
                }
            },
    )
}

private fun filterAmount(
    mode: SmartMixFilterMode,
    cutoffHz: Float,
): Float {
    if (mode == SmartMixFilterMode.NONE || cutoffHz <= 0f) return 0f
    val span = ln(SmartMixCurves.MAX_FILTER_HZ / SmartMixCurves.MIN_FILTER_HZ)
    val position = (ln(cutoffHz.coerceIn(SmartMixCurves.MIN_FILTER_HZ, SmartMixCurves.MAX_FILTER_HZ) / SmartMixCurves.MIN_FILTER_HZ) / span).coerceIn(0f, 1f)
    return if (mode == SmartMixFilterMode.HIGH_PASS) position * HIGH_PASS_DISPLAY_GAIN else 1f - position
}

@Composable
fun SmartMixHero(
    status: SmartMixStatus,
    style: SmartMixStyle,
    durationSeconds: Float,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val mixing = status as? SmartMixStatus.Mixing
    val queued = status as? SmartMixStatus.Queued
    val outgoing = mixing?.outgoing ?: queued?.outgoing
    val incoming = mixing?.incoming ?: queued?.incoming
    val displayStyle = mixing?.style ?: style
    val displayDurationMs = queued?.fadeDurationMs ?: (durationSeconds * 1000f).roundToInt().toLong()

    val animatedProgress by animateFloatAsState(
        targetValue = mixing?.progress ?: 0f,
        animationSpec = motion.defaultEffectsSpec(),
        label = "smartMixProgress",
    )
    val demoPlayhead = rememberSmartMixDemoPlayhead(active = mixing == null && status != SmartMixStatus.Off)
    val liveFrame = mixing?.let { SmartMixCurves.frame(it.style, it.progress) }
    val curveDescription = stringResource(R.string.smart_mix_curve_description, smartMixStyleLabel(displayStyle))
    val progressState = mixing?.let { stringResource(R.string.smart_mix_progress_state, (it.progress * 100f).roundToInt()) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(HeroCornerRadius),
        color = colors.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(HeroPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmartMixStatusPill(status = status)
                Spacer(Modifier.weight(1f))
                Text(
                    text = stringResource(R.string.smart_mix_style_duration, smartMixStyleLabel(displayStyle), smartMixSecondsText(displayDurationMs)),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                SmartMixDeck(
                    track = outgoing,
                    label = stringResource(R.string.smart_mix_deck_current),
                    accent = colors.primary,
                    accentContainer = colors.primaryContainer,
                    onAccentContainer = colors.onPrimaryContainer,
                    emphasis = liveFrame?.outgoingGain ?: 1f,
                    spinning = mixing != null,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier =
                        Modifier
                            .padding(top = DeckArtworkSize / 2 - BridgeSize / 2)
                            .size(BridgeSize)
                            .background(colors.secondaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.arrow_forward),
                        contentDescription = stringResource(R.string.smart_mix_mixes_into),
                        tint = colors.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                SmartMixDeck(
                    track = incoming,
                    label = stringResource(R.string.smart_mix_deck_next),
                    accent = colors.tertiary,
                    accentContainer = colors.tertiaryContainer,
                    onAccentContainer = colors.onTertiaryContainer,
                    emphasis = liveFrame?.incomingGain?.coerceAtLeast(DECK_MIN_EMPHASIS) ?: 1f,
                    spinning = mixing != null,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(20.dp))

            SmartMixCurveGraph(
                style = displayStyle,
                playhead = {
                    when {
                        mixing != null -> animatedProgress
                        else -> demoPlayhead?.value
                    }
                },
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(HeroGraphHeight)
                        .semantics {
                            contentDescription = curveDescription
                            if (progressState != null && mixing != null) {
                                stateDescription = progressState
                                progressBarRangeInfo = ProgressBarRangeInfo(mixing.progress, 0f..1f)
                            }
                        },
            )

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                SmartMixLegend(color = colors.primary, label = stringResource(R.string.smart_mix_deck_current))
                SmartMixLegend(color = colors.tertiary, label = stringResource(R.string.smart_mix_deck_next))
            }

            val message =
                when (status) {
                    SmartMixStatus.Off -> stringResource(R.string.smart_mix_hero_off)
                    SmartMixStatus.Waiting -> stringResource(R.string.smart_mix_hero_waiting)
                    else -> null
                }
            AnimatedContent(
                targetState = message,
                transitionSpec = { fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
                label = "smartMixHeroMessage",
            ) { text ->
                if (text != null) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SmartMixStatusPill(status: SmartMixStatus) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val (container, content, label) =
        when (status) {
            is SmartMixStatus.Mixing -> Triple(colors.primary, colors.onPrimary, stringResource(R.string.smart_mix_status_mixing))
            is SmartMixStatus.Queued -> Triple(colors.secondaryContainer, colors.onSecondaryContainer, stringResource(R.string.smart_mix_status_queued))
            SmartMixStatus.Waiting -> Triple(colors.surfaceContainerHighest, colors.onSurfaceVariant, stringResource(R.string.smart_mix_status_waiting))
            SmartMixStatus.Off -> Triple(colors.surfaceContainerHighest, colors.onSurfaceVariant, stringResource(R.string.dark_theme_off))
        }
    val animatedContainer by animateColorAsState(container, motion.defaultEffectsSpec(), label = "smartMixPillContainer")
    val animatedContent by animateColorAsState(content, motion.defaultEffectsSpec(), label = "smartMixPillContent")
    val pulsing = status is SmartMixStatus.Mixing && !LocalAnimationsDisabled.current
    val dotAlpha =
        if (pulsing) {
            rememberInfiniteTransition(label = "smartMixPulse")
                .animateFloat(
                    initialValue = 1f,
                    targetValue = 0.35f,
                    animationSpec = infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse),
                    label = "smartMixPulseAlpha",
                ).value
        } else {
            1f
        }

    Row(
        modifier =
            Modifier
                .clip(CircleShape)
                .background(animatedContainer)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .size(8.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .background(animatedContent, CircleShape),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = animatedContent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SmartMixDeck(
    track: SmartMixTrack?,
    label: String,
    accent: Color,
    accentContainer: Color,
    onAccentContainer: Color,
    emphasis: Float,
    spinning: Boolean,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    val animatedEmphasis by animateFloatAsState(emphasis, motion.defaultEffectsSpec(), label = "smartMixDeckEmphasis")
    val rotation =
        if (spinning && !LocalAnimationsDisabled.current) {
            rememberInfiniteTransition(label = "smartMixDeckSpin")
                .animateFloat(
                    initialValue = 0f,
                    targetValue = 360f,
                    animationSpec = infiniteRepeatable(tween(DECK_SPIN_MS, easing = LinearEasing)),
                    label = "smartMixDeckRotation",
                )
        } else {
            null
        }
    val artworkShape = MaterialShapes.Cookie9Sided.toShape()

    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier =
                Modifier
                    .size(DeckArtworkSize)
                    .graphicsLayer {
                        alpha = DECK_MIN_ALPHA + (1f - DECK_MIN_ALPHA) * animatedEmphasis
                        rotationZ = rotation?.value ?: 0f
                    }.clip(artworkShape)
                    .background(accentContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.music_note),
                contentDescription = null,
                tint = onAccentContainer,
                modifier = Modifier.size(32.dp),
            )
            track?.artworkUri?.let { artwork ->
                AsyncImage(
                    model = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (track != null) {
            Text(
                text = track.title ?: stringResource(R.string.unknown),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            track.artist?.let { artist ->
                Text(
                    text = artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SmartMixLegend(
    color: Color,
    label: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .width(14.dp)
                    .height(4.dp)
                    .background(color, CircleShape),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun SmartMixStylePicker(
    selected: SmartMixStyle,
    onSelect: (SmartMixStyle) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val demoPlayhead = rememberSmartMixDemoPlayhead(active = enabled)
    Column(
        modifier = modifier.selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(TileGap),
    ) {
        SmartMixStyle.entries.chunked(TILE_COLUMNS).forEach { rowStyles ->
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(TileGap),
            ) {
                rowStyles.forEach { style ->
                    SmartMixStyleTile(
                        style = style,
                        selected = style == selected,
                        enabled = enabled,
                        playhead = { if (style == selected) demoPlayhead?.value else null },
                        onClick = { onSelect(style) },
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                    )
                }
                repeat(TILE_COLUMNS - rowStyles.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun SmartMixStyleTile(
    style: SmartMixStyle,
    selected: Boolean,
    enabled: Boolean,
    playhead: () -> Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) TileSelectedCorner else TileCorner,
        animationSpec = motion.fastSpatialSpec(),
        label = "smartMixTileCorner",
    )
    val container by animateColorAsState(
        targetValue = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        animationSpec = motion.defaultEffectsSpec(),
        label = "smartMixTileContainer",
    )
    val content = if (selected) colors.onPrimaryContainer else colors.onSurface
    val supporting = if (selected) colors.onPrimaryContainer.copy(alpha = SUPPORTING_ALPHA) else colors.onSurfaceVariant
    val badgeShape = if (selected) MaterialShapes.Cookie9Sided.toShape() else CircleShape

    Surface(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(cornerRadius),
        color = container,
        contentColor = content,
        modifier =
            modifier
                .alpha(if (enabled) 1f else DISABLED_ALPHA)
                .semantics { role = Role.RadioButton },
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxHeight()
                    .padding(TilePadding),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier =
                        Modifier
                            .size(TileBadgeSize)
                            .background(if (selected) colors.primary else colors.secondaryContainer, badgeShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(smartMixStyleIcon(style)),
                        contentDescription = null,
                        tint = if (selected) colors.onPrimary else colors.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                if (selected) {
                    Icon(
                        painter = painterResource(R.drawable.check),
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = smartMixStyleLabel(style),
                style = MaterialTheme.typography.titleSmallEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = smartMixStyleDescription(style),
                style = MaterialTheme.typography.bodySmall,
                color = supporting,
                minLines = 2,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(12.dp))
            SmartMixCurveGraph(
                style = style,
                playhead = playhead,
                outgoingColor = if (selected) colors.primary else colors.onSurfaceVariant,
                incomingColor = colors.tertiary,
                guideColor = if (selected) colors.onPrimaryContainer.copy(alpha = GUIDE_ALPHA) else colors.outlineVariant,
                playheadColor = content,
                strokeWidth = 2.dp,
                detailed = false,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(TileGraphHeight),
            )
        }
    }
}

private val HeroCornerRadius = 32.dp
private val HeroPadding = 20.dp
private val HeroGraphHeight = 116.dp
private val DeckArtworkSize = 84.dp
private val BridgeSize = 36.dp
private val TileGap = 8.dp
private val TileCorner = 20.dp
private val TileSelectedCorner = 32.dp
private val TilePadding = 16.dp
private val TileBadgeSize = 40.dp
private val TileGraphHeight = 40.dp
private const val TILE_COLUMNS = 2
private const val CURVE_SAMPLES = 72
private const val FILL_ALPHA = 0.28f
private const val DETAIL_ALPHA = 0.55f
private const val PLAYHEAD_ALPHA = 0.6f
private const val GUIDE_ALPHA = 0.25f
private const val SUPPORTING_ALPHA = 0.78f
private const val DISABLED_ALPHA = 0.38f
private const val HIGH_PASS_DISPLAY_GAIN = 2.2f
private const val DECK_MIN_EMPHASIS = 0.15f
private const val DECK_MIN_ALPHA = 0.4f
private const val DEMO_SWEEP_MS = 3_200
private const val DEMO_PAUSE_MS = 700
private const val PULSE_MS = 900
private const val DECK_SPIN_MS = 9_000
