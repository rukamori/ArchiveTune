/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * Compatibility helpers for call sites that were converted during the Flamingo port. They now
 * delegate to the theme layer, so STABLE mode receives the exact original color and no border.
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import moe.rukamori.archivetune.ui.theme.LocalAppVisuals

@Composable
fun rememberLiquidGlassEnabled(): Boolean {
    val visuals = LocalAppVisuals.current
    return visuals.isFlamingo() && rememberLiquidGlassPreference()
}

@Composable
private fun rememberLiquidGlassPreference(): Boolean {
    val visuals = LocalAppVisuals.current
    // FlamingoVisuals owns the preference read; asking it for a themed surface and comparing it
    // with the original surface is unnecessary, so read the preference through the visuals API.
    return visuals.glassPreferenceEnabled()
}

/** Surface color; pass the original Rukamori color so STABLE mode is unchanged. */
@Composable
fun glassAwareSurface(stable: Color = MaterialTheme.colorScheme.surface): Color =
    LocalAppVisuals.current.surface(stable)

/** Card color; pass the original Rukamori color so STABLE mode is unchanged. */
@Composable
fun glassAwareCardColor(stable: Color = MaterialTheme.colorScheme.surfaceContainerHigh): Color =
    LocalAppVisuals.current.card(stable)

/** Adds the Flamingo glass border only when the Flamingo visual layer is active. */
@Composable
fun Modifier.glassAwareCardBorder(shape: Shape): Modifier {
    val visuals = LocalAppVisuals.current
    return visuals.border(this, shape)
}
