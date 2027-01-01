/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class QueueRemovalOrderTest {
    @Test
    fun queueRemovalIdentity_survivesTimelineUidChanges() {
        val original = queueRemovalIdentity("entry-1", "old-window-uid")
        val replacement = queueRemovalIdentity("entry-1", "new-window-uid")

        assertEquals(original, replacement)
    }

    @Test
    fun queueRemovalIdentity_fallsBackToTimelineUidWhenEntryIdIsMissing() {
        assertEquals(
            queueRemovalIdentity(null, "window-uid"),
            queueRemovalIdentity("", "window-uid"),
        )
    }

    @Test
    fun restoreQueueOrder_reinsertsRemovedItemAfterPlayerSwap() {
        val original = listOf(
            queueRemovalIdentity("a", "old-a"),
            queueRemovalIdentity("b", "old-b"),
            queueRemovalIdentity("c", "old-c"),
            queueRemovalIdentity("d", "old-d"),
        )
        val current = listOf(
            queueRemovalIdentity("a", "new-a"),
            queueRemovalIdentity("c", "new-c"),
            queueRemovalIdentity("d", "new-d"),
        )

        assertEquals(original, restoreQueueOrder(original, current, setOf(original[1])))
    }

    @Test
    fun restoreQueueOrder_preservesShuffleTraversalAfterPlayerSwap() {
        val originalShuffleOrder = listOf(
            queueRemovalIdentity("c", "old-c"),
            queueRemovalIdentity("a", "old-a"),
            queueRemovalIdentity("d", "old-d"),
            queueRemovalIdentity("b", "old-b"),
        )
        val currentShuffleOrder = listOf(
            queueRemovalIdentity("c", "new-c"),
            queueRemovalIdentity("a", "new-a"),
            queueRemovalIdentity("d", "new-d"),
        )

        assertEquals(
            originalShuffleOrder,
            restoreQueueOrder(originalShuffleOrder, currentShuffleOrder, setOf(originalShuffleOrder.last())),
        )
    }
}
