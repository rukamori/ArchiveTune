/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.math.abs

internal data class CrossfadePlan(
    val outgoingMediaId: String,
    val outgoingIndex: Int,
    val incomingMediaId: String,
    val incomingIndex: Int,
    val triggerPositionMs: Long,
    val fadeDurationMs: Long,
    val style: SmartMixStyle,
    val smartTiming: Boolean,
    val outgoingTrack: SmartMixTrack,
    val incomingTrack: SmartMixTrack,
) {
    val prepareAtPositionMs: Long
        get() = (watchFromPositionMs ?: triggerPositionMs).minus(CrossfadeHandler.PREPARE_LEAD_MS).coerceAtLeast(0L)

    val watchFromPositionMs: Long?
        get() =
            if (smartTiming) {
                (triggerPositionMs - CrossfadeHandler.SMART_WATCH_WINDOW_MS).coerceAtLeast(0L).takeIf { it < triggerPositionMs }
            } else {
                null
            }

    fun isSameSchedule(other: CrossfadePlan?): Boolean =
        other != null &&
            isSameTransition(other) &&
            other.triggerPositionMs == triggerPositionMs &&
            other.fadeDurationMs == fadeDurationMs &&
            other.style == style &&
            other.smartTiming == smartTiming

    fun isSameTransition(other: CrossfadePlan?): Boolean =
        other != null &&
            other.outgoingMediaId == outgoingMediaId &&
            other.outgoingIndex == outgoingIndex &&
            other.incomingMediaId == incomingMediaId &&
            other.incomingIndex == incomingIndex

    companion object {
        fun triggerPositionMs(
            durationMs: Long,
            fadeDurationMs: Long,
        ): Long? {
            if (durationMs == C.TIME_UNSET || fadeDurationMs <= 0L || durationMs <= fadeDurationMs) return null
            return durationMs - fadeDurationMs
        }

        fun adaptiveFadeDurationMs(
            durationMs: Long,
            requestedFadeMs: Long,
        ): Long {
            if (durationMs <= 0L) return requestedFadeMs
            val ceiling = (durationMs * CrossfadeHandler.SMART_MAX_TRACK_FRACTION).toLong()
            return requestedFadeMs.coerceAtMost(ceiling.coerceAtLeast(CrossfadeHandler.SMART_MIN_FADE_MS))
        }
    }
}

@OptIn(UnstableApi::class)
internal class CrossfadeHandler(
    private val scope: () -> CoroutineScope,
    private val host: SwappableLocalPlayer,
    private val isLocalPlayback: () -> Boolean,
    private val canStart: () -> Boolean,
    private val createPlayer: () -> ExoPlayer,
    private val activatePlayer: (target: ExoPlayer, source: ExoPlayer) -> Unit,
    private val releasePlayer: (ExoPlayer) -> Unit,
    private val volumeFor: (mediaId: String) -> Float,
    private val processorFor: (ExoPlayer) -> SmartMixAudioProcessor?,
    private val skipSilencePreference: () -> Boolean,
    private val onMixProgress: (CrossfadePlan, Float) -> Unit,
    private val onFadeFinished: () -> Unit,
    private val onAbandoned: (CrossfadePlan) -> Unit,
) {
    private class ActiveFade(
        val plan: CrossfadePlan,
        val outgoing: ExoPlayer,
        val active: ExoPlayer,
        val outgoingStartMs: Long,
        val outgoingEndMs: Long,
        var introTrimActive: Boolean,
    ) {
        var job: Job? = null
        var elapsedMs = 0L
        var outgoingSpeedFactor = 1f
    }

    private var scheduledPlan: CrossfadePlan? = null
    private var prepareMessage: PlayerMessage? = null
    private var startMessage: PlayerMessage? = null
    private var watchMessage: PlayerMessage? = null
    private var watchJob: Job? = null
    private var incoming: ExoPlayer? = null
    private var incomingPlan: CrossfadePlan? = null
    private var fade: ActiveFade? = null

    val isFading: Boolean
        get() = fade != null

    private val incomingListener =
        object : Player.Listener {
            override fun onEvents(
                player: Player,
                events: Player.Events,
            ) {
                if (!events.contains(Player.EVENT_PLAYER_ERROR)) return
                val error = player.playerError ?: return
                Timber.tag(TAG).w(error, "Crossfade incoming player failed")
                scope().launch {
                    if (incoming !== player) return@launch
                    val plan = incomingPlan
                    clearSchedule()
                    plan?.let(onAbandoned)
                }
            }
        }

    private val outgoingListener =
        object : Player.Listener {
            override fun onEvents(
                player: Player,
                events: Player.Events,
            ) {
                val ended = player.playbackState == Player.STATE_ENDED || player.playbackState == Player.STATE_IDLE
                if (!events.containsAny(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAYER_ERROR)) return
                if (!ended && player.playerError == null) return
                scope().launch {
                    if (fade?.outgoing === player) finishFade()
                }
            }
        }

    private val activeListener =
        object : Player.Listener {
            override fun onEvents(
                player: Player,
                events: Player.Events,
            ) {
                if (!events.containsAny(
                        Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        Player.EVENT_PLAYBACK_SUPPRESSION_REASON_CHANGED,
                        Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                    )
                ) {
                    return
                }
                fade?.takeIf { it.active === player }?.let(::syncOutgoingTransport)
            }
        }

    fun schedule(plan: CrossfadePlan?) {
        val current = scheduledPlan
        if (plan != null && current != null && plan.isSameSchedule(current) && startMessage?.isCanceled == false) {
            val position = host.exoPlayer.currentPosition
            if (position < current.triggerPositionMs) {
                if (position >= current.prepareAtPositionMs && incoming == null) prepareIncoming(current)
                val watchFrom = current.watchFromPositionMs
                if (watchFrom != null && position >= watchFrom && watchJob?.isActive != true) startWatch(current)
                return
            }
        }
        clearSchedule()
        if (plan == null || !host.canSwap) return
        val player = host.exoPlayer
        if (!matchesSource(plan, player)) return
        val position = player.currentPosition
        if (position >= plan.triggerPositionMs) return
        scheduledPlan = plan
        if (position >= plan.prepareAtPositionMs) {
            prepareIncoming(plan)
        } else {
            prepareMessage =
                player.sendMessageAt(plan.outgoingIndex, plan.prepareAtPositionMs) {
                    if (scheduledPlan == plan) prepareIncoming(plan)
                }
        }
        plan.watchFromPositionMs?.let { watchFrom ->
            if (position >= watchFrom) {
                startWatch(plan)
            } else {
                watchMessage =
                    player.sendMessageAt(plan.outgoingIndex, watchFrom) {
                        if (scheduledPlan == plan) startWatch(plan)
                    }
            }
        }
        startMessage =
            player.sendMessageAt(plan.outgoingIndex, plan.triggerPositionMs) {
                if (scheduledPlan == plan) start(plan, earlyStart = false)
            }
    }

    fun clearSchedule() {
        prepareMessage?.cancel()
        prepareMessage = null
        startMessage?.cancel()
        startMessage = null
        stopWatch()
        scheduledPlan = null
        releaseIncoming()
    }

    fun finishFade() {
        finishFade(notify = true)
    }

    fun cancel() {
        clearSchedule()
        finishFade(notify = false)
    }

    private fun stopWatch() {
        watchMessage?.cancel()
        watchMessage = null
        watchJob?.cancel()
        watchJob = null
    }

    private fun startWatch(plan: CrossfadePlan) {
        watchMessage = null
        watchJob?.cancel()
        watchJob =
            scope().launch {
                var quietSinceMs = -1L
                while (currentCoroutineContext().isActive && scheduledPlan == plan) {
                    val source = host.exoPlayer
                    if (!matchesSource(plan, source)) break
                    val now = SystemClock.elapsedRealtime()
                    val processor = processorFor(source)
                    val position = source.currentPosition
                    val remainingMs = (source.duration.takeIf { it != C.TIME_UNSET } ?: 0L) - position
                    val quiet =
                        processor != null &&
                            now - processor.levelUpdatedAtMs <= LEVEL_STALE_MS &&
                            processor.levelRms < QUIET_LEVEL_RMS
                    if (source.isPlaying && quiet) {
                        if (quietSinceMs < 0L) quietSinceMs = now
                        if (now - quietSinceMs >= QUIET_HOLD_MS && remainingMs >= SMART_MIN_REMAINING_MS) {
                            watchJob = null
                            startEarly(plan, position, remainingMs)
                            return@launch
                        }
                    } else {
                        quietSinceMs = -1L
                    }
                    delay(WATCH_INTERVAL_MS)
                }
            }
    }

    private fun startEarly(
        plan: CrossfadePlan,
        positionMs: Long,
        remainingMs: Long,
    ) {
        val fadeMs = plan.fadeDurationMs.coerceAtMost(remainingMs)
        Timber.tag(TAG).d("Smart Mix detected a quiet outro at %d ms; mixing early over %d ms", positionMs, fadeMs)
        start(plan.copy(fadeDurationMs = fadeMs), earlyStart = true)
    }

    private fun prepareIncoming(plan: CrossfadePlan) {
        prepareMessage?.cancel()
        prepareMessage = null
        val source = host.exoPlayer
        if (!matchesSource(plan, source)) return
        releaseIncoming()
        val next =
            runCatching(createPlayer)
                .onFailure { Timber.tag(TAG).e(it, "Unable to create crossfade player") }
                .getOrNull() ?: return
        next.addListener(incomingListener)
        next.volume = 0f
        next.playWhenReady = false
        loadQueue(next, source, plan)
        next.prepare()
        incoming = next
        incomingPlan = plan
    }

    private fun start(
        plan: CrossfadePlan,
        earlyStart: Boolean,
    ) {
        startMessage?.cancel()
        startMessage = null
        prepareMessage?.cancel()
        prepareMessage = null
        stopWatch()
        scheduledPlan = null
        val source = host.exoPlayer
        if (!source.playWhenReady || !isLocalPlayback() || !canStart() || !matchesSource(plan, source)) {
            releaseIncoming()
            return
        }
        finishFade(notify = false)

        val prepared = incoming?.takeIf { plan.isSameTransition(incomingPlan) && it.playerError == null }
        if (prepared == null) releaseIncoming()
        incoming = null
        incomingPlan = null
        val next =
            prepared?.also {
                if (queueMatches(it, source, plan)) {
                    syncQueueModes(it, source)
                } else {
                    loadQueue(it, source, plan)
                }
            } ?: runCatching(createPlayer)
                .onFailure { Timber.tag(TAG).e(it, "Unable to create crossfade player") }
                .getOrNull()
                ?.also {
                    loadQueue(it, source, plan)
                    it.prepare()
                }
        if (next == null) {
            onAbandoned(plan)
            return
        }
        next.removeListener(incomingListener)
        activatePlayer(next, source)

        val outgoingStartMs = source.currentPosition
        val durationEndMs = source.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: (plan.triggerPositionMs + plan.fadeDurationMs)
        val outgoingEndMs =
            if (earlyStart) {
                (outgoingStartMs + plan.fadeDurationMs).coerceAtMost(durationEndMs)
            } else {
                durationEndMs
            }
        val trimIntroSilence = plan.smartTiming && !next.skipSilenceEnabled
        val state =
            ActiveFade(
                plan = plan,
                outgoing = source,
                active = next,
                outgoingStartMs = outgoingStartMs.coerceAtMost(outgoingEndMs),
                outgoingEndMs = outgoingEndMs,
                introTrimActive = trimIntroSilence,
            )
        fade = state
        next.volume = 0f
        if (trimIntroSilence) next.skipSilenceEnabled = true
        applyFrame(state, SmartMixCurves.frame(plan.style, 0f), applyGains = false)
        next.playWhenReady = true
        if (!host.swapTo(next)) {
            fade = null
            processorFor(source)?.clearFilter()
            releasePlayer(next)
            onAbandoned(plan)
            return
        }
        if (fade !== state) return

        retireOutgoing(source)
        source.addListener(outgoingListener)
        next.addListener(activeListener)
        syncOutgoingTransport(state)
        onMixProgress(plan, 0f)
        state.job = scope().launch { runFade(state) }
    }

    private suspend fun runFade(state: ActiveFade) {
        var lastTickMs = SystemClock.elapsedRealtime()
        while (currentCoroutineContext().isActive && fade === state) {
            if (!isLocalPlayback()) break
            val outgoing = state.outgoing
            if (outgoing.playbackState == Player.STATE_ENDED || outgoing.playbackState == Player.STATE_IDLE) break
            val active = host.exoPlayer
            if (active !== state.active || active.currentMediaItem?.mediaId != state.plan.incomingMediaId) break

            val now = SystemClock.elapsedRealtime()
            if (active.isPlaying) state.elapsedMs += now - lastTickMs
            lastTickMs = now
            if (state.introTrimActive && introHasStarted(state, now)) endIntroTrim(state)

            val positionProgress = progress(outgoing.currentPosition - state.outgoingStartMs, state.outgoingEndMs - state.outgoingStartMs)
            val elapsedProgress = progress(state.elapsedMs, state.plan.fadeDurationMs)
            val mixProgress = maxOf(positionProgress, elapsedProgress)
            applyFrame(state, SmartMixCurves.frame(state.plan.style, mixProgress), applyGains = true)
            onMixProgress(state.plan, mixProgress)
            if (mixProgress >= 1f) break

            delay(if (active.playWhenReady) FRAME_MS else IDLE_FRAME_MS)
        }
        if (fade === state) finishFade(notify = true)
    }

    private fun applyFrame(
        state: ActiveFade,
        frame: SmartMixFrame,
        applyGains: Boolean,
    ) {
        if (applyGains) {
            state.outgoing.volume = volumeFor(state.plan.outgoingMediaId) * frame.outgoingGain
            state.active.volume = volumeFor(state.plan.incomingMediaId) * frame.incomingGain
        }
        processorFor(state.outgoing)?.setFilter(frame.outgoingFilter)
        processorFor(state.active)?.setFilter(frame.incomingFilter)
        if (abs(frame.outgoingSpeed - state.outgoingSpeedFactor) >= TAPE_SPEED_STEP ||
            (frame.outgoingSpeed != state.outgoingSpeedFactor && frame.outgoingSpeed <= SmartMixCurves.MIN_TAPE_SPEED)
        ) {
            state.outgoingSpeedFactor = frame.outgoingSpeed
            syncOutgoingTransport(state)
        }
    }

    private fun finishFade(notify: Boolean) {
        val state = fade ?: return
        fade = null
        state.job?.cancel()
        state.job = null
        state.active.removeListener(activeListener)
        state.outgoing.removeListener(outgoingListener)
        processorFor(state.active)?.clearFilter()
        if (state.introTrimActive && host.exoPlayer === state.active) endIntroTrim(state)
        releasePlayer(state.outgoing)
        if (notify) onFadeFinished()
    }

    private fun introHasStarted(
        state: ActiveFade,
        nowMs: Long,
    ): Boolean {
        if (state.active.currentPosition >= INTRO_TRIM_MAX_MS) return true
        val processor = processorFor(state.active) ?: return true
        return nowMs - processor.levelUpdatedAtMs <= LEVEL_STALE_MS && processor.levelRms >= INTRO_AUDIBLE_LEVEL_RMS
    }

    private fun endIntroTrim(state: ActiveFade) {
        state.introTrimActive = false
        state.active.skipSilenceEnabled = skipSilencePreference()
    }

    private fun syncOutgoingTransport(state: ActiveFade) {
        val active = state.active
        val base = active.playbackParameters
        val factor = state.outgoingSpeedFactor
        state.outgoing.playbackParameters =
            if (factor == 1f) base else PlaybackParameters(base.speed * factor, base.pitch * factor)
        state.outgoing.playWhenReady =
            active.playWhenReady && active.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE
    }

    private fun retireOutgoing(player: ExoPlayer) {
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.shuffleModeEnabled = false
        val currentIndex = player.currentMediaItemIndex
        if (currentIndex + 1 < player.mediaItemCount) player.removeMediaItems(currentIndex + 1, player.mediaItemCount)
        if (currentIndex > 0) player.removeMediaItems(0, currentIndex)
    }

    private fun releaseIncoming() {
        val player = incoming ?: return
        incoming = null
        incomingPlan = null
        player.removeListener(incomingListener)
        releasePlayer(player)
    }

    private fun loadQueue(
        target: ExoPlayer,
        source: ExoPlayer,
        plan: CrossfadePlan,
    ) {
        target.setMediaItems(source.mediaItems(), plan.incomingIndex, 0L)
        syncQueueModes(target, source)
    }

    private fun syncQueueModes(
        target: ExoPlayer,
        source: ExoPlayer,
    ) {
        if (source.shuffleOrder.length == target.mediaItemCount) target.setShuffleOrder(source.shuffleOrder)
        target.repeatMode = source.repeatMode
        target.shuffleModeEnabled = source.shuffleModeEnabled
        target.playbackParameters = source.playbackParameters
    }

    private fun matchesSource(
        plan: CrossfadePlan,
        source: ExoPlayer,
    ): Boolean =
        source.currentMediaItemIndex == plan.outgoingIndex &&
            source.currentMediaItem?.mediaId == plan.outgoingMediaId &&
            plan.incomingIndex in 0 until source.mediaItemCount &&
            source.getMediaItemAt(plan.incomingIndex).mediaId == plan.incomingMediaId

    private fun queueMatches(
        target: ExoPlayer,
        source: ExoPlayer,
        plan: CrossfadePlan,
    ): Boolean {
        if (target.mediaItemCount != source.mediaItemCount) return false
        if (target.currentMediaItemIndex != plan.incomingIndex) return false
        for (index in 0 until source.mediaItemCount) {
            if (target.getMediaItemAt(index).mediaId != source.getMediaItemAt(index).mediaId) return false
        }
        return true
    }

    private fun ExoPlayer.mediaItems(): List<MediaItem> = List(mediaItemCount) { getMediaItemAt(it) }

    private fun ExoPlayer.sendMessageAt(
        mediaItemIndex: Int,
        positionMs: Long,
        action: () -> Unit,
    ): PlayerMessage =
        createMessage { _, _ -> action() }
            .setLooper(Looper.getMainLooper())
            .setPosition(mediaItemIndex, positionMs)
            .send()

    private fun progress(
        elapsedMs: Long,
        totalMs: Long,
    ): Float = if (totalMs <= 0L) 1f else (elapsedMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)

    companion object {
        const val PREPARE_LEAD_MS = 10_000L
        const val SMART_WATCH_WINDOW_MS = 15_000L
        const val SMART_MIN_FADE_MS = 1_000L
        const val SMART_MAX_TRACK_FRACTION = 0.2
        const val SMART_MIN_REMAINING_MS = 1_500L
        private const val TAG = "Crossfade"
        private const val FRAME_MS = 25L
        private const val IDLE_FRAME_MS = 150L
        private const val WATCH_INTERVAL_MS = 100L
        private const val QUIET_HOLD_MS = 1_500L
        private const val QUIET_LEVEL_RMS = 0.01f
        private const val INTRO_AUDIBLE_LEVEL_RMS = 0.02f
        private const val INTRO_TRIM_MAX_MS = 8_000L
        private const val LEVEL_STALE_MS = 1_000L
        private const val TAPE_SPEED_STEP = 0.05f
    }
}
