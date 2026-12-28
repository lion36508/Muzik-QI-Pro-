package org.schabi.newpipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsFeedMixerTest {
    @Test
    fun fullWindowUsesFiftyTwentyThirtyTarget() {
        val items = ShortsFeedMixer.mix(
            listOf(
                ShortsFeedSource("tiktok", 50, (1..30).map { "t$it" }),
                ShortsFeedSource("youtube", 20, (1..30).map { "y$it" }),
                ShortsFeedSource("other", 30, (1..30).map { "o$it" })
            ),
            keyOf = { it },
            maxItems = 20
        )

        assertEquals(20, items.size)
        assertEquals(10, items.count { it.startsWith("t") })
        assertEquals(4, items.count { it.startsWith("y") })
        assertEquals(6, items.count { it.startsWith("o") })
    }

    @Test
    fun unavailableTikTokShareIsRedistributedAcrossAvailableSources() {
        val items = ShortsFeedMixer.mix(
            listOf(
                ShortsFeedSource("tiktok", 50, emptyList()),
                ShortsFeedSource("youtube", 20, (1..30).map { "y$it" }),
                ShortsFeedSource("other", 30, (1..30).map { "o$it" })
            ),
            keyOf = { it },
            maxItems = 20
        )

        assertEquals(20, items.size)
        assertEquals(8, items.count { it.startsWith("y") })
        assertEquals(12, items.count { it.startsWith("o") })
        assertTrue(items.none { it.startsWith("t") })
    }

    @Test
    fun duplicateItemsAreEmittedOnlyOnce() {
        val items = ShortsFeedMixer.mix(
            listOf(
                ShortsFeedSource("youtube", 20, listOf("same", "y2")),
                ShortsFeedSource("other", 30, listOf("same", "o2"))
            ),
            keyOf = { it },
            maxItems = 10
        )

        assertEquals(3, items.size)
        assertEquals(3, items.distinct().size)
    }

    @Test
    fun emptySourcesReturnAnEmptyFeed() {
        assertTrue(
            ShortsFeedMixer.mix<String>(
                listOf(ShortsFeedSource("tiktok", 50, emptyList<String>())),
                keyOf = { it }
            ).isEmpty()
        )
    }
}
