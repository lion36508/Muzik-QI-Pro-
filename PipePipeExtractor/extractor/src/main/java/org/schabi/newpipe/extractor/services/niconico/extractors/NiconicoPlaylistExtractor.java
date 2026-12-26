package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.playlist.PlaylistExtractor;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import java.io.IOException;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;

import static org.schabi.newpipe.extractor.services.niconico.NiconicoService.*;

public class NiconicoPlaylistExtractor extends PlaylistExtractor {
    JsonObject data;

    public NiconicoPlaylistExtractor(StreamingService service, ListLinkHandler linkHandler) {
        super(service, linkHandler);
    }

    private String getPlaylistId() throws ParsingException {
        final String url = getLinkHandler() == null ? null : getLinkHandler().getUrl();
        final String[] parts = url == null ? new String[0] : url.split("/mylist/");
        if (parts.length < 2 || parts[1].isEmpty()) {
            throw new ParsingException("Could not parse playlist id from url");
        }
        return parts[1].split(Pattern.quote("?"))[0];
    }

    private JsonObject fetchMylist(final String apiUrl) throws IOException, ExtractionException {
        final Response response = getDownloader().get(apiUrl, getMylistHeaders());
        NiconicoServiceParsingHelper.throwIfBlocked(response);
        try {
            final JsonObject responseData = JsonParser.object()
                    .from(response.responseBody()).getObject("data");
            final JsonObject mylist = responseData == null ? null
                    : responseData.getObject("mylist");
            if (mylist == null) {
                throw new ParsingException("Could not parse playlist data");
            }
            return mylist;
        } catch (JsonParserException e) {
            throw new ParsingException("Could not parse playlist data", e);
        }
    }

    @Override
    public void onFetchPage(@Nonnull Downloader downloader) throws IOException, ExtractionException {
        data = fetchMylist(MYLIST_URL + getPlaylistId() + "?pageSize=100&page=1");
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        return data == null ? "" : data.getString("name", "");
    }

    private StreamInfoItemsCollector getCommittedCollector(JsonArray items){
        final StreamInfoItemsCollector collector
                = new StreamInfoItemsCollector(getServiceId());
        for (int i = 0; i< items.size(); i++) {
            if (items.getObject(i) != null) {
                collector.commit(new NiconicoPlaylistContentItemExtractor(items.getObject(i)));
            }
        }
        if (ServiceList.NicoNico.getFilterTypes().contains("playlists")) {
            collector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
        }
        return collector;
    }
    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage() throws IOException, ExtractionException {
        final JsonArray items = data == null ? null : data.getArray("items");
        if(items == null || items.size() == 0){
            return new InfoItemsPage<>(new StreamInfoItemsCollector(getServiceId()), null);
        }
        // Stop at the known total / a short page instead of always offering
        // page 2 (which paged forever on playlists with <=100 items).
        if (items.size() < 100 || items.size() >= data.getLong("totalItemCount")) {
            return new InfoItemsPage<>(getCommittedCollector(items), null);
        }
        final String nextPage = MYLIST_URL + getPlaylistId() + "?pageSize=100&page=2";
        return new InfoItemsPage<>(getCommittedCollector(items), new Page(nextPage));
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(Page page) throws IOException, ExtractionException {
        if (page == null || page.getUrl() == null) {
            throw new IllegalArgumentException("page does not contain an URL.");
        }
        data = fetchMylist(page.getUrl());
        final JsonArray items = data.getArray("items");
        if(items == null || items.size() == 0){
            return new InfoItemsPage<>(new StreamInfoItemsCollector(getServiceId()), null);
        }
        final String[] pageParts = page.getUrl().split("page=");
        final String currentPageString = pageParts[pageParts.length - 1].split("&")[0];
        final int currentPage;
        try {
            currentPage = Integer.parseInt(currentPageString);
        } catch (final NumberFormatException e) {
            return new InfoItemsPage<>(getCommittedCollector(items), null);
        }
        if (items.size() < 100
                || (long) currentPage * 100 >= data.getLong("totalItemCount")) {
            return new InfoItemsPage<>(getCommittedCollector(items), null);
        }
        String nextPage = page.getUrl().replace("page=" + currentPageString,
                "page=" + (currentPage + 1));
        return new InfoItemsPage<>(getCommittedCollector(items), new Page(nextPage));
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        final JsonObject owner = data == null ? null : data.getObject("owner");
        if (owner == null) {
            return "";
        }
        if("user".equals(owner.getString("ownerType"))){
            return USER_URL + owner.getString("id", "");
        } else {
            return CHANNEL_URL + owner.getString("id", "");
        }
    }

    @Override
    public String getUploaderName() throws ParsingException {
        final JsonObject owner = data == null ? null : data.getObject("owner");
        return owner == null ? "" : owner.getString("name", "");
    }

    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        final JsonObject owner = data == null ? null : data.getObject("owner");
        return owner == null ? "" : owner.getString("iconUrl", "");
    }

    @Override
    public boolean isUploaderVerified() throws ParsingException {
        return false;
    }

    @Override
    public long getStreamCount() throws ParsingException {
        return data == null ? -1 : data.getLong("totalItemCount");
    }
}
