package org.schabi.newpipe.extractor.services.acfun.extractors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;

import org.junit.jupiter.api.Test;
import org.schabi.newpipe.extractor.MediaFormat;
import org.schabi.newpipe.extractor.stream.DeliveryMethod;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

class AcFunStreamExtractorTest {

    private static JsonObject json(final String text) throws Exception {
        return JsonParser.object().from(text);
    }

    private static VideoStream stream(final String resolution) {
        return new VideoStream.Builder()
                .setId("acfun-" + resolution)
                .setContent("https://cdn.example.com/" + resolution + ".m3u8",
                        true)
                .setIsVideoOnly(false)
                .setResolution(resolution)
                .setMediaFormat(MediaFormat.MPEG_4)
                .setDeliveryMethod(DeliveryMethod.HLS)
                .build();
    }

    @Test
    void startsAtOrBelow720p() {
        final List<VideoStream> streams = new ArrayList<>(Arrays.asList(
                stream("1080p"), stream("360p"), stream("720p"),
                stream("unknown")));
        AcFunStreamExtractor.sortForStart(streams);
        assertEquals("720p", streams.get(0).getResolution());
        assertEquals("360p", streams.get(1).getResolution());
        assertEquals("1080p", streams.get(streams.size() - 1).getResolution());

        // Only above-720p available: still starts with the tallest.
        final List<VideoStream> tall = new ArrayList<>(Arrays.asList(
                stream("1080p"), stream("2160p")));
        AcFunStreamExtractor.sortForStart(tall);
        assertEquals("2160p", tall.get(0).getResolution());
    }

    @Test
    void heightParsedFromLabels() {
        assertEquals(720, AcFunStreamExtractor.heightFromLabel("720P"));
        assertEquals(720, AcFunStreamExtractor.heightFromLabel("720p60"));
        assertEquals(720, AcFunStreamExtractor.heightFromLabel("1280x720"));
        assertEquals(1080, AcFunStreamExtractor.heightFromLabel("1080"));
        assertEquals(0, AcFunStreamExtractor.heightFromLabel("P2"));
        assertEquals(0, AcFunStreamExtractor.heightFromLabel(null));
    }

    @Test
    void resolutionFallsBackToQualityLabel() throws Exception {
        assertEquals("720p", AcFunStreamExtractor.resolutionOf(
                json("{\"qualityLabel\":\"高清 720P\"}")));
        assertEquals("480p", AcFunStreamExtractor.resolutionOf(
                json("{\"height\":\"480\",\"qualityLabel\":\"720P\"}")));
        assertEquals(VideoStream.RESOLUTION_UNKNOWN,
                AcFunStreamExtractor.resolutionOf(json("{}")));
    }

    @Test
    void backupUrlsAreAlternates() throws Exception {
        assertEquals(Arrays.asList("https://a/b.m3u8", "https://c/d.m3u8"),
                AcFunStreamExtractor.backupUrls(json(
                        "{\"backupUrl\":[\"https://a/b.m3u8\","
                                + "{\"url\":\"https://c/d.m3u8\"}]}")));
        assertEquals(Arrays.asList("https://a/b.m3u8"),
                AcFunStreamExtractor.backupUrls(
                        json("{\"backupUrl\":\"https://a/b.m3u8\"}")));
        assertTrue(AcFunStreamExtractor.backupUrls(json("{}")).isEmpty());
    }

    @Test
    void geoPlayErrorCodeDetected() throws Exception {
        assertTrue(AcFunStreamExtractor.isGeoBlocked(
                json("{\"currentVideoInfo\":{\"playErrorCode\":10114}}"),
                null));
        assertTrue(AcFunStreamExtractor.isGeoBlocked(
                json("{\"playErrorCode\":\"10114\"}"), null));
        assertFalse(AcFunStreamExtractor.isGeoBlocked(
                json("{\"currentVideoInfo\":{\"playErrorCode\":0}}"),
                "\"playErrorCode\":10114"));
        // Unparsed page: raw body check still fails fast.
        assertTrue(AcFunStreamExtractor.isGeoBlocked(null,
                "window.videoInfo={\"playErrorCode\": 10114}"));
        assertFalse(AcFunStreamExtractor.isGeoBlocked(null,
                "window.videoInfo={\"playErrorCode\": 0}"));
    }
}
