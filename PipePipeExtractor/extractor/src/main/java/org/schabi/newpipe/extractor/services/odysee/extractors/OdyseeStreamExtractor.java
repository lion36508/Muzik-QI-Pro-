package org.schabi.newpipe.extractor.services.odysee.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;

import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandler;
import org.schabi.newpipe.extractor.services.hub.HubJson;
import org.schabi.newpipe.extractor.services.linkonly.PublicLinkStreamExtractor;
import org.schabi.newpipe.extractor.services.odysee.OdyseeApi;

import java.io.IOException;

import javax.annotation.Nonnull;

/**
 * Resolve claim metadata, then `get` for the public streaming url.
 * Paid claims and c:disable-download are respected with a clear message.
 */
public class OdyseeStreamExtractor extends PublicLinkStreamExtractor {
    public OdyseeStreamExtractor(final StreamingService service,
                                 final LinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        final String uri = getId();
        final JsonArray urls = new JsonArray();
        urls.add(uri);
        final JsonObject resolveParams = new JsonObject();
        resolveParams.put("urls", urls);
        final JsonObject resolved = OdyseeApi.rpc(downloader, "resolve", resolveParams);
        final JsonObject result = HubJson.obj(resolved, "result");
        JsonObject claim = HubJson.obj(result, uri);
        if (claim == null && result != null && !result.keySet().isEmpty()) {
            claim = HubJson.obj(result, result.keySet().iterator().next());
        }
        if (claim == null || HubJson.obj(claim, "error") != null) {
            throw new ContentNotAvailableException(
                    "This Odysee video could not be found. It may be deleted or private.");
        }
        final JsonObject value = HubJson.obj(claim, "value");
        if (value == null) {
            throw new ContentNotAvailableException(
                    "This Odysee link is not a playable video.");
        }
        if (HubJson.obj(value, "fee") != null) {
            throw new ContentNotAvailableException(
                    "This Odysee video is paid content and cannot be played free in QPlay.");
        }
        final JsonArray tags = HubJson.arr(value, "tags");
        if (tags != null) {
            for (int i = 0; i < tags.size() && i < 200; i++) {
                if ("c:disable-download".equals(HubJson.strAt(tags, i))) {
                    throw new ContentNotAvailableException(
                            "The uploader disabled downloads/playback outside Odysee "
                                    + "for this video.");
                }
            }
        }
        title = HubJson.str(value, "title");
        description = HubJson.str(value, "description");
        if (description == null) {
            description = "";
        }
        final JsonObject thumbnail = HubJson.obj(value, "thumbnail");
        thumbnailUrl = HubJson.str(thumbnail, "url");
        if (thumbnailUrl == null) {
            thumbnailUrl = "";
        }
        final JsonObject video = HubJson.obj(value, "video");
        final JsonObject audio = HubJson.obj(value, "audio");
        durationSeconds = Math.max(0, HubJson.lng(video, "duration",
                HubJson.lng(audio, "duration", 0)));
        final JsonObject channel = HubJson.obj(claim, "signing_channel");
        final JsonObject channelValue = HubJson.obj(channel, "value");
        uploaderName = HubJson.str(channelValue, "title");
        if (uploaderName == null) {
            final String channelName = HubJson.str(channel, "name");
            uploaderName = channelName == null ? null : channelName.replace("@", "");
        }
        uploaderUrl = OdyseeApi.watchUrl(channel);

        final JsonObject getParams = new JsonObject();
        getParams.put("uri", uri);
        getParams.put("save_file", false);
        final JsonObject got = OdyseeApi.rpc(downloader, "get", getParams);
        final JsonObject getResult = HubJson.obj(got, "result");
        String streamUrl = HubJson.str(getResult, "streaming_url");
        if (streamUrl == null) {
            streamUrl = HubJson.str(getResult, "download_path");
        }
        if (streamUrl == null || !streamUrl.startsWith("http")) {
            throw new ContentNotAvailableException(
                    "Odysee did not provide a public stream for this video. "
                            + "It may have no active seeds or be restricted.");
        }
        streamUrls.add(streamUrl);
        requireStream(OdyseeApi.NAME, "");
    }
}
