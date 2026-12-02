/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 *
 * Adapted from the 4nx3b fork. The upstream signature accepts com.kyant.backdrop.Backdrop;
 * this checkout has no backdrop dependency, so the parameter is intentionally accepted as Any?
 * and ignored. The visual result is the same frosted pill when no real backdrop is available.
 */

package moe.rukamori.archivetune.ui.component

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import moe.rukamori.archivetune.ui.theme.LocalAppVisuals

val LocalPlainHeaderPill = compositionLocalOf { false }

@Composable
fun FrostedHeaderPill(
    modifier: Modifier = Modifier,
    backdrop: Any? = null,
    plain: Boolean = false,
    content: @Composable () -> Unit,
) {
    val pillShape = RoundedCornerShape(percent = 50)
    val visuals = LocalAppVisuals.current
    val usePlain = plain || !visuals.frostedHeadersEnabled()
    if (usePlain) {
        // Emit the original title directly: no pill, padding, or text wrapper in STABLE mode.
        CompositionLocalProvider(LocalPlainHeaderPill provides true) {
            content()
        }
    } else {
        Surface(
            modifier =
                modifier
                    .clip(pillShape)
                    .glassAwareCardBorder(pillShape),
            shape = pillShape,
            color = glassAwareCardColor(),
        ) {
            ProvideTextStyle(MaterialTheme.typography.titleLarge) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    content()
                }
            }
        }
    }
}
