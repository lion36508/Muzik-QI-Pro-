package org.schabi.newpipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class QPlayDiscoverFeedTest {

    private fun item(serviceId: Int, id: String): StreamInfoItem =
        StreamInfoItem(
            serviceId, "https://example.com/$serviceId/$id", "title $id",
            StreamType.VIDEO_STREAM
        )

    private fun items(serviceId: Int, count: Int): List<StreamInfoItem> =
        (1..count).map { item(serviceId, "$it") }

    private fun maxRun(feed: List<StreamInfoItem>): Int {
        var best = 0
        var run = 0
        var last: Int? = null
        for (item in feed) {
            run = if (item.serviceId == last) run + 1 else 1
            last = item.serviceId
            best = maxOf(best, run)
        }
        return best
    }

    @Test
    fun discoverFeedNeverRunsSamePlatformMoreThanTwice() {
        val feed = qplayDiscoverFeedItems(
            linkedMapOf(
                1 to items(1, 12),
                2 to items(2, 3),
                3 to items(3, 3)
            )
        )
        assertEquals(18, feed.size)
        assertTrue("max run was ${maxRun(feed)}", maxRun(feed) <= 2)
    }

    @Test
    fun discoverFeedIsStableAndDedupesByUrl() {
        val shared = StreamInfoItem(
            2, "https://example.com/1/1", "dup", StreamType.VIDEO_STREAM
        )
        val input = linkedMapOf(
            1 to items(1, 4),
            2 to listOf(shared) + items(2, 4)
        )
        val first = qplayDiscoverFeedItems(input)
        val second = qplayDiscoverFeedItems(input)
        assertEquals(first.map { it.url }, second.map { it.url })
        assertEquals(first.size, first.map { it.url }.distinct().size)
        // Within-service order is preserved.
        assertEquals(
            listOf("1", "2", "3", "4"),
            first.filter { it.serviceId == 1 }
                .map { it.url.substringAfterLast('/') }
        )
    }

    @Test
    fun discoverFeedSinglePlatformKeepsAllItems() {
        val feed = qplayDiscoverFeedItems(mapOf(7 to items(7, 12)))
        assertEquals(12, feed.size)
        assertEquals((1..12).map { "$it" },
            feed.map { it.url.substringAfterLast('/') })
    }

    @Test
    fun discoverInitialCapIsTwelvePerService() {
        assertEquals(12, QPLAY_DISCOVER_INITIAL_PER_SERVICE)
        assertEquals(
            12,
            items(1, 30).take(QPLAY_DISCOVER_INITIAL_PER_SERVICE).size
        )
    }

    @Test
    fun thumbnailUrlNormalization() {
        assertEquals(
            "https://i0.hdslb.com/bfs/archive/x.jpg",
            qplayNormalizeThumbnailUrl("//i0.hdslb.com/bfs/archive/x.jpg")
        )
        assertEquals(
            "https://i0.hdslb.com/x.jpg",
            qplayNormalizeThumbnailUrl("http://i0.hdslb.com/x.jpg")
        )
        assertEquals(
            "https://i0.hdslb.com/x.jpg",
            qplayNormalizeThumbnailUrl("http//i0.hdslb.com/x.jpg")
        )
        assertEquals(
            "https://nicovideo.cdn.nimg.jp/x.jpg",
            qplayNormalizeThumbnailUrl("https://nicovideo.cdn.nimg.jp/x.jpg")
        )
        assertNull(qplayNormalizeThumbnailUrl(null))
        assertNull(qplayNormalizeThumbnailUrl("  "))
    }

    @Test
    fun shortsAppendOnlyKeepsLoadedOrderAndDedupesById() {
        val existing = items(1, 3) + items(2, 2)
        val candidates = listOf(
            item(1, "2"), // duplicate id already loaded
            item(3, "1"),
            item(3, "1"), // duplicate within candidates
            item(2, "9")
        )
        val merged = qplayAppendOnlyShorts(existing, candidates)
        // Loaded prefix is byte-for-byte the same order/indices.
        assertEquals(existing.map { it.url }, merged.take(existing.size).map { it.url })
        assertEquals(
            listOf("https://example.com/3/1", "https://example.com/2/9"),
            merged.drop(existing.size).map { it.url }
        )
    }

    @Test
    fun stagedPreloadThresholdsAreTwentyThirtyTwenty() {
        assertEquals(0.20f, QPlayShortsPreloader.CURRENT_START_FRACTION, 0.001f)
        assertEquals(0.30f, QPlayShortsPreloader.NEXT_FRACTION, 0.001f)
        assertEquals(0.20f, QPlayShortsPreloader.NEXT_NEXT_FRACTION, 0.001f)
        assertEquals(2, QPlayShortsPreloader.MAX_CONCURRENT_PRELOADS)
    }

    @Test
    fun shortsGateStartsAtTwentyPercentNotBefore() {
        // 19% buffered: keep loading, do not start yet.
        assertFalse(
            qplayShortsGateReady(
                bufferedPct = 19, bufferedMs = 1_900L, videoReady = true,
                playerReady = true, preloadedFraction = 0f, waitedMs = 1_000L
            )
        )
        // 20% buffered: start playing, keep loading in background.
        assertTrue(
            qplayShortsGateReady(
                bufferedPct = 20, bufferedMs = 2_000L, videoReady = true,
                playerReady = true, preloadedFraction = 0f, waitedMs = 1_000L
            )
        )
        // Audio never starts before video/player readiness.
        assertFalse(
            qplayShortsGateReady(
                bufferedPct = 80, bufferedMs = 8_000L, videoReady = false,
                playerReady = false, preloadedFraction = 0f, waitedMs = 1_000L
            )
        )
    }

    @Test
    fun shortsGatePreloadedNextStartsInstantlyOnScroll() {
        // Next was preloaded to ~30% cached; player percentage lags
        // the cache but a small reported buffer is enough to start.
        assertTrue(
            qplayShortsGateReady(
                bufferedPct = 5, bufferedMs = 600L, videoReady = true,
                playerReady = true,
                preloadedFraction = QPlayShortsPreloader.NEXT_FRACTION,
                waitedMs = 200L
            )
        )
        // Slow-network escape: 6s wait + 0.5s buffered still starts
        // instead of holding on the thumbnail forever.
        assertTrue(
            qplayShortsGateReady(
                bufferedPct = 8, bufferedMs = 600L, videoReady = true,
                playerReady = true, preloadedFraction = 0f, waitedMs = 6_500L
            )
        )
    }

    @Test
    fun shortsAppendOnlyExcludedCandidatesNeverEnterButLoadedStay() {
        val existing = items(1, 2)
        val excluded = setOf(QPlayShortsMix.key(item(2, "1")))
        val merged = qplayAppendOnlyShorts(
            existing,
            listOf(item(2, "1"), item(2, "2")),
            excludedKeys = excluded
        )
        assertEquals(
            existing.map { it.url } + "https://example.com/2/2",
            merged.map { it.url }
        )
    }
}
