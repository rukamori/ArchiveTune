/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * Runtime app theme helpers. AppThemeMode controls app-wide surfaces; PlayerDesignStyle controls
 * only the player layout. The effective player style is resolved here so every player host agrees.
 */

package moe.rukamori.archivetune.ui.theme

import androidx.compose.runtime.Composable
import moe.rukamori.archivetune.constants.AppThemeMode
import moe.rukamori.archivetune.constants.AppThemeModeKey
import moe.rukamori.archivetune.constants.FlamingoPlayerOverrideKey
import moe.rukamori.archivetune.constants.PlayerDesignStyle
import moe.rukamori.archivetune.constants.PlayerDesignStyleKey
import moe.rukamori.archivetune.utils.rememberEnumPreference
import moe.rukamori.archivetune.utils.rememberPreference

@Composable
fun rememberAppThemeMode(): AppThemeMode {
    val (mode) = rememberEnumPreference(AppThemeModeKey, AppThemeMode.STABLE)
    return mode
}

/**
 * True means the user opted out of the automatic Flamingo player style. The preference name is
 * intentionally about the override, not about forcing: FLAMINGO mode forces the Flamingo player
 * while this is false, and the normal user selection is restored when it is true.
 */
@Composable
fun rememberFlamingoPlayerOverride(): Boolean {
    val (override) = rememberPreference(FlamingoPlayerOverrideKey, false)
    return override
}

@Composable
fun rememberUserPlayerDesignStyle(): PlayerDesignStyle {
    val (style) = rememberEnumPreference(PlayerDesignStyleKey, PlayerDesignStyle.V4)
    return style
}

/**
 * Single source of truth for the player layout:
 *
 * - STABLE mode always uses the user's normal PlayerDesignStyle selection.
 * - FLAMINGO mode forces PlayerDesignStyle.FLAMINGO unless the user explicitly enabled the
 *   Flamingo-player override toggle.
 */
@Composable
fun rememberEffectivePlayerDesignStyle(): PlayerDesignStyle {
    val mode = rememberAppThemeMode()
    val override = rememberFlamingoPlayerOverride()
    val userStyle = rememberUserPlayerDesignStyle()
    return if (mode == AppThemeMode.FLAMINGO && !override) {
        PlayerDesignStyle.FLAMINGO
    } else {
        userStyle
    }
}
