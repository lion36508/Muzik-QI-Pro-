package org.schabi.newpipe.extractor.services.niconico.extractors;

import static org.schabi.newpipe.extractor.services.niconico.NiconicoService.CHANNEL_URL;
import static org.schabi.newpipe.extractor.services.niconico.NiconicoService.getMylistHeaders;
import static org.schabi.newpipe.extractor.utils.Utils.isNullOrEmpty;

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
import org.schabi.newpipe.extractor.channel.ChannelExtractor;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.search.filter.Filter;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;
import org.schabi.newpipe.extractor.utils.Parser;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;


public class NiconicoUserExtractor extends ChannelExtractor {
    private static final int USER_VIDEOS_PAGE_SIZE = 100;

    private Document rss;
    private JsonObject videoData;
    private String uploaderName;
    private String uploaderUrl;
    private String uploaderAvatarUrl;
    private JsonObject info;
    private String channel_info;
    private String channelId;
    private int type; //0 user 1 channel

    public NiconicoUserExtractor(final StreamingService service,
                                 final ListLinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(final @Nonnull Downloader downloader)
            throws IOException, ExtractionException {
        if (getLinkHandler().getUrl() != null
                && getLinkHandler().getUrl().contains(CHANNEL_URL)) {
            type = 1;
            final String rssUrl = getLinkHandler().getUrl() + "/video?rss=2.0&page=1";
            final Response rssResponse = getDownloader().get(rssUrl);
            NiconicoServiceParsingHelper.throwIfBlocked(rssResponse);
            rss = Jsoup.parse(rssResponse.responseBody());
            final Response userResponse = getDownloader().get(getLinkHandler().getUrl());
            NiconicoServiceParsingHelper.throwIfBlocked(userResponse);
            final Document user = Jsoup.parse(userResponse.responseBody());
            channel_info = user.select("meta[name=description]").attr("content");
            uploaderName = user.select("meta[property=og:site_name]").attr("content");
            uploaderAvatarUrl = user.select("meta[property=og:image]").attr("content");
            uploaderUrl = getLinkHandler().getUrl();
            try {
                channelId = Parser.matchGroup1("channel_id\\s*=\\s*'(ch\\d+)'", user.html());
            } catch (final ParsingException e) {
                channelId = null;
            }
            return ;
        }

        final Response userResponse = getDownloader().get(getLinkHandler().getUrl());
        NiconicoServiceParsingHelper.throwIfBlocked(userResponse);
        final Document user = Jsoup.parse(userResponse.responseBody());

        try {
            final Element initialData = user.getElementById("js-initial-userpage-data");
            if (initialData == null) {
                throw new ExtractionException("could not parse user information.");
            }
            info = JsonParser.object()
                    .from(initialData.attr("data-initial-data")).getObject("state");
            final JsonObject infoObj = getUserObject();
            if (infoObj == null) {
                throw new ExtractionException("could not parse user information.");
            }
            uploaderName = infoObj.getString("nickname");
            uploaderUrl = getLinkHandler().getUrl();
            final JsonObject icons = infoObj.getObject("icons");
            uploaderAvatarUrl = icons == null ? "" : icons.getString("large", "");
            videoData = fetchUserVideos(getUserVideosUrl(1));
        } catch (final JsonParserException | NullPointerException e) {
            throw new ExtractionException("could not parse user information.", e);
        }
    }

    private JsonObject getUserObject() {
        final JsonObject userDetails = info == null ? null : info.getObject("userDetails");
        final JsonObject inner = userDetails == null ? null
                : userDetails.getObject("userDetails");
        return inner == null ? null : inner.getObject("user");
    }

    private String getUserId() {
        final String id = getLinkHandler() == null ? null : getLinkHandler().getId();
        if (id == null) {
            return "";
        }
        final String[] parts = id.split("user/");
        return parts.length > 1 ? parts[1] : id;
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        return uploaderName == null ? "" : uploaderName;
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage() throws IOException, ExtractionException {
        final StreamInfoItemsCollector streamInfoItemsCollector =
                new StreamInfoItemsCollector(getServiceId());

        final String currentPageUrl;
        final Page nextPage;
        if (type == 1) {
            if (rss == null) {
                throw new ParsingException("Could not parse channel videos");
            }
            final Elements items = rss.select("item");
            for (final Element item : items) {
                streamInfoItemsCollector.commit(new NiconicoTrendRSSExtractor(item, uploaderName,
                        uploaderUrl, uploaderAvatarUrl));
            }
            currentPageUrl = getLinkHandler().getUrl() + "/video?rss=2.0&page=1";
            nextPage = items.isEmpty() ? null : getNextPageFromCurrentUrl(currentPageUrl);
        } else {
            currentPageUrl = getUserVideosUrl(1);
            nextPage = collectUserVideos(videoData, streamInfoItemsCollector, currentPageUrl);
        }

        if (ServiceList.NicoNico.getFilterTypes().contains("channels")) {
            streamInfoItemsCollector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
        }
        return new InfoItemsPage<>(streamInfoItemsCollector, nextPage);
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(final Page page)
            throws IOException, ExtractionException {
        if (page == null || isNullOrEmpty(page.getUrl())) {
            throw new IllegalArgumentException("page does not contain an URL.");
        }

        final StreamInfoItemsCollector streamInfoItemsCollector =
                new StreamInfoItemsCollector(getServiceId());

        final Page nextPage;
        if (page.getUrl().contains("nvapi.nicovideo.jp/v3/users/")) {
            nextPage = collectUserVideos(fetchUserVideos(page.getUrl()),
                    streamInfoItemsCollector, page.getUrl());
        } else {
            final Response rawResponse = getDownloader().get(page.getUrl(),
                    NiconicoService.LOCALE);
            NiconicoServiceParsingHelper.throwIfBlocked(rawResponse);
            final Document response = Jsoup.parse(rawResponse.responseBody());
            final Elements items = response.getElementsByTag("item");
            for (final Element item : items) {
                streamInfoItemsCollector.commit(new NiconicoTrendRSSExtractor(item, uploaderName,
                        uploaderUrl, uploaderAvatarUrl));
            }
            nextPage = items.isEmpty() ? null : getNextPageFromCurrentUrl(page.getUrl());
        }
        if (ServiceList.NicoNico.getFilterTypes().contains("channels")) {
            streamInfoItemsCollector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
        }
        return new InfoItemsPage<>(streamInfoItemsCollector, nextPage);
    }

    @Override
    public String getAvatarUrl() throws ParsingException {
        return uploaderAvatarUrl == null ? "" : uploaderAvatarUrl;
    }

    @Override
    public String getBannerUrl() throws ParsingException {
        // Niconico does not have user banner.
        return null;
    }

    @Override
    public long getSubscriberCount() throws ParsingException {
        if(type == 1){
            return -1;
        }
        final JsonObject user = getUserObject();
        return user == null ? -1 : user.getLong("followerCount");
    }

    @Override
    public String getDescription() throws ParsingException {
        if(type == 1){
            return channel_info == null ? "" : channel_info;
        }
        final JsonObject user = getUserObject();
        final String description = user == null ? null : user.getString("description");
        return description == null ? "" : Jsoup.parse(description).wholeText();
    }


    private Page getNextPageFromCurrentUrl(final String currentUrl)
            throws ParsingException {
        final String page = "(?:\\?|&)page=(\\d+)(?:&|$)";
        try {
            final int nowPage = Integer.parseInt(Parser.matchGroup1(page, currentUrl));
            return new Page(currentUrl.replace("page=" + nowPage, "page=" + (nowPage + 1)));
        } catch (final Parser.RegexException e) {
            throw new ParsingException("could not parse pager.");
        }
    }

    private String getUserVideosUrl(final int page) {
        final String id = getUserId();
        return String.format("https://nvapi.nicovideo.jp/v3/users/%s/videos"
                        + "?sortKey=registeredAt&sortOrder=desc&sensitiveContents=mask"
                        + "&pageSize=%d&page=%d",
                id, USER_VIDEOS_PAGE_SIZE, page);
    }

    private JsonObject fetchUserVideos(final String url) throws IOException, ExtractionException {
        try {
            final Response response = getDownloader().get(url, getMylistHeaders());
            NiconicoServiceParsingHelper.throwIfBlocked(response);
            final JsonObject data = JsonParser.object()
                    .from(response.responseBody())
                    .getObject("data");
            if (data == null) {
                throw new ExtractionException("user videos response contains no data.");
            }
            return data;
        } catch (final JsonParserException | NullPointerException e) {
            throw new ExtractionException("could not parse user videos.", e);
        }
    }

    private Page collectUserVideos(final JsonObject data,
                                   final StreamInfoItemsCollector collector,
                                   final String currentPageUrl) throws ParsingException {
        final JsonArray items = data == null ? null : data.getArray("items");
        if (items == null) {
            throw new ParsingException("Could not parse user videos");
        }
        for (int i = 0; i < items.size(); i++) {
            final JsonObject entry = items.getObject(i);
            final JsonObject essential = entry == null ? null : entry.getObject("essential");
            if (essential != null) {
                collector.commit(new NiconicoSearchContentItemExtractor(essential));
            }
        }

        final int currentPage = Integer.parseInt(Parser.matchGroup1(
                "(?:\\?|&)page=(\\d+)(?:&|$)", currentPageUrl));
        if (items.isEmpty() || (long) currentPage * USER_VIDEOS_PAGE_SIZE
                >= data.getLong("totalCount")) {
            return null;
        }
        return getNextPageFromCurrentUrl(currentPageUrl);
    }

    @Nonnull
    @Override
    public List<ListLinkHandler> getTabs() throws ParsingException {
        if(type == 1){
            if (channelId == null || channelId.isEmpty()) {
                return Collections.emptyList();
            }
            final String lives = String.format("https://live.nicovideo.jp/front/api/v2/user-broadcast-history?providerId=%s&providerType=channel&isIncludeNonPublic=false&offset=0&limit=10&withTotalCount=true"
            , channelId);
            return Collections.singletonList(
                    new ListLinkHandler(lives, lives, getLinkHandler().getId(),
                            Collections.singletonList(new FilterItem(Filter.ITEM_IDENTIFIER_UNKNOWN, ChannelTabs.LIVESTREAMS)), null));
        }
        String id = getUserId();
        String mylists = String.format("https://nvapi.nicovideo.jp/v1/users/%s/mylists?sampleItemCount=3",id);
        String encodedName = "";
        try {
            encodedName = java.net.URLEncoder.encode(
                    uploaderName == null ? "" : uploaderName, "UTF-8");
        } catch (final java.io.UnsupportedEncodingException ignored) {
        }
        String series = String.format("https://nvapi.nicovideo.jp/v1/users/%s/series?page=1&pageSize=100&name=%s",id, encodedName);
        String lives = String.format("https://live.nicovideo.jp/front/api/v2/user-broadcast-history?providerId=%s&providerType=user&isIncludeNonPublic=false&offset=0&limit=10&withTotalCount=true"
        , id);
        return Arrays.asList(
                new ListLinkHandler(getUrl(), getUrl(), getLinkHandler().getId(),
                        Collections.singletonList(new FilterItem(Filter.ITEM_IDENTIFIER_UNKNOWN, ChannelTabs.VIDEOS)), null),
                new ListLinkHandler(mylists, mylists, getLinkHandler().getId(),
                        Collections.singletonList(new FilterItem(Filter.ITEM_IDENTIFIER_UNKNOWN, ChannelTabs.PLAYLISTS)), null),
                new ListLinkHandler(series, series, getLinkHandler().getId(),
                        Collections.singletonList(new FilterItem(Filter.ITEM_IDENTIFIER_UNKNOWN, ChannelTabs.ALBUMS)), null),
                new ListLinkHandler(lives, lives, getLinkHandler().getId(),
                        Collections.singletonList(new FilterItem(Filter.ITEM_IDENTIFIER_UNKNOWN, ChannelTabs.LIVESTREAMS)), null)
        );
    }
}
