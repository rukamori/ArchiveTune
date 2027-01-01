/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.ExoTrackSelection

@OptIn(UnstableApi::class)
internal class ReselectableTrackSelector(
    context: Context,
    factory: ExoTrackSelection.Factory,
) : DefaultTrackSelector(context, factory) {
    fun reselect() = invalidate(null)
}

@OptIn(UnstableApi::class)
internal class GatedRenderer(
    private val delegate: Renderer,
    private val isActive: () -> Boolean,
) : ForwardingRenderer(delegate) {
    private val gatedCapabilities =
        object : RendererCapabilities {
            private val source = delegate.capabilities

            override fun getName(): String = source.name

            override fun getTrackType(): Int = source.trackType

            override fun supportsFormat(format: Format): Int =
                if (isActive()) source.supportsFormat(format) else RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE)

            override fun supportsMixedMimeTypeAdaptation(): Int = source.supportsMixedMimeTypeAdaptation()

            override fun setListener(listener: RendererCapabilities.Listener) = source.setListener(listener)

            override fun clearListener() = source.clearListener()
        }

    override fun getCapabilities(): RendererCapabilities = gatedCapabilities
}
