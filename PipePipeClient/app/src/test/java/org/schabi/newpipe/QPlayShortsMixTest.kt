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
