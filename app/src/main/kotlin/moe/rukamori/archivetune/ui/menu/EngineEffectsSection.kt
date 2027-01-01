/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.menu

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.equalizer.EngineEffect
import moe.rukamori.archivetune.equalizer.ReverbRoom
import moe.rukamori.archivetune.viewmodels.EngineEffectsUiState

@Composable
internal fun EngineEffectsSection(
    state: EngineEffectsUiState,
    onEnabledChange: (EngineEffect, Boolean) -> Unit,
    onValueChange: (EngineEffect, Int) -> Unit,
    onValueChangeFinished: (EngineEffect) -> Unit,
    onReverbRoomChange: (ReverbRoom) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!state.enhancedEngine) {
            SectionHeading(
                title = stringResource(R.string.eq_engine_title),
                supporting = stringResource(R.string.eq_engine_requires_enhanced),
            )
            return@Column
        }
        EngineEffectGroup.entries.forEach { group ->
            SectionHeading(title = stringResource(group.titleRes), supporting = stringResource(group.descriptionRes))
            group.effects.forEach { effect ->
                val model = state.effects[effect] ?: return@forEach
                EffectTile(
                    iconRes = effect.iconRes,
                    title = stringResource(effect.titleRes),
                    description = stringResource(effect.descriptionRes),
                    note = null,
                    checked = model.enabled,
                    controlsEnabled = state.controlsEnabled,
                    value = model.value,
                    valueRange = effect.range,
                    valueText = effectValueText(effect, model.value),
                    bipolar = effect == EngineEffect.BALANCE,
                    onCheckedChange = { onEnabledChange(effect, it) },
                    onValueChange = { onValueChange(effect, it) },
                    onValueChangeFinished = { onValueChangeFinished(effect) },
                    modifier = Modifier.fillMaxWidth(),
                    dragStep = if (effect == EngineEffect.RUMBLE_FILTER) 5 else 1,
                    keyStep = 5,
                    resetLabelRes = R.string.eq_engine_balance_reset,
                )
                if (effect == EngineEffect.REVERB) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ReverbRoom.entries.forEach { room ->
                            EqPillChip(
                                label = stringResource(room.labelRes),
                                selected = room == state.reverbRoom,
                                onClick = { onReverbRoomChange(room) },
                                enabled = state.controlsEnabled && model.enabled,
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class EngineEffectGroup(
    val titleRes: Int,
    val descriptionRes: Int,
    val effects: List<EngineEffect>,
) {
    CLEANUP(
        R.string.eq_engine_cleanup,
        R.string.eq_engine_cleanup_description,
        listOf(EngineEffect.NOISE_REDUCTION, EngineEffect.RUMBLE_FILTER),
    ),
    DYNAMICS(
        R.string.eq_engine_dynamics,
        R.string.eq_engine_dynamics_description,
        listOf(EngineEffect.COMPRESSOR, EngineEffect.WARMTH),
    ),
    STEREO(
        R.string.eq_engine_stereo,
        R.string.eq_engine_stereo_description,
        listOf(EngineEffect.STEREO_WIDTH, EngineEffect.BALANCE, EngineEffect.CROSSFEED),
    ),
    SPACE(
        R.string.eq_engine_space,
        R.string.eq_engine_space_description,
        listOf(EngineEffect.ECHO, EngineEffect.REVERB),
    ),
}

private val EngineEffect.titleRes: Int
    get() =
        when (this) {
            EngineEffect.NOISE_REDUCTION -> R.string.eq_engine_noise_reduction
            EngineEffect.RUMBLE_FILTER -> R.string.eq_engine_rumble_filter
            EngineEffect.COMPRESSOR -> R.string.eq_engine_compressor
            EngineEffect.WARMTH -> R.string.eq_engine_warmth
            EngineEffect.STEREO_WIDTH -> R.string.eq_engine_stereo_width
            EngineEffect.BALANCE -> R.string.eq_engine_balance
            EngineEffect.CROSSFEED -> R.string.eq_engine_crossfeed
            EngineEffect.ECHO -> R.string.eq_engine_echo
            EngineEffect.REVERB -> R.string.eq_engine_reverb
        }

private val EngineEffect.descriptionRes: Int
    get() =
        when (this) {
            EngineEffect.NOISE_REDUCTION -> R.string.eq_engine_noise_reduction_description
            EngineEffect.RUMBLE_FILTER -> R.string.eq_engine_rumble_filter_description
            EngineEffect.COMPRESSOR -> R.string.eq_engine_compressor_description
            EngineEffect.WARMTH -> R.string.eq_engine_warmth_description
            EngineEffect.STEREO_WIDTH -> R.string.eq_engine_stereo_width_description
            EngineEffect.BALANCE -> R.string.eq_engine_balance_description
            EngineEffect.CROSSFEED -> R.string.eq_engine_crossfeed_description
            EngineEffect.ECHO -> R.string.eq_engine_echo_description
            EngineEffect.REVERB -> R.string.eq_engine_reverb_description
        }

private val EngineEffect.iconRes: Int
    get() =
        when (this) {
            EngineEffect.NOISE_REDUCTION -> R.drawable.volume_off
            EngineEffect.RUMBLE_FILTER -> R.drawable.graphic_eq
            EngineEffect.COMPRESSOR -> R.drawable.speed
            EngineEffect.WARMTH -> R.drawable.fire
            EngineEffect.STEREO_WIDTH -> R.drawable.blur_on
            EngineEffect.BALANCE -> R.drawable.tune
            EngineEffect.CROSSFEED -> R.drawable.ear
            EngineEffect.ECHO -> R.drawable.repeat
            EngineEffect.REVERB -> R.drawable.waves
        }

private val ReverbRoom.labelRes: Int
    get() =
        when (this) {
            ReverbRoom.ROOM -> R.string.eq_engine_reverb_room
            ReverbRoom.HALL -> R.string.eq_engine_reverb_hall
            ReverbRoom.PLATE -> R.string.eq_engine_reverb_plate
            ReverbRoom.CATHEDRAL -> R.string.eq_engine_reverb_cathedral
        }

@Composable
private fun effectValueText(
    effect: EngineEffect,
    value: Int,
): String =
    when {
        effect == EngineEffect.RUMBLE_FILTER -> stringResource(R.string.eq_frequency_hertz, value)
        effect != EngineEffect.BALANCE -> stringResource(R.string.eq_percent, value)
        value < 0 -> stringResource(R.string.eq_engine_balance_left, -value)
        value > 0 -> stringResource(R.string.eq_engine_balance_right, value)
        else -> stringResource(R.string.eq_engine_balance_center)
    }
