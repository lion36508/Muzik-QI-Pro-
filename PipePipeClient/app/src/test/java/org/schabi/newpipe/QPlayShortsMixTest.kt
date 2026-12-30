package org.schabi.newpipe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class QPlayShortsMixTest {

    private fun item(
        serviceId: Int,
        id: String,
        duration: Long = 30L,
        type: StreamType = StreamType.VIDEO_STREAM,
        shortForm: Boolean = false
    ): StreamInfoItem = StreamInfoItem(
        serviceId, "https://example.com/$id", "title $id", type
    ).apply {
        setDuration(duration)
        setShortFormContent(shortForm)
    }

    @Test
    fun eligibilityKeepsShortAndRejectsLongLiveAudioUnknown() {
        assertTrue(QPlayShortsMix.isEligible(item(0, "a", duration = 60L)))
        assertTrue(QPlayShortsMix.isEligible(item(0, "b", duration = 180L)))
        assertTrue(QPlayShortsMix.isEligible(item(0, "c", duration = -1L, shortForm = true)))
        assertFalse(QPlayShortsMix.isEligible(item(0, "d", duration = 181L)))
        assertFalse(QPlayShortsMix.isEligible(item(0, "e", duration = -1L)))
        assertFalse(
            QPlayShortsMix.isEligible(
                item(0, "f", duration = 30L, type = StreamType.LIVE_STREAM)
            )
        )
        assertFalse(
            QPlayShortsMix.isEligible(
                item(0, "g", duration = 30L, type = StreamType.AUDIO_STREAM)
            )
        )
    }

    @Test
    fun interleaveMixesPlatformsWithoutRepeatsOrSeen() {
        val yt = ServiceList.YouTube.serviceId
        val bi = ServiceList.BiliBili.serviceId
        val ru = ServiceList.Rumble.serviceId
        val seenItem = item(bi, "seen1")
        val mixed = QPlayShortsMix.interleave(
            mapOf(
                yt to (1..6).map { item(yt, "yt$it") },
                bi to listOf(seenItem) + (1..3).map { item(bi, "bi$it") },
                ru to (1..3).map { item(ru, "ru$it") }
            ),
            seed = 42L,
            seen = setOf(QPlayShortsMix.key(seenItem))
        )
        assertEquals(12, mixed.size)
        assertEquals(mixed.size, mixed.map { QPlayShortsMix.key(it) }.distinct().size)
        assertFalse(mixed.any { it.url.endsWith("seen1") })
        // Not blocks of one platform: first four span at least two sources.
        assertTrue(mixed.take(4).map { it.serviceId }.distinct().size >= 2)
        assertEquals(setOf(yt, bi, ru), mixed.map { it.serviceId }.toSet())
    }

    @Test
    fun seenKeysArePerPlatformAndLegacyYoutubeIdsStillMatch() {
        val biItem = item(ServiceList.BiliBili.serviceId, "12345")
        assertFalse(QPlayShortsMix.isSeen(biItem, setOf("12345")))
        val ytItem = StreamInfoItem(
            ServiceList.YouTube.serviceId,
            "https://youtube.com/shorts/abcDEF123_-",
            "t",
            StreamType.VIDEO_STREAM
        )
        assertTrue(QPlayShortsMix.isSeen(ytItem, setOf("abcDEF123_-")))
    }
}

class QPlayShortsAssembleTailTest {
    private fun item(serviceId: Int, id: String): StreamInfoItem =
        StreamInfoItem(
            serviceId, "https://example.com/$id", "title $id",
            StreamType.VIDEO_STREAM
        ).apply {
            setDuration(30L)
            setShortFormContent(true)
        }

    @org.junit.Test
    fun assembleTailRatioBoundaryAndPrefixExclusion() {
        val yt = ServiceList.YouTube.serviceId
        val bi = ServiceList.BiliBili.serviceId
        val prefix = listOf(item(yt, "shown"))
        val tail = QPlayShortsMix.assembleTail(
            pools = mapOf(
                yt to listOf(item(yt, "shown")) + (1..10).map { item(yt, "y$it") },
                QPLAY_TIKTOK_SERVICE_ID to (1..12).map {
                    item(QPLAY_TIKTOK_SERVICE_ID, "t$it")
                },
                bi to (1..10).map { item(bi, "b$it") }
            ),
            seed = 7L,
            seen = emptySet(),
            shownPrefix = prefix
        )
        org.junit.Assert.assertFalse(tail.any { it.url.endsWith("shown") })
        org.junit.Assert.assertTrue(tail.first().serviceId != yt)
        tail.zipWithNext().forEach { (a, b) ->
            org.junit.Assert.assertTrue(a.serviceId != b.serviceId)
        }
        val window = tail.take(10)
        org.junit.Assert.assertEquals(
            4, window.count { it.serviceId == QPLAY_TIKTOK_SERVICE_ID }
        )
        org.junit.Assert.assertEquals(3, window.count { it.serviceId == yt })
        org.junit.Assert.assertEquals(3, window.count { it.serviceId == bi })
    }
}
