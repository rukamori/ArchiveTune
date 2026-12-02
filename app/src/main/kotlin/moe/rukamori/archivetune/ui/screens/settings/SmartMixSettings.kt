/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import moe.rukamori.archivetune.LocalPlayerAwareWindowInsets
import moe.rukamori.archivetune.LocalPlayerConnection
import moe.rukamori.archivetune.R
import moe.rukamori.archivetune.constants.AudioOffload
import moe.rukamori.archivetune.constants.CrossfadeDurationKey
import moe.rukamori.archivetune.constants.CrossfadeEnabledKey
import moe.rukamori.archivetune.constants.CrossfadeGaplessKey
import moe.rukamori.archivetune.constants.SmartMixSmartTimingKey
import moe.rukamori.archivetune.constants.SmartMixStyleKey
import moe.rukamori.archivetune.playback.SmartMixStatus
import moe.rukamori.archivetune.playback.SmartMixStyle
import moe.rukamori.archivetune.ui.component.CrossfadeSliderPreference
import moe.rukamori.archivetune.ui.component.IconButton
import moe.rukamori.archivetune.ui.component.PreferenceGroup
import moe.rukamori.archivetune.ui.component.PreferenceGroupHorizontalPadding
import moe.rukamori.archivetune.ui.component.PreferenceGroupTitle
import moe.rukamori.archivetune.ui.component.SmartMixHero
import moe.rukamori.archivetune.ui.component.SmartMixStylePicker
import moe.rukamori.archivetune.ui.component.SwitchPreference
import moe.rukamori.archivetune.ui.utils.backToMain
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference

const val SMART_MIX_SETTINGS_ROUTE = "settings/player/smart_mix"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartMixSettings(navController: NavController) {
    val (enabled, onEnabledChange) = rememberPreference(CrossfadeEnabledKey, defaultValue = false)
    val (durationSeconds, onDurationSecondsChange) = rememberPreference(CrossfadeDurationKey, defaultValue = 5f)
    val (gapless, onGaplessChange) = rememberPreference(CrossfadeGaplessKey, defaultValue = true)
    val (smartTiming, onSmartTimingChange) = rememberPreference(SmartMixSmartTimingKey, defaultValue = true)
    var style by rememberEnumPreference(SmartMixStyleKey, defaultValue = SmartMixStyle.SMOOTH)
    val (_, onAudioOffloadChange) = rememberPreference(AudioOffload, defaultValue = false)

    val serviceStatus =
        LocalPlayerConnection.current
            ?.service
            ?.smartMixStatus
            ?.collectAsStateWithLifecycle()
            ?.value
    val status =
        when {
            !enabled -> SmartMixStatus.Off
            serviceStatus == null || serviceStatus == SmartMixStatus.Off -> SmartMixStatus.Waiting
            else -> serviceStatus
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = stringResource(R.string.smart_mix_title)) },
                navigationIcon = {
                    IconButton(
                        onClick = navController::navigateUp,
                        onLongClick = navController::backToMain,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.arrow_back),
                            contentDescription = null,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier =
                Modifier
                    .padding(top = innerPadding.calculateTopPadding())
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(
                        LocalPlayerAwareWindowInsets.current.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom,
                        ),
                    ).padding(bottom = SettingsDimensions.ScreenBottomPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .widthIn(max = SettingsDimensions.HubContentMaxWidth),
                verticalArrangement = Arrangement.spacedBy(SettingsDimensions.SectionSpacing),
            ) {
                SmartMixHero(
                    status = status,
                    style = style,
                    durationSeconds = durationSeconds,
                    modifier =
                        Modifier
                            .padding(horizontal = PreferenceGroupHorizontalPadding)
                            .padding(top = 8.dp),
                )

                PreferenceGroup {
                    item {
                        SwitchPreference(
                            title = { Text(stringResource(R.string.smart_mix_enable_title)) },
                            description = stringResource(R.string.audio_crossfade_description),
                            icon = { Icon(painterResource(R.drawable.auto_awesome), null) },
                            checked = enabled,
                            onCheckedChange = { checked ->
                                if (checked) onAudioOffloadChange(false)
                                onEnabledChange(checked)
                            },
                        )
                    }
                }

                Column {
                    PreferenceGroupTitle(
                        title = stringResource(R.string.smart_mix_style_section),
                        modifier = Modifier.padding(horizontal = PreferenceGroupHorizontalPadding),
                    )
                    SmartMixStylePicker(
                        selected = style,
                        onSelect = { style = it },
                        enabled = enabled,
                        modifier = Modifier.padding(horizontal = PreferenceGroupHorizontalPadding),
                    )
                }

                PreferenceGroup(title = stringResource(R.string.smart_mix_settings_section)) {
                    item {
                        CrossfadeSliderPreference(
                            valueSeconds = durationSeconds,
                            onValueChange = onDurationSecondsChange,
                            isEnabled = enabled,
                        )
                    }
                    item {
                        SwitchPreference(
                            title = { Text(stringResource(R.string.smart_mix_smart_timing_title)) },
                            description = stringResource(R.string.smart_mix_smart_timing_description),
                            icon = { Icon(painterResource(R.drawable.auto_awesome), null) },
                            checked = smartTiming,
                            onCheckedChange = onSmartTimingChange,
                            isEnabled = enabled,
                        )
                    }
                    item {
                        SwitchPreference(
                            title = { Text(stringResource(R.string.crossfade_gapless_title)) },
                            description = stringResource(R.string.crossfade_gapless_description),
                            icon = { Icon(painterResource(R.drawable.album), null) },
                            checked = gapless,
                            onCheckedChange = onGaplessChange,
                            isEnabled = enabled,
                        )
                    }
                }

                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = PreferenceGroupHorizontalPadding + SmartMixFootnoteInset),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.info),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.smart_mix_footnote),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private val SmartMixFootnoteInset = 8.dp
