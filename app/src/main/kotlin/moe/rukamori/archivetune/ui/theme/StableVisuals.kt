/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import moe.rukamori.archivetune.constants.AppThemeMode

/** Original Rukamori visuals. Every value here is the pre-Flamingo value at its call site. */
object StableVisuals : AppVisuals {
    override val mode: AppThemeMode = AppThemeMode.STABLE

    @Composable
    override fun isFlamingo(): Boolean = false

    @Composable
    override fun glassPreferenceEnabled(): Boolean = false

    @Composable
    override fun surface(stable: Color): Color = stable

    @Composable
    override fun card(stable: Color): Color = stable

    @Composable
    override fun border(
        modifier: Modifier,
        shape: Shape,
    ): Modifier = modifier

    @Composable
    override fun homePrimaryGlow(): Color = MaterialTheme.colorScheme.primaryContainer

    @Composable
    override fun homeTertiaryGlow(): Color = MaterialTheme.colorScheme.tertiaryContainer

    @Composable
    override fun homePrimaryGlowAlpha(): Float = 0.55f

    @Composable
    override fun homeTertiaryGlowAlpha(): Float = 0.42f

    @Composable
    override fun washStart(): Color = MaterialTheme.colorScheme.primaryContainer

    @Composable
    override fun washMiddle(): Color = MaterialTheme.colorScheme.secondaryContainer

    @Composable
    override fun washStartAlpha(): Float = 0.30f

    @Composable
    override fun washMiddleAlpha(): Float = 0.14f

    @Composable
    override fun frostedHeadersEnabled(): Boolean = false

    @Composable
    override fun navigationIndicatorColor(): Color =
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
}
