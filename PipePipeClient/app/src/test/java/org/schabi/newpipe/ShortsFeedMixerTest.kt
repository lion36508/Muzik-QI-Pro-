package org.schabi.newpipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortsFeedMixerTest {
    private val youtube = 0
    private val tiktok = -1001
    private val bilibili = 1
    private val nico = 2
    private val odysee = 3

    private fun item(platform: Int, id: String): Pair<Int, String> = platform to id

    private fun pool(platform: Int, prefix: String, count: Int) =
        (1..count).map { item(platform, "$prefix$it") }

    private fun assemble(
        pools: Map<Int, List<Pair<Int, String>>>,
        previousPlatform: Int? = null,
        maxItems: Int = Int.MAX_VALUE
    ) = ShortsFeedAssembler.assemble(
        pools = pools,
        youtubeId = youtube,
        tiktokId = tiktok,
        platformOf = { it.first },
        keyOf = { "${it.first}:${it.second}" },
        previousPlatform = previousPlatform,
        maxItems = maxItems
    )

    private fun assertNoAdjacent(items: List<Pair<Int, String>>) {
        items.zipWithNext().forEach { (a, b) ->
            assertTrue("adjacent repeat of ${a.first}", a.first != b.first)
        }
    }

    @Test
    fun exactFourThreeThreePerTen() {
        val feed = assemble(
            mapOf(
                youtube to pool(youtube, "y", 30),
                tiktok to pool(tiktok, "t", 30),
                bilibili to pool(bilibili, "b", 10),
                nico to pool(nico, "n", 10),
                odysee to pool(odysee, "o", 10)
            ),
            maxItems = 30
        )
        assertEquals(30, feed.size)
        feed.chunked(10).forEach { window ->
            assertEquals(4, window.count { it.first == tiktok })
            assertEquals(3, window.count { it.first == youtube })
            assertEquals(
                3,
                window.count { it.first != tiktok && it.first != youtube }
            )
        }
        assertNoAdjacent(feed)
        // Others rotate round-robin across platforms.
        val others = feed.filter { it.first != tiktok && it.first != youtube }
            .map { it.first }
        assertEquals(listOf(bilibili, nico, odysee), others.take(3))
    }

    @Test
    fun noAdjacentAcrossShownPrefixBoundary() {
        for (previous in listOf(youtube, tiktok, bilibili)) {
            val feed = assemble(
                mapOf(
                    youtube to pool(youtube, "y", 10),
                    tiktok to pool(tiktok, "t", 10),
                    bilibili to pool(bilibili, "b", 5),
                    nico to pool(nico, "n", 5)
                ),
                previousPlatform = previous,
                maxItems = 20
            )
            assertTrue(feed.first().first != previous)
            assertNoAdjacent(feed)
            // Rotation keeps 4/3/3 exact over the first 10.
            val window = feed.take(10)
            assertEquals(4, window.count { it.first == tiktok })
            assertEquals(3, window.count { it.first == youtube })
        }
    }

    @Test
    fun missingTikTokRedistributesWithoutAdjacentRepeats() {
        val feed = assemble(
            mapOf(
                youtube to pool(youtube, "y", 10),
                bilibili to pool(bilibili, "b", 5),
                nico to pool(nico, "n", 5)
            )
        )
        assertEquals(20, feed.size)
        assertEquals(10, feed.count { it.first == youtube })
        assertNoAdjacent(feed)
    }

    @Test
    fun missingYouTubeAndOthersStillAlternates() {
        val feed = assemble(
            mapOf(
                tiktok to pool(tiktok, "t", 6),
                bilibili to pool(bilibili, "b", 6)
            )
        )
        assertEquals(12, feed.size)
        assertNoAdjacent(feed)
    }

    @Test
    fun singlePlatformDrainsFully() {
        val feed = assemble(mapOf(tiktok to pool(tiktok, "t", 5)))
        assertEquals(5, feed.size)
    }

    @Test
    fun duplicatesEmittedOnceAndEmptyPoolsEmpty() {
        val feed = assemble(
            mapOf(
                youtube to listOf(item(youtube, "same"), item(youtube, "same")),
                tiktok to pool(tiktok, "t", 2)
            )
        )
        assertEquals(3, feed.size)
        assertTrue(assemble(emptyMap()).isEmpty())
    }

    @Test
    fun tailReplanAfterArrivalKeepsRatioAndBoundary() {
        // First plan: no TikTok yet. Then TikTok arrives and the tail is
        // re-planned behind a shown prefix ending in YouTube.
        val prefixLast = youtube
        val feed = assemble(
            mapOf(
                youtube to pool(youtube, "y", 9),
                tiktok to pool(tiktok, "t", 12),
                bilibili to pool(bilibili, "b", 9)
            ),
            previousPlatform = prefixLast,
            maxItems = 20
        )
        assertTrue(feed.first().first != prefixLast)
        assertNoAdjacent(feed)
        feed.chunked(10).forEach { window ->
            assertEquals(4, window.count { it.first == tiktok })
        }
    }
}
