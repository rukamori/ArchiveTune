/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * Adapted Flamingo surface language. This object is the only place that owns the adapted glass
 * colors; it deliberately does not depend on ui.component.GlassSurface to avoid a cycle between
 * the theme layer and UI helpers.
 */

package moe.rukamori.archivetune.ui.theme

import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.constants.AppThemeMode
import moe.rukamori.archivetune.constants.LiquidGlassEnabledKey
import moe.rukamori.archivetune.utils.rememberPreference

object FlamingoVisuals : AppVisuals {
    override val mode: AppThemeMode = AppThemeMode.FLAMINGO

    @Composable
    override fun isFlamingo(): Boolean = true

    @Composable
    override fun glassPreferenceEnabled(): Boolean = glassEnabled()

    @Composable
    private fun glassEnabled(): Boolean {
        val (enabled) = rememberPreference(LiquidGlassEnabledKey, true)
        return enabled
    }

    @Composable
    override fun surface(stable: Color): Color {
        if (!glassEnabled()) return stable
        val surface = MaterialTheme.colorScheme.surfaceContainerLowest
        return if (surface.luminance() < 0.5f) {
            surface.copy(alpha = 0.92f)
        } else {
            surface.copy(alpha = 0.88f)
        }
    }

    @Composable
    override fun card(stable: Color): Color {
        if (!glassEnabled()) return stable
        return if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
        } else {
            Color.White.copy(alpha = 0.65f)
        }
    }

    @Composable
    override fun border(
        modifier: Modifier,
        shape: Shape,
    ): Modifier {
        if (!glassEnabled()) return modifier
        val base = MaterialTheme.colorScheme.primary
        return modifier.border(
            width = 1.dp,
            brush =
                Brush.verticalGradient(
                    0f to base.copy(alpha = 0.24f),
                    1f to base.copy(alpha = 0.05f),
                ),
            shape = shape,
        )
    }

    @Composable
    override fun homePrimaryGlow(): Color = MaterialTheme.colorScheme.primary

    @Composable
    override fun homeTertiaryGlow(): Color = MaterialTheme.colorScheme.tertiary

    @Composable
    override fun homePrimaryGlowAlpha(): Float = 0.32f

    @Composable
    override fun homeTertiaryGlowAlpha(): Float = 0.24f

    @Composable
    override fun washStart(): Color = MaterialTheme.colorScheme.primary

    @Composable
    override fun washMiddle(): Color = MaterialTheme.colorScheme.tertiary

    @Composable
    override fun washStartAlpha(): Float = 0.22f

    @Composable
    override fun washMiddleAlpha(): Float = 0.12f

    @Composable
    override fun frostedHeadersEnabled(): Boolean = true

    @Composable
    override fun navigationIndicatorColor(): Color =
        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
}
