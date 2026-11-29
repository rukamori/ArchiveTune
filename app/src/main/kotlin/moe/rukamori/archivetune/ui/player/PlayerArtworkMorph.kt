/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.ui.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import coil3.compose.AsyncImage
import kotlin.math.roundToInt

private const val LYRICS_MORPH_DAMPING_RATIO = 0.86f
private const val LYRICS_MORPH_STIFFNESS = 380f
private val LyricsMorphLargeShadow = 18.dp
private val LyricsMorphSmallShadow = 4.dp
private val SheetMorphLargeShadow = 18.dp
private val FlightPlaceholderColor = Color.Black.copy(alpha = 0.24f)

internal val LocalPlayerArtworkMorph = staticCompositionLocalOf<PlayerArtworkMorphState?> { null }

internal enum class PlayerArtworkMorphRole { Player, LyricsHeader, MiniPlayer }

@Stable
internal class PlayerArtworkMorphState(
    initialLyricsVisible: Boolean,
    private val sheetProgress: () -> Float,
) {
    val lyricsProgress = Animatable(if (initialLyricsVisible) 1f else 0f)

    private var lyricsVisible by mutableStateOf(initialLyricsVisible)
    private var lyricsSettled by mutableStateOf(true)

    private var playerOwner: Any? = null
    internal var playerCoordinates: LayoutCoordinates? = null
        private set
    var playerBounds by mutableStateOf<Rect?>(null)
        private set
    var playerCornerRadius by mutableStateOf(0.dp)
        private set
    var playerImageUrl by mutableStateOf<String?>(null)
        private set

    private var lyricsHeaderOwner: Any? = null
    var lyricsHeaderBounds by mutableStateOf<Rect?>(null)
        private set
    var lyricsHeaderCornerRadius by mutableStateOf(0.dp)
        private set

    private var miniOwner: Any? = null
    internal var miniCoordinates: LayoutCoordinates? = null
        private set
    private var hasMiniArtwork by mutableStateOf(false)
    var miniCornerRadius by mutableStateOf(0.dp)
        private set
    var miniImageUrl by mutableStateOf<String?>(null)
        private set

    val isLyricsEngaged: Boolean by derivedStateOf { lyricsVisible || lyricsProgress.value > 0f }

    val isLyricsFlightActive: Boolean by derivedStateOf {
        isLyricsEngaged && !(lyricsVisible && lyricsSettled) && playerBounds != null && lyricsHeaderBounds != null
    }

    val isSheetFlightActive: Boolean by derivedStateOf {
        val progress = sheetProgress()
        progress > 0f && progress < 1f && !isLyricsEngaged && playerBounds != null && hasMiniArtwork
    }

    val isPlayerArtworkHidden: Boolean by derivedStateOf { isLyricsFlightActive || isSheetFlightActive }

    fun sheetFraction(): Float = sheetProgress().coerceIn(0f, 1f)

    suspend fun animateLyricsVisibility(
        visible: Boolean,
        animationsDisabled: Boolean,
    ) {
        lyricsVisible = visible
        val target = if (visible) 1f else 0f
        if (animationsDisabled) {
            lyricsProgress.snapTo(target)
            lyricsSettled = true
            return
        }
        lyricsSettled = false
        lyricsProgress.animateTo(
            targetValue = target,
            animationSpec =
                spring(
                    dampingRatio = LYRICS_MORPH_DAMPING_RATIO,
                    stiffness = LYRICS_MORPH_STIFFNESS,
                ),
        )
        lyricsSettled = true
    }

    internal fun isHidden(role: PlayerArtworkMorphRole): Boolean =
        when (role) {
            PlayerArtworkMorphRole.Player -> isPlayerArtworkHidden
            PlayerArtworkMorphRole.LyricsHeader -> isLyricsFlightActive
            PlayerArtworkMorphRole.MiniPlayer -> isSheetFlightActive
        }

    internal fun report(
        owner: Any,
        role: PlayerArtworkMorphRole,
        coordinates: LayoutCoordinates,
        bounds: Rect,
        cornerRadius: Dp,
        imageUrl: String?,
    ) {
        when (role) {
            PlayerArtworkMorphRole.Player -> {
                playerOwner = owner
                playerCoordinates = coordinates
                playerBounds = bounds
                playerCornerRadius = cornerRadius
                playerImageUrl = imageUrl
            }

            PlayerArtworkMorphRole.LyricsHeader -> {
                lyricsHeaderOwner = owner
                lyricsHeaderBounds = bounds
                lyricsHeaderCornerRadius = cornerRadius
            }

            PlayerArtworkMorphRole.MiniPlayer -> {
                miniOwner = owner
                miniCoordinates = coordinates
                hasMiniArtwork = true
                miniCornerRadius = cornerRadius
                miniImageUrl = imageUrl
            }
        }
    }

    internal fun release(
        owner: Any,
        role: PlayerArtworkMorphRole,
    ) {
        when (role) {
            PlayerArtworkMorphRole.Player -> {
                if (playerOwner !== owner) return
                playerOwner = null
                playerCoordinates = null
                playerBounds = null
                playerImageUrl = null
            }

            PlayerArtworkMorphRole.LyricsHeader -> {
                if (lyricsHeaderOwner !== owner) return
                lyricsHeaderOwner = null
                lyricsHeaderBounds = null
            }

            PlayerArtworkMorphRole.MiniPlayer -> {
                if (miniOwner !== owner) return
                miniOwner = null
                miniCoordinates = null
                hasMiniArtwork = false
                miniImageUrl = null
            }
        }
    }
}

internal fun lyricsStagedProgress(
    progress: Float,
    start: Float,
    end: Float,
): Float {
    val linear = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    return FastOutSlowInEasing.transform(linear)
}

internal fun Modifier.playerArtworkMorph(
    morph: PlayerArtworkMorphState?,
    cornerRadius: Dp,
    imageUrl: String?,
    enabled: Boolean = true,
): Modifier = artworkMorph(morph, PlayerArtworkMorphRole.Player, cornerRadius, imageUrl, enabled)

internal fun Modifier.lyricsHeaderArtworkMorph(
    morph: PlayerArtworkMorphState?,
    cornerRadius: Dp,
): Modifier = artworkMorph(morph, PlayerArtworkMorphRole.LyricsHeader, cornerRadius, null, true)

internal fun Modifier.miniPlayerArtworkMorph(
    morph: PlayerArtworkMorphState?,
    cornerRadius: Dp,
    imageUrl: String?,
    enabled: Boolean = true,
): Modifier = artworkMorph(morph, PlayerArtworkMorphRole.MiniPlayer, cornerRadius, imageUrl, enabled)

private fun Modifier.artworkMorph(
    morph: PlayerArtworkMorphState?,
    role: PlayerArtworkMorphRole,
    cornerRadius: Dp,
    imageUrl: String?,
    enabled: Boolean,
): Modifier =
    if (morph == null || !enabled) {
        this
    } else {
        this then PlayerArtworkMorphElement(morph, role, cornerRadius, imageUrl)
    }

private data class PlayerArtworkMorphElement(
    val morph: PlayerArtworkMorphState,
    val role: PlayerArtworkMorphRole,
    val cornerRadius: Dp,
    val imageUrl: String?,
) : ModifierNodeElement<PlayerArtworkMorphNode>() {
    override fun create(): PlayerArtworkMorphNode = PlayerArtworkMorphNode(morph, role, cornerRadius, imageUrl)

    override fun update(node: PlayerArtworkMorphNode) {
        node.update(morph, role, cornerRadius, imageUrl)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "playerArtworkMorph"
        properties["role"] = role
        properties["cornerRadius"] = cornerRadius
    }
}

private class PlayerArtworkMorphNode(
    private var morph: PlayerArtworkMorphState,
    private var role: PlayerArtworkMorphRole,
    private var cornerRadius: Dp,
    private var imageUrl: String?,
) : Modifier.Node(),
    GlobalPositionAwareModifierNode,
    DrawModifierNode {
    private var lastCoordinates: LayoutCoordinates? = null
    private var lastBounds: Rect? = null

    fun update(
        morph: PlayerArtworkMorphState,
        role: PlayerArtworkMorphRole,
        cornerRadius: Dp,
        imageUrl: String?,
    ) {
        if (morph !== this.morph || role != this.role) {
            this.morph.release(this, this.role)
        }
        this.morph = morph
        this.role = role
        this.cornerRadius = cornerRadius
        this.imageUrl = imageUrl
        val coordinates = lastCoordinates ?: return
        val bounds = lastBounds ?: return
        if (coordinates.isAttached) morph.report(this, role, coordinates, bounds, cornerRadius, imageUrl)
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        if (!coordinates.isAttached) return
        val bounds = coordinates.findRootCoordinates().localBoundingBoxOf(coordinates, clipBounds = false)
        lastCoordinates = coordinates
        lastBounds = bounds
        morph.report(this, role, coordinates, bounds, cornerRadius, imageUrl)
    }

    override fun ContentDrawScope.draw() {
        if (!morph.isHidden(role)) drawContent()
    }

    override fun onDetach() {
        lastCoordinates = null
        lastBounds = null
        morph.release(this, role)
    }
}

@Composable
internal fun LyricsArtworkFlight(
    morph: PlayerArtworkMorphState,
    fallbackImageUrl: String?,
    originProvider: () -> Offset,
    modifier: Modifier = Modifier,
) {
    if (!morph.isLyricsFlightActive) return
    val source = morph.playerBounds ?: return
    val target = morph.lyricsHeaderBounds ?: return
    val fraction = morph.lyricsProgress.value.coerceIn(0f, 1f)
    val bounds = lerp(source, target, fraction).translate(-originProvider())

    ArtworkFlightCover(
        bounds = bounds,
        cornerRadius = lerp(morph.playerCornerRadius, morph.lyricsHeaderCornerRadius, fraction),
        shadowElevation = lerp(LyricsMorphLargeShadow, LyricsMorphSmallShadow, fraction),
        baseImageUrl = null,
        imageUrl = morph.playerImageUrl ?: fallbackImageUrl,
        modifier = modifier,
    )
}

private class SheetFlightAnchor {
    var coordinates: LayoutCoordinates? = null
}

@Composable
internal fun PlayerSheetArtworkFlight(
    morph: PlayerArtworkMorphState,
    modifier: Modifier = Modifier,
) {
    val anchor = remember { SheetFlightAnchor() }
    Box(
        modifier =
            modifier
                .fillMaxSize()
                .onGloballyPositioned { anchor.coordinates = it },
    ) {
        if (morph.isSheetFlightActive) {
            PlayerSheetArtworkFlightCover(morph = morph, anchor = anchor)
        }
    }
}

@Composable
private fun PlayerSheetArtworkFlightCover(
    morph: PlayerArtworkMorphState,
    anchor: SheetFlightAnchor,
) {
    val fraction = morph.sheetFraction()
    val overlay = anchor.coordinates?.takeIf { it.isAttached } ?: return
    val mini = morph.miniCoordinates?.takeIf { it.isAttached } ?: return
    val player = morph.playerCoordinates?.takeIf { it.isAttached } ?: return
    val start = overlay.localBoundingBoxOf(mini, clipBounds = false)
    val end = overlay.localBoundingBoxOf(player, clipBounds = false)

    ArtworkFlightCover(
        bounds = lerp(start, end, fraction),
        cornerRadius = lerp(morph.miniCornerRadius, morph.playerCornerRadius, fraction),
        shadowElevation = lerp(0.dp, SheetMorphLargeShadow, fraction),
        baseImageUrl = morph.miniImageUrl,
        imageUrl = morph.playerImageUrl,
    )
}

@Composable
private fun ArtworkFlightCover(
    bounds: Rect,
    cornerRadius: Dp,
    shadowElevation: Dp,
    baseImageUrl: String?,
    imageUrl: String?,
    modifier: Modifier = Modifier,
) {
    if (bounds.width <= 0f || bounds.height <= 0f) return
    val density = LocalDensity.current
    val baseImageRequest = rememberOfflineArtworkImageRequest(baseImageUrl)
    val imageRequest = rememberOfflineArtworkImageRequest(imageUrl)
    val shape = RoundedCornerShape(cornerRadius)
    val width = with(density) { bounds.width.toDp() }
    val height = with(density) { bounds.height.toDp() }

    Box(
        modifier =
            modifier
                .offset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
                .size(width = width, height = height)
                .shadow(elevation = shadowElevation, shape = shape, clip = false)
                .clip(shape)
                .background(FlightPlaceholderColor),
    ) {
        if (baseImageRequest != null && baseImageUrl != imageUrl) {
            AsyncImage(
                model = baseImageRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AsyncImage(
            model = imageRequest,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
