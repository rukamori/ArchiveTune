/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * Two-layer theme architecture:
 * - [StableVisuals] reproduces the original Rukamori look.
 * - [FlamingoVisuals] contains the adapted Flamingo surface language.
 *
 * Screens consume [LocalAppVisuals] instead of calling Flamingo helpers directly. This keeps all
 * Flamingo-only edits behind one boundary so upstream Rukamori merges do not conflict with them.
 */

package moe.rukamori.archivetune.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import moe.rukamori.archivetune.constants.AppThemeMode

interface AppVisuals {
    val mode: AppThemeMode

    @Composable
    fun isFlamingo(): Boolean

    /** Whether the optional translucent-glass sub-toggle is enabled inside Flamingo mode. */
    @Composable
    fun glassPreferenceEnabled(): Boolean

    /** Surface color for full-screen containers; [stable] is the original Rukamori color. */
    @Composable
    fun surface(stable: Color): Color

    /** Card/chip color; [stable] is the original Rukamori color at that call site. */
    @Composable
    fun card(stable: Color): Color

    /** Adds the Flamingo glass border, or returns [modifier] unchanged in STABLE mode. */
    @Composable
    fun border(
        modifier: Modifier,
        shape: Shape,
    ): Modifier

    @Composable
    fun homePrimaryGlow(): Color

    @Composable
    fun homeTertiaryGlow(): Color

    @Composable
    fun homePrimaryGlowAlpha(): Float

    @Composable
    fun homeTertiaryGlowAlpha(): Float

    @Composable
    fun washStart(): Color

    @Composable
    fun washMiddle(): Color

    @Composable
    fun washStartAlpha(): Float

    @Composable
    fun washMiddleAlpha(): Float

    @Composable
    fun frostedHeadersEnabled(): Boolean

    @Composable
    fun navigationIndicatorColor(): Color
}

/** Defaults to STABLE so any composable read outside the provider stays on the original look. */
val LocalAppVisuals = staticCompositionLocalOf<AppVisuals> { StableVisuals }

@Composable
fun AppThemeModeProvider(content: @Composable () -> Unit) {
    val mode = rememberAppThemeMode()
    val visuals =
        when (mode) {
            AppThemeMode.STABLE -> StableVisuals
            AppThemeMode.FLAMINGO -> FlamingoVisuals
        }
    CompositionLocalProvider(LocalAppVisuals provides visuals, content = content)
}
