package org.schabi.newpipe.extractor.services.acfun;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;

import org.junit.jupiter.api.Test;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;

import java.util.List;
import java.util.Map;

class AcFunApiTest {

    private static JsonObject json(final String text) throws Exception {
        return JsonParser.object().from(text);
    }

    @Test
    void partObjectsAreNotHarvestedAsVideos() throws Exception {
        // Regression: nested part objects {id,title:"P2",duration} became
        // cover-less videos with a fabricated ac<part-id> url.
        final List<StreamInfoItem> items = AcFunApi.items(0, json(
                "{\"data\":{\"list\":[{"
                        + "\"contentId\":12345,\"title\":\"Real video\","
                        + "\"coverUrl\":\"https://imgs.aixifan.com/cover.jpg\","
                        + "\"duration\":600,"
                        + "\"videoList\":["
                        + "{\"id\":9001,\"title\":\"P1\",\"duration\":300},"
                        + "{\"id\":9002,\"title\":\"P2\",\"duration\":300}],"
                        + "\"currentVideoInfo\":{\"id\":9001,\"title\":\"P1\","
                        + "\"durationMillis\":300000},"
                        + "\"user\":{\"id\":77,\"name\":\"Uploader\","
                        + "\"title\":\"Uploader\",\"duration\":5}"
                        + "}]}}"));
        assertEquals(1, items.size());
        assertEquals("https://www.acfun.cn/v/ac12345", items.get(0).getUrl());
        assertEquals("Real video", items.get(0).getName());
        assertEquals("https://imgs.aixifan.com/cover.jpg",
                items.get(0).getThumbnailUrl());
        assertEquals("Uploader", items.get(0).getUploaderName());
    }

    @Test
    void bareIdAndCoverlessItemsAreRejected() throws Exception {
        final List<StreamInfoItem> items = AcFunApi.items(0, json(
                "{\"list\":["
                        // bare id only (part/channel shape)
                        + "{\"id\":9002,\"title\":\"P2\",\"duration\":300,"
                        + "\"coverUrl\":\"https://imgs.aixifan.com/x.jpg\"},"
                        // real id but no cover
                        + "{\"contentId\":222,\"title\":\"No cover\","
                        + "\"duration\":300},"
                        // dougaId + cover is accepted
                        + "{\"dougaId\":\"333\",\"title\":\"Douga\","
                        + "\"cover\":\"//imgs.aixifan.com/d.jpg\"},"
                        // shareUrl ac<digits> + cover is accepted
                        + "{\"title\":\"Shared\","
                        + "\"shareUrl\":\"https://www.acfun.cn/v/ac444\","
                        + "\"thumbnail\":\"/static/s.jpg\"}"
                        + "]}"));
        assertEquals(2, items.size());
        assertEquals("https://www.acfun.cn/v/ac333", items.get(0).getUrl());
        assertEquals("https://imgs.aixifan.com/d.jpg",
                items.get(0).getThumbnailUrl());
        assertEquals("https://www.acfun.cn/v/ac444", items.get(1).getUrl());
        assertEquals("https://www.acfun.cn/static/s.jpg",
                items.get(1).getThumbnailUrl());
    }

    @Test
    void coverCandidatesFallBackAndNormalize() throws Exception {
        final List<StreamInfoItem> items = AcFunApi.items(0, json(
                "{\"list\":[{\"contentId\":555,\"title\":\"Fallback\","
                        + "\"coverUrl\":\"\","
                        + "\"cover\":\"not a url\","
                        + "\"picUrl\":\"http:\\\\/\\\\/tx.yximgs.com\\\\/p.jpg\"}]}"));
        assertEquals(1, items.size());
        assertEquals("https://tx.yximgs.com/p.jpg",
                items.get(0).getThumbnailUrl());

        assertEquals("https://imgs.aixifan.com/a.jpg",
                AcFunApi.normalizeCover("https:\\u002F\\u002Fimgs.aixifan.com\\u002Fa.jpg"));
        assertEquals("https://www.acfun.cn/img/a.jpg",
                AcFunApi.normalizeCover("img/a.jpg"));
        assertEquals("https://imgs.gifshow.com/a.jpg",
                AcFunApi.normalizeCover("imgs.gifshow.com/a.jpg"));
        assertNull(AcFunApi.normalizeCover("data:image/png;base64,AAAA"));
        assertNull(AcFunApi.normalizeCover("javascript:alert(1)"));
        assertNull(AcFunApi.normalizeCover(""));
        assertNull(AcFunApi.normalizeCover(null));
    }

    @Test
    void partIdsRoundTrip() {
        assertEquals("12345_2",
                AcFunApi.idFromUrl("https://www.acfun.cn/v/ac12345_2"));
        assertEquals("12345",
                AcFunApi.idFromUrl("https://www.acfun.com/v/ac12345"));
        assertEquals("https://www.acfun.cn/v/ac12345_2",
                AcFunApi.watchUrl("12345_2"));
        assertTrue(AcFunApi.acceptsUrl("https://www.acfun.tv/v/ac12345_3"));
        assertNull(AcFunApi.idFromUrl("https://example.com/v/ac12345"));
    }

    @Test
    void imageHeadersCoverAcfunCdnHosts() {
        final AcFunService service = new AcFunService(0);
        for (final String url : new String[]{
                "https://imgs.aixifan.com/a.jpg",
                "https://tx.yximgs.com/a.jpg",
                "https://yximgs.com/a.jpg",
                "https://imgs.gifshow.com/a.jpg",
                "https://www.acfun.com/a.jpg",
                "https://cdn.acfun.cn/a.jpg",
                "https://p2.kwimgs.com/a.jpg"}) {
            final Map<String, String> headers =
                    service.getImageRequestHeaders(url);
            assertNotNull(headers, url);
            assertEquals("https://www.acfun.cn/", headers.get("Referer"));
            assertNotNull(headers.get("User-Agent"));
        }
        // Look-alike hosts must not get the headers.
        assertNull(service.getImageRequestHeaders(
                "https://evilacfun.cn.example.com/a.jpg"));
        assertNull(service.getImageRequestHeaders(
                "https://notyximgs.com/a.jpg"));
        assertNull(service.getImageRequestHeaders(null));
    }
}
