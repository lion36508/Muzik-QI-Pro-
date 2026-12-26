package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import javax.annotation.Nonnull;
import java.io.IOException;

public class NiconicoSeriesExtractor extends PlaylistExtractor {
    private JsonObject data;
    private String uploaderName;
    private String uploaderUrl;
    private String avatar;
    private int count;
    private String name;
    private int type = 0;

    public NiconicoSeriesExtractor(StreamingService service, ListLinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull Downloader downloader) throws IOException, ExtractionException {
        final Response rawResponse = getDownloader().get(
                getLinkHandler().getUrl(), Localization.DEFAULT);
        NiconicoServiceParsingHelper.throwIfBlocked(rawResponse);
        Document response = Jsoup.parse(rawResponse.responseBody());
        type = 1;
        uploaderName = response.select("meta[property=profile:username]").attr("content");
        uploaderUrl = response.select("meta[property=og:url]").attr("content").split("/series/")[0];
        avatar = response.select("meta[property=og:image]").attr("content");
        // og:title/description format is not guaranteed; a missing marker used
        // to crash with ArrayIndexOutOfBounds/NumberFormat instead of parsing.
        count = 0;
        final String[] countParts = response.select("meta[property=og:title]")
                .attr("content").split("（全");
        if (countParts.length > 1) {
            try {
                count = Integer.parseInt(countParts[1].split("件）")[0].trim());
            } catch (final NumberFormatException ignored) {
                count = 0;
            }
        }
        final String description = response.select("meta[property=og:description]")
                .attr("content");
        final String[] nameParts = description.split("の「");
        name = nameParts.length > 1 ? nameParts[1].split("（全")[0] : description;
        try {
            data = JsonParser.object().from(response.select("div#js-initial-userpage-data").attr("data-initial-data"));
        } catch (JsonParserException e) {
            throw new ParsingException("Could not parse series data", e);
        }
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        return name;
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage() throws IOException, ExtractionException {
        final StreamInfoItemsCollector collector = new StreamInfoItemsCollector(getServiceId());

        final JsonArray nvapi = data == null ? null : data.getArray("nvapi");
        final JsonObject first = nvapi == null || nvapi.isEmpty() ? null : nvapi.getObject(0);
        final JsonObject body = first == null ? null : first.getObject("body");
        final JsonObject bodyData = body == null ? null : body.getObject("data");
        final JsonArray array = bodyData == null ? null : bodyData.getArray("items");
        if (array == null) {
            // Surface the failure instead of silently returning an empty
            // playlist that looks like a successful (unretryable) load.
            throw new ParsingException("Could not parse series items");
        }
        for (int i = 0; i < array.size(); i++) {
            if (array.getObject(i) != null) {
                collector.commit(new NiconicoPlaylistContentItemExtractor(array.getObject(i)));
            }
        }

        if (ServiceList.NicoNico.getFilterTypes().contains("playlists")) {
            collector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
        }

        return new InfoItemsPage<>(collector, null);
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(Page page) throws IOException, ExtractionException {
        return InfoItemsPage.emptyPage();
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        return uploaderUrl;
    }

    @Override
    public String getUploaderName() throws ParsingException {
        return uploaderName;
    }

    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        return avatar;
    }

    @Override
    public boolean isUploaderVerified() throws ParsingException {
        return false;
    }

    @Override
    public long getStreamCount() throws ParsingException {
        return count;
    }
}
