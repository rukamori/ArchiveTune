/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package moe.rukamori.archivetune.ui.menu

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.PlaybackParameters
import kotlinx.coroutines.launch
import moe.rukamori.archivetune.LocalAnimationsDisabled
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.EnableHapticFeedbackKey
import moe.rukamori.archivetune.ui.component.BackAwareModalBottomSheet
import moe.rukamori.archivetune.ui.component.MenuRowIcon
import moe.rukamori.archivetune.ui.component.MenuRowTone
import moe.rukamori.archivetune.ui.component.RollingText
import moe.rukamori.archivetune.ui.player.EditorialMorphShape
import moe.rukamori.archivetune.utils.makeTimeString
import moe.rukamori.archivetune.utils.rememberPreference
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt

private const val TempoMin = 0.25f
private const val TempoMax = 2f
private const val PitchMin = 0.25f
private const val PitchMax = 2f
private const val MultiplierStep = 0.01f
private const val MatchTolerance = 0.005f
private const val SemitoneLimit = 12
private const val HapticStepsPerUnit = 20
private val QuickMultipliers = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private val QuickSemitones = listOf(-12, -7, -5, 0, 5, 7, 12)
private val TempoPitchMono = FontFamily.Monospace
private val StyleTileWidth = 116.dp
private val StyleGlyphSize = 44.dp
private val BadgeSize = 56.dp
private val ReadoutDividerHeight = 56.dp

private enum class PitchMode {
    Semitones,
    Multiplier,
}

private enum class TempoPitchStyle(
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
    val tempo: Float,
    val pitch: Float,
) {
    Original(R.string.tempo_pitch_style_original, R.drawable.music_note, 1f, 1f),
    Slowed(R.string.tempo_pitch_style_slowed, R.drawable.slow_motion_video, 0.85f, 0.85f),
    Daycore(R.string.tempo_pitch_style_daycore, R.drawable.waves, 0.75f, 0.75f),
    Practice(R.string.tempo_pitch_style_practice, R.drawable.tune, 0.75f, 1f),
    SpedUp(R.string.tempo_pitch_style_sped_up, R.drawable.fast_forward, 1.2f, 1f),
    Nightcore(R.string.tempo_pitch_style_nightcore, R.drawable.bolt, 1.25f, 1.25f),
    Chipmunk(R.string.tempo_pitch_style_chipmunk, R.drawable.mic, 1f, semitonesToPitch(7)),
    Deep(R.string.tempo_pitch_style_deep, R.drawable.graphic_eq, 1f, semitonesToPitch(-5)),
    ;

    val isTape: Boolean
        get() = abs(tempo - pitch) < MatchTolerance && abs(tempo - 1f) >= MatchTolerance

    fun matches(
        tempo: Float,
        pitch: Float,
    ): Boolean = abs(this.tempo - tempo) < MatchTolerance && abs(this.pitch - pitch) < MatchTolerance
}

private fun TempoPitchStyle.polygon(): RoundedPolygon =
    when (this) {
        TempoPitchStyle.Original -> MaterialShapes.Circle
        TempoPitchStyle.Slowed -> MaterialShapes.Cookie6Sided
        TempoPitchStyle.Daycore -> MaterialShapes.Flower
        TempoPitchStyle.Practice -> MaterialShapes.Cookie4Sided
        TempoPitchStyle.SpedUp -> MaterialShapes.Gem
        TempoPitchStyle.Nightcore -> MaterialShapes.SoftBurst
        TempoPitchStyle.Chipmunk -> MaterialShapes.Clover4Leaf
        TempoPitchStyle.Deep -> MaterialShapes.Cookie9Sided
    }

@Composable
fun TempoPitchBottomSheet(onDismiss: () -> Unit) {
    val playerConnection = LocalPlayerConnection.current ?: return
    val playbackParameters by playerConnection.playbackParameters.collectAsStateWithLifecycle()
    val mediaMetadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val (enableHapticFeedback) = rememberPreference(EnableHapticFeedbackKey, true)
    val latestOnDismiss by rememberUpdatedState(onDismiss)

    var tempo by remember {
        mutableFloatStateOf(playbackParameters.speed.safeCoerceIn(TempoMin, TempoMax, fallback = 1f))
    }
    var pitch by remember {
        mutableFloatStateOf(playbackParameters.pitch.safeCoerceIn(PitchMin, PitchMax, fallback = 1f))
    }
    var adjusting by remember { mutableStateOf(false) }
    var pitchMode by rememberSaveable {
        mutableStateOf(if (isPitchSemitoneAligned(pitch)) PitchMode.Semitones else PitchMode.Multiplier)
    }
    var tapeMode by rememberSaveable {
        mutableStateOf(abs(tempo - pitch) < MatchTolerance && abs(tempo - 1f) >= MatchTolerance)
    }

    LaunchedEffect(playbackParameters, adjusting) {
        if (adjusting) return@LaunchedEffect
        val current = playerConnection.player.playbackParameters
        tempo = current.speed.safeCoerceIn(TempoMin, TempoMax, fallback = 1f)
        pitch = current.pitch.safeCoerceIn(PitchMin, PitchMax, fallback = 1f)
    }

    val activeStyle = TempoPitchStyle.entries.firstOrNull { it.matches(tempo, pitch) }
    val isOriginal = TempoPitchStyle.Original.matches(tempo, pitch)

    fun feedback(type: HapticFeedbackType) {
        if (enableHapticFeedback) haptic.performHapticFeedback(type)
    }

    fun applyParameters(
        newTempo: Float,
        newPitch: Float,
    ) {
        tempo = newTempo.safeCoerceIn(TempoMin, TempoMax, fallback = 1f)
        pitch = newPitch.safeCoerceIn(PitchMin, PitchMax, fallback = 1f)
        playerConnection.player.playbackParameters = PlaybackParameters(tempo, pitch)
    }

    fun updateTempo(value: Float) {
        val next = value.safeCoerceIn(TempoMin, TempoMax, fallback = 1f)
        applyParameters(next, if (tapeMode) next.coerceIn(PitchMin, PitchMax) else pitch)
    }

    fun updatePitch(value: Float) {
        val next = value.safeCoerceIn(PitchMin, PitchMax, fallback = 1f)
        applyParameters(if (tapeMode) next.coerceIn(TempoMin, TempoMax) else tempo, next)
    }

    fun multiplierTick(
        previous: Float,
        next: Float,
    ) {
        if ((previous * HapticStepsPerUnit).roundToInt() == (next * HapticStepsPerUnit).roundToInt()) return
        feedback(if (abs(next - 1f) < MatchTolerance) HapticFeedbackType.SegmentTick else HapticFeedbackType.SegmentFrequentTick)
    }

    fun hideSheet() {
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            if (!sheetState.isVisible) latestOnDismiss()
        }
    }

    BackAwareModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp)
                    .padding(top = 4.dp, bottom = 24.dp),
        ) {
            TempoPitchHeader(tempo = tempo, modified = !isOriginal)

            Spacer(Modifier.height(20.dp))

            TempoPitchReadout(
                tempo = tempo,
                pitch = pitch,
                pitchMode = pitchMode,
                activeStyle = activeStyle,
                durationSeconds = mediaMetadata?.duration ?: 0,
            )

            Spacer(Modifier.height(24.dp))

            TempoPitchStyleRow(
                tempo = tempo,
                pitch = pitch,
                onSelect = { style ->
                    feedback(HapticFeedbackType.Confirm)
                    if (style != TempoPitchStyle.Original) tapeMode = style.isTape
                    applyParameters(style.tempo, style.pitch)
                },
            )

            Spacer(Modifier.height(24.dp))

            TempoPitchControlCard(
                icon = R.drawable.speed,
                title = stringResource(R.string.tempo),
                active = abs(tempo - 1f) >= MatchTolerance,
            ) {
                MultiplierControl(
                    value = tempo,
                    min = TempoMin,
                    max = TempoMax,
                    label = stringResource(R.string.tempo),
                    decreaseLabel = stringResource(R.string.tempo_pitch_decrease_tempo),
                    increaseLabel = stringResource(R.string.tempo_pitch_increase_tempo),
                    onAdjustingChange = { adjusting = it },
                    onValueChange = { next ->
                        multiplierTick(tempo, next)
                        updateTempo(next)
                    },
                    onStep = { next ->
                        feedback(HapticFeedbackType.SegmentTick)
                        updateTempo(next)
                    },
                )
            }

            Spacer(Modifier.height(12.dp))

            TapeModeRow(
                checked = tapeMode,
                onCheckedChange = { checked ->
                    feedback(if (checked) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                    tapeMode = checked
                    if (checked) applyParameters(tempo, tempo)
                },
            )

            Spacer(Modifier.height(12.dp))

            TempoPitchControlCard(
                icon = R.drawable.discover_tune,
                title = stringResource(R.string.pitch),
                active = abs(pitch - 1f) >= MatchTolerance,
                trailing = {
                    PitchModeToggle(
                        mode = pitchMode,
                        onModeChange = { mode ->
                            feedback(HapticFeedbackType.SegmentTick)
                            pitchMode = mode
                        },
                    )
                },
            ) {
                AnimatedContent(
                    targetState = pitchMode,
                    transitionSpec = {
                        val forward = targetState.ordinal > initialState.ordinal
                        (
                            slideInHorizontally(motion.defaultSpatialSpec()) { width -> if (forward) width / 4 else -width / 4 } +
                                fadeIn(motion.defaultEffectsSpec())
                        ) togetherWith (
                            slideOutHorizontally(motion.fastSpatialSpec()) { width -> if (forward) -width / 4 else width / 4 } +
                                fadeOut(motion.fastEffectsSpec())
                        ) using SizeTransform(clip = false)
                    },
                    label = "tempoPitchModeContent",
                ) { mode ->
                    when (mode) {
                        PitchMode.Semitones -> {
                            SemitoneControl(
                                pitch = pitch,
                                onAdjustingChange = { adjusting = it },
                                onSemitonesChange = { semitones ->
                                    feedback(
                                        if (semitones == 0) HapticFeedbackType.SegmentTick else HapticFeedbackType.SegmentFrequentTick,
                                    )
                                    updatePitch(semitonesToPitch(semitones))
                                },
                                onStep = { semitones ->
                                    feedback(HapticFeedbackType.SegmentTick)
                                    updatePitch(semitonesToPitch(semitones))
                                },
                            )
                        }

                        PitchMode.Multiplier -> {
                            MultiplierControl(
                                value = pitch,
                                min = PitchMin,
                                max = PitchMax,
                                label = stringResource(R.string.pitch),
                                decreaseLabel = stringResource(R.string.tempo_pitch_decrease_pitch),
                                increaseLabel = stringResource(R.string.tempo_pitch_increase_pitch),
                                onAdjustingChange = { adjusting = it },
                                onValueChange = { next ->
                                    multiplierTick(pitch, next)
                                    updatePitch(next)
                                },
                                onStep = { next ->
                                    feedback(HapticFeedbackType.SegmentTick)
                                    updatePitch(next)
                                },
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(28.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Button(
                    onClick = {
                        feedback(HapticFeedbackType.Confirm)
                        tapeMode = false
                        applyParameters(1f, 1f)
                    },
                    enabled = !isOriginal,
                    shapes = ButtonDefaults.shapes(),
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.primary,
                        ),
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.replay),
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize),
                    )
                    Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                    Text(
                        text = stringResource(R.string.reset),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = ::hideSheet,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                ) {
                    Text(
                        text = stringResource(android.R.string.ok),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun TempoPitchHeader(
    tempo: Float,
    modified: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val locale = LocalConfiguration.current.locales[0]
    val animationsDisabled = LocalAnimationsDisabled.current
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val morphProgress by animateFloatAsState(
        targetValue = if (modified) 1f else 0f,
        animationSpec = motion.slowSpatialSpec(),
        label = "tempoPitchBadgeMorph",
    )
    val needleRotation by animateFloatAsState(
        targetValue = if (animationsDisabled) 0f else log2(tempo) * 90f,
        animationSpec = motion.defaultSpatialSpec(),
        label = "tempoPitchBadgeNeedle",
    )
    val badgeColor by animateColorAsState(
        targetValue = if (modified) colors.primaryContainer else colors.surfaceContainerHigh,
        animationSpec = motion.defaultEffectsSpec(),
        label = "tempoPitchBadgeColor",
    )
    val iconTint by animateColorAsState(
        targetValue = if (modified) colors.onPrimaryContainer else colors.primary,
        animationSpec = motion.defaultEffectsSpec(),
        label = "tempoPitchBadgeTint",
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.menu_section_sound).uppercase(locale),
                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.5.sp),
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.tempo_and_pitch),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.width(16.dp))
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier
                    .size(BadgeSize)
                    .graphicsLayer {
                        shape = EditorialMorphShape(morph, morphProgress.coerceIn(0f, 1f))
                        clip = true
                    }.background(badgeColor),
        ) {
            Icon(
                painter = painterResource(R.drawable.speed),
                contentDescription = null,
                tint = iconTint,
                modifier =
                    Modifier
                        .size(26.dp)
                        .graphicsLayer { rotationZ = needleRotation },
            )
        }
    }
}

@Composable
private fun TempoPitchReadout(
    tempo: Float,
    pitch: Float,
    pitchMode: PitchMode,
    activeStyle: TempoPitchStyle?,
    durationSeconds: Int,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val multiplierUnit = stringResource(R.string.pitch_mode_multiplier_short)
    val semitoneUnit = stringResource(R.string.pitch_mode_semitones_short)

    Surface(
        shape = RoundedCornerShape(32.dp),
        color = colors.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                ReadoutValue(
                    label = stringResource(R.string.tempo),
                    value = formatMultiplier(tempo),
                    unit = multiplierUnit,
                    order = tempo,
                    modifier = Modifier.weight(1f),
                )
                VerticalDivider(
                    color = colors.outlineVariant,
                    modifier =
                        Modifier
                            .padding(horizontal = 16.dp)
                            .height(ReadoutDividerHeight),
                )
                ReadoutValue(
                    label = stringResource(R.string.pitch),
                    value =
                        when (pitchMode) {
                            PitchMode.Semitones -> formatSemitones(pitch)
                            PitchMode.Multiplier -> formatMultiplier(pitch)
                        },
                    unit =
                        when (pitchMode) {
                            PitchMode.Semitones -> semitoneUnit
                            PitchMode.Multiplier -> multiplierUnit
                        },
                    order = pitch,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                ActiveStylePill(
                    style = activeStyle,
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .padding(end = 12.dp),
                )
                if (durationSeconds > 0) {
                    val adjustedLength = makeTimeString((durationSeconds * 1000L / tempo).toLong())
                    Text(
                        text = stringResource(R.string.tempo_pitch_plays_in, adjustedLength),
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = TempoPitchMono),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadoutValue(
    label: String,
    value: String,
    unit: String,
    order: Float,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val locale = LocalConfiguration.current.locales[0]
    val description = "$label $value $unit"

    Column(modifier = modifier.clearAndSetSemantics { contentDescription = description }) {
        Text(
            text = label.uppercase(locale),
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.5.sp),
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            RollingText(
                text = value,
                order = order,
                style =
                    MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontFeatureSettings = "tnum",
                    ),
                color = colors.onSurface,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = unit,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = TempoPitchMono),
                color = colors.primary,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
    }
}

@Composable
private fun ActiveStylePill(
    style: TempoPitchStyle?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme

    Surface(
        shape = CircleShape,
        color = colors.secondaryContainer,
        contentColor = colors.onSecondaryContainer,
        modifier = modifier,
    ) {
        AnimatedContent(
            targetState = style,
            transitionSpec = {
                (
                    slideInVertically(motion.defaultSpatialSpec()) { height -> height } +
                        fadeIn(motion.defaultEffectsSpec())
                ) togetherWith (
                    slideOutVertically(motion.fastSpatialSpec()) { height -> -height } +
                        fadeOut(motion.fastEffectsSpec())
                ) using SizeTransform(clip = true)
            },
            contentAlignment = Alignment.CenterStart,
            label = "tempoPitchActiveStyle",
        ) { current ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 12.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            ) {
                Icon(
                    painter = painterResource(current?.icon ?: R.drawable.tune),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(current?.label ?: R.string.custom),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TempoPitchStyleRow(
    tempo: Float,
    pitch: Float,
    onSelect: (TempoPitchStyle) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.tempo_pitch_styles),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier =
                Modifier
                    .padding(start = 4.dp, bottom = 12.dp)
                    .semantics { heading() },
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup(),
        ) {
            TempoPitchStyle.entries.forEach { style ->
                StyleTile(
                    style = style,
                    selected = style.matches(tempo, pitch),
                    onClick = { onSelect(style) },
                )
            }
        }
    }
}

@Composable
private fun StyleTile(
    style: TempoPitchStyle,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val corner by animateDpAsState(
        targetValue = if (selected) 20.dp else 32.dp,
        animationSpec = motion.fastSpatialSpec(),
        label = "tempoPitchStyleCorner",
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) colors.primaryContainer else colors.surfaceContainer,
        animationSpec = motion.defaultEffectsSpec(),
        label = "tempoPitchStyleContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) colors.onPrimaryContainer else colors.onSurface,
        animationSpec = motion.defaultEffectsSpec(),
        label = "tempoPitchStyleContent",
    )
    val glyphColor by animateColorAsState(
        targetValue = if (selected) colors.primary else colors.surfaceContainerHighest,
        animationSpec = motion.defaultEffectsSpec(),
        label = "tempoPitchStyleGlyph",
    )
    val glyphTint by animateColorAsState(
        targetValue = if (selected) colors.onPrimary else colors.primary,
        animationSpec = motion.defaultEffectsSpec(),
        label = "tempoPitchStyleGlyphTint",
    )
    val glyphRotation by animateFloatAsState(
        targetValue = if (selected) 0f else -24f,
        animationSpec = motion.defaultSpatialSpec(),
        label = "tempoPitchStyleGlyphRotation",
    )
    val glyphShape = style.polygon().toShape()
    val summary =
        "${formatMultiplier(style.tempo)}${stringResource(R.string.pitch_mode_multiplier_short)} · " +
            "${formatSemitones(style.pitch)} ${stringResource(R.string.pitch_mode_semitones_short)}"

    Surface(
        selected = selected,
        onClick = onClick,
        shape = RoundedCornerShape(corner),
        color = containerColor,
        contentColor = contentColor,
        modifier =
            modifier
                .width(StyleTileWidth)
                .semantics { role = Role.RadioButton },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(StyleGlyphSize),
            ) {
                Box(
                    modifier =
                        Modifier
                            .matchParentSize()
                            .graphicsLayer { rotationZ = glyphRotation }
                            .background(glyphColor, glyphShape),
                )
                Icon(
                    painter = painterResource(style.icon),
                    contentDescription = null,
                    tint = glyphTint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(style.label),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = TempoPitchMono),
                color = contentColor.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TempoPitchControlCard(
    @DrawableRes icon: Int,
    title: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                MenuRowIcon(
                    icon = icon,
                    tone = if (active) MenuRowTone.Active else MenuRowTone.Neutral,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .weight(1f)
                            .semantics { heading() },
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun MultiplierControl(
    value: Float,
    min: Float,
    max: Float,
    label: String,
    decreaseLabel: String,
    increaseLabel: String,
    onAdjustingChange: (Boolean) -> Unit,
    onValueChange: (Float) -> Unit,
    onStep: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val valueDescription = "${formatMultiplier(value)}${stringResource(R.string.pitch_mode_multiplier_short)}"

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StepButton(
                icon = R.drawable.remove,
                contentDescription = decreaseLabel,
                enabled = value > min + MatchTolerance,
                onClick = { onStep((value - MultiplierStep).coerceIn(min, max).quantize(MultiplierStep)) },
            )
            Slider(
                value = multiplierToSlider(value),
                onValueChange = { slider ->
                    onAdjustingChange(true)
                    val updated = sliderToMultiplier(slider).coerceIn(min, max).quantize(MultiplierStep)
                    if (abs(updated - value) >= MatchTolerance) onValueChange(updated)
                },
                onValueChangeFinished = { onAdjustingChange(false) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                modifier =
                    Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = label
                            stateDescription = valueDescription
                        },
            )
            StepButton(
                icon = R.drawable.add,
                contentDescription = increaseLabel,
                enabled = value < max - MatchTolerance,
                onClick = { onStep((value + MultiplierStep).coerceIn(min, max).quantize(MultiplierStep)) },
            )
        }

        QuickValueRow(
            count = QuickMultipliers.size,
            isChecked = { index -> abs(QuickMultipliers[index] - value) < MatchTolerance },
            text = { index -> formatCompactMultiplier(QuickMultipliers[index]) },
            onSelect = { index -> onStep(QuickMultipliers[index]) },
        )
    }
}

@Composable
private fun SemitoneControl(
    pitch: Float,
    onAdjustingChange: (Boolean) -> Unit,
    onSemitonesChange: (Int) -> Unit,
    onStep: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semitones = pitchToSemitones(pitch)
    val label = stringResource(R.string.pitch)
    val valueDescription = "${formatSemitones(pitch)} ${stringResource(R.string.tempo_pitch_mode_semitones)}"

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            StepButton(
                icon = R.drawable.remove,
                contentDescription = stringResource(R.string.tempo_pitch_decrease_pitch),
                enabled = semitones > -SemitoneLimit,
                onClick = { onStep((semitones - 1).coerceIn(-SemitoneLimit, SemitoneLimit)) },
            )
            Slider(
                value = semitones.toFloat(),
                onValueChange = { slider ->
                    onAdjustingChange(true)
                    val updated = slider.roundToInt().coerceIn(-SemitoneLimit, SemitoneLimit)
                    if (updated != semitones || !isPitchSemitoneAligned(pitch)) onSemitonesChange(updated)
                },
                onValueChangeFinished = { onAdjustingChange(false) },
                valueRange = -SemitoneLimit.toFloat()..SemitoneLimit.toFloat(),
                steps = SemitoneLimit * 2 - 1,
                colors =
                    SliderDefaults.colors(
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ),
                modifier =
                    Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = label
                            stateDescription = valueDescription
                        },
            )
            StepButton(
                icon = R.drawable.add,
                contentDescription = stringResource(R.string.tempo_pitch_increase_pitch),
                enabled = semitones < SemitoneLimit,
                onClick = { onStep((semitones + 1).coerceIn(-SemitoneLimit, SemitoneLimit)) },
            )
        }

        QuickValueRow(
            count = QuickSemitones.size,
            isChecked = { index -> isPitchSemitoneAligned(pitch) && QuickSemitones[index] == semitones },
            text = { index -> formatSignedInt(QuickSemitones[index]) },
            onSelect = { index -> onStep(QuickSemitones[index]) },
        )
    }
}

@Composable
private fun StepButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    FilledTonalIconButton(
        onClick = onClick,
        enabled = enabled,
        shapes = IconButtonDefaults.shapes(),
        colors =
            IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.surfaceContainerHighest,
                contentColor = colors.onSurface,
            ),
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
        )
    }
}

@Composable
private fun QuickValueRow(
    count: Int,
    isChecked: (Int) -> Boolean,
    text: (Int) -> String,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val toggleColors =
        ToggleButtonDefaults.colors(
            containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
            checkedContainerColor = colors.primary,
            checkedContentColor = colors.onPrimary,
        )

    Row(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        modifier =
            modifier
                .fillMaxWidth()
                .selectableGroup(),
    ) {
        repeat(count) { index ->
            ToggleButton(
                checked = isChecked(index),
                onCheckedChange = { onSelect(index) },
                colors = toggleColors,
                shapes =
                    when (index) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        count - 1 -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                contentPadding = PaddingValues(horizontal = 2.dp),
                modifier =
                    Modifier
                        .weight(1f)
                        .semantics { role = Role.RadioButton },
            ) {
                Text(
                    text = text(index),
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = TempoPitchMono),
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

@Composable
private fun PitchModeToggle(
    mode: PitchMode,
    onModeChange: (PitchMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val toggleColors =
        ToggleButtonDefaults.colors(
            containerColor = colors.surfaceContainerHighest,
            contentColor = colors.onSurfaceVariant,
            checkedContainerColor = colors.secondary,
            checkedContentColor = colors.onSecondary,
        )
    val options =
        listOf(
            Triple(PitchMode.Semitones, R.string.pitch_mode_semitones_short, R.string.tempo_pitch_mode_semitones),
            Triple(PitchMode.Multiplier, R.string.pitch_mode_multiplier_short, R.string.tempo_pitch_mode_multiplier),
        )

    Row(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        modifier = modifier.selectableGroup(),
    ) {
        options.forEachIndexed { index, (option, shortLabel, accessibilityLabel) ->
            val description = stringResource(accessibilityLabel)
            ToggleButton(
                checked = mode == option,
                onCheckedChange = { if (mode != option) onModeChange(option) },
                colors = toggleColors,
                shapes =
                    if (index == 0) {
                        ButtonGroupDefaults.connectedLeadingButtonShapes()
                    } else {
                        ButtonGroupDefaults.connectedTrailingButtonShapes()
                    },
                contentPadding = PaddingValues(horizontal = 14.dp),
                modifier =
                    Modifier.semantics {
                        role = Role.RadioButton
                        contentDescription = description
                    },
            ) {
                Text(
                    text = stringResource(shortLabel),
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = TempoPitchMono),
                    maxLines = 1,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
        }
    }
}

@Composable
private fun TapeModeRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val iconTint by animateColorAsState(
        targetValue = if (checked) colors.onPrimaryContainer else colors.onSurfaceVariant,
        animationSpec = motion.defaultEffectsSpec(),
        label = "tempoPitchTapeIconTint",
    )
    val iconContainer by animateColorAsState(
        targetValue = if (checked) colors.primaryContainer else colors.surfaceContainerHighest,
        animationSpec = motion.defaultEffectsSpec(),
        label = "tempoPitchTapeIconContainer",
    )
    val iconRotation by animateFloatAsState(
        targetValue = if (checked) 0f else -45f,
        animationSpec = motion.defaultSpatialSpec(),
        label = "tempoPitchTapeIconRotation",
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier =
                Modifier
                    .toggleable(
                        value = checked,
                        role = Role.Switch,
                        onValueChange = onCheckedChange,
                    ).padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier =
                    Modifier
                        .size(44.dp)
                        .background(iconContainer, CircleShape),
            ) {
                Icon(
                    painter = painterResource(R.drawable.link),
                    contentDescription = null,
                    tint = iconTint,
                    modifier =
                        Modifier
                            .size(22.dp)
                            .graphicsLayer { rotationZ = iconRotation },
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.tempo_pitch_tape_mode),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.tempo_pitch_tape_mode_description),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = checked,
                onCheckedChange = null,
            )
        }
    }
}

private fun Float.safeCoerceIn(
    min: Float,
    max: Float,
    fallback: Float,
): Float {
    val safe = if (this.isFinite() && this > 0f) this else fallback
    return safe.coerceIn(min, max)
}

private fun Float.quantize(step: Float): Float {
    if (step <= 0f) return this
    return (round(this / step) * step).coerceAtLeast(0f)
}

private fun pitchToSemitoneValue(pitch: Float): Float {
    val safePitch = pitch.safeCoerceIn(PitchMin, PitchMax, fallback = 1f)
    return 12f * log2(safePitch)
}

private fun pitchToSemitones(pitch: Float): Int = pitchToSemitoneValue(pitch).roundToInt().coerceIn(-SemitoneLimit, SemitoneLimit)

private fun semitonesToPitch(semitones: Int): Float = 2f.pow(semitones.toFloat() / 12f).coerceIn(PitchMin, PitchMax)

private fun isPitchSemitoneAligned(pitch: Float): Boolean {
    val reconstructed = 2f.pow(pitchToSemitoneValue(pitch).roundToInt().toFloat() / 12f)
    return abs(reconstructed - pitch) < 0.0015f
}

private fun formatSemitones(pitch: Float): String =
    if (isPitchSemitoneAligned(pitch)) {
        formatSignedInt(pitchToSemitones(pitch))
    } else {
        String.format("%+.1f", pitchToSemitoneValue(pitch))
    }

private fun formatSignedInt(value: Int): String = if (value > 0) "+$value" else value.toString()

private fun formatCompactMultiplier(multiplier: Float): String = String.format("%.2f", multiplier).trimEnd('0').trimEnd('.', ',')

internal fun formatMultiplier(multiplier: Float): String = String.format("%.2f", multiplier)

private fun sliderToMultiplier(slider: Float): Float {
    val t = slider.coerceIn(0f, 1f)
    val y = (t - 0.5f) * 2f
    val curve = 2.2f
    val absY = abs(y).pow(curve)
    val shaped =
        when {
            y > 0f -> absY
            y < 0f -> -absY
            else -> 0f
        }
    val exponent = if (y < 0f) 2f * shaped else shaped
    return 2f.pow(exponent).coerceIn(TempoMin, TempoMax)
}

private fun multiplierToSlider(multiplier: Float): Float {
    val m = multiplier.coerceIn(TempoMin, TempoMax)
    val log = log2(m)
    val curve = 2.2f
    val shaped = if (m < 1f) (log / 2f) else log
    val absShaped = abs(shaped).pow(1f / curve)
    val y =
        when {
            shaped > 0f -> absShaped
            shaped < 0f -> -absShaped
            else -> 0f
        }
    return (0.5f + y / 2f).coerceIn(0f, 1f)
}
