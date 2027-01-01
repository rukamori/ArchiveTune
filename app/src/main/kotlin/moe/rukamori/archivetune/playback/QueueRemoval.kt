/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import moe.rukamori.archivetune.extensions.buildRestoredShuffleOrderIndices

private data class QueueEntryIdentity(val id: String)

internal fun queueRemovalIdentity(queueEntryId: String?, timelineUid: Any): Any =
    queueEntryId?.takeIf { it.isNotBlank() }?.let(::QueueEntryIdentity) ?: timelineUid

internal fun restoreQueueOrder(
    originalOrder: List<Any>,
    currentOrder: List<Any>,
    removedKeys: Set<Any>,
): List<Any> {
    val currentKeys = currentOrder.toHashSet()
    val before = mutableMapOf<Any, List<Any>>()
    var pending = mutableListOf<Any>()
    var lastSurvivingKey: Any? = null
    originalOrder.forEach { key ->
        if (key in removedKeys) {
            pending.add(key)
        } else if (key in currentKeys) {
            if (pending.isNotEmpty()) {
                before[key] = pending
                pending = mutableListOf()
            }
            lastSurvivingKey = key
        }
    }
    return buildList(currentOrder.size + removedKeys.size) {
        if (lastSurvivingKey == null) addAll(pending)
        currentOrder.forEach { key ->
            before[key]?.let { addAll(it) }
            add(key)
            if (key == lastSurvivingKey) addAll(pending)
        }
    }
}

internal class QueueRemoval private constructor(
    private val source: Player,
    private val originalWindows: List<Timeline.Window>,
    private val originalShuffleKeys: List<Any>,
    private val removedKeys: Set<Any>,
) {
    val removedItems = originalWindows.filter { it.removalKey() in removedKeys }.map { it.mediaItem }

    fun restore(player: Player): Boolean {
        if (player !== source) return false

        val currentWindows = player.currentTimeline.windows()
        val originalKeys = originalWindows.map { it.removalKey() }
        val currentKeys = currentWindows.map { it.removalKey() }
        val survivingKeys = originalKeys.filterNot { it in removedKeys }.toHashSet()
        if (survivingKeys.isEmpty()) {
            if (currentKeys.isNotEmpty()) return false
        } else if (currentKeys.none { it in survivingKeys }) {
            return false
        }

        val restoredKeys = restoreQueueOrder(originalKeys, currentKeys, removedKeys)
        val currentKeysByUid = currentWindows.associate { it.uid to it.removalKey() }
        val currentShuffleKeys =
            player.currentTimeline.shuffleUids().mapNotNull(currentKeysByUid::get)
        val restoredShuffleKeys = restoreQueueOrder(originalShuffleKeys, currentShuffleKeys, removedKeys)
        val removedWindows = originalWindows.filter { it.removalKey() in removedKeys }.associateBy { it.removalKey() }
        var index = 0
        while (index < restoredKeys.size) {
            if (restoredKeys[index] !in removedKeys) {
                index++
                continue
            }
            val insertionIndex = index
            val items = buildList {
                while (index < restoredKeys.size && restoredKeys[index] in removedKeys) {
                    add(removedWindows.getValue(restoredKeys[index]).mediaItem)
                    index++
                }
            }
            player.addMediaItems(insertionIndex, items)
        }

        val exoPlayer = when (player) {
            is ExoPlayer -> player
            is SwappableLocalPlayer -> player.exoPlayer
            else -> null
        }
        if (exoPlayer != null) {
            val restoredIndices = restoredKeys.withIndex().associate { it.value to it.index }
            exoPlayer.setShuffleOrder(
                DefaultShuffleOrder(
                    buildRestoredShuffleOrderIndices(restoredShuffleKeys.map(restoredIndices::getValue)),
                    System.currentTimeMillis(),
                ),
            )
        }
        return true
    }

    companion object {
        fun remove(player: Player, windows: List<Timeline.Window>): QueueRemoval? {
            val originalWindows = player.currentTimeline.windows()
            val requestedKeys = windows.mapTo(HashSet()) { it.removalKey() }
            val removedIndices = originalWindows.indices.filter { originalWindows[it].removalKey() in requestedKeys }
            if (removedIndices.isEmpty()) return null

            val keysByUid = originalWindows.associate { it.uid to it.removalKey() }
            val removal = QueueRemoval(
                source = player,
                originalWindows = originalWindows,
                originalShuffleKeys = player.currentTimeline.shuffleUids().mapNotNull(keysByUid::get),
                removedKeys = removedIndices.mapTo(HashSet()) { originalWindows[it].removalKey() },
            )
            removedIndices.asReversed().forEach(player::removeMediaItem)
            return removal
        }

        private fun Timeline.windows(): List<Timeline.Window> =
            List(windowCount) { index -> getWindow(index, Timeline.Window()) }

        private fun Timeline.shuffleUids(): List<Any> = buildList(windowCount) {
            val window = Timeline.Window()
            var index = getFirstWindowIndex(true)
            while (index != C.INDEX_UNSET) {
                add(getWindow(index, window).uid)
                index = getNextWindowIndex(index, Player.REPEAT_MODE_OFF, true)
            }
        }
    }
}

private fun Timeline.Window.removalKey(): Any = queueRemovalIdentity(mediaItem.queueEntryId, uid)
