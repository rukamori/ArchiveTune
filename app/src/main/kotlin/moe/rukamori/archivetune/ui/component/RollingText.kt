/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package moe.rukamori.archivetune.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle

@Immutable
private data class RollingGlyph(
    val char: Char,
    val order: Float,
)

@Composable
fun RollingText(
    text: String,
    order: Float,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val motion = MaterialTheme.motionScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            modifier
                .animateContentSize(motion.fastSpatialSpec())
                .clipToBounds(),
    ) {
        val length = text.length
        text.forEachIndexed { index, char ->
            key(length - index) {
                AnimatedContent(
                    targetState = RollingGlyph(char, order),
                    contentKey = { it.char },
                    transitionSpec = {
                        val rising = targetState.order >= initialState.order
                        (
                            slideInVertically(motion.defaultSpatialSpec()) { height -> if (rising) height else -height } +
                                fadeIn(motion.defaultEffectsSpec())
                        ) togetherWith (
                            slideOutVertically(motion.fastSpatialSpec()) { height -> if (rising) -height else height } +
                                fadeOut(motion.fastEffectsSpec())
                        ) using SizeTransform(clip = true)
                    },
                    contentAlignment = Alignment.Center,
                    label = "rollingGlyph",
                ) { glyph ->
                    Text(
                        text = glyph.char.toString(),
                        style = style,
                        color = color,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
