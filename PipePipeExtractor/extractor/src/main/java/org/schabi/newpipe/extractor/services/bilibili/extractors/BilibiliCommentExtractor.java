package org.schabi.newpipe.extractor.services.bilibili.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.apache.commons.lang3.StringEscapeUtils;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.comments.CommentsExtractor;
import org.schabi.newpipe.extractor.comments.CommentsInfoItem;
import org.schabi.newpipe.extractor.comments.CommentsInfoItemsCollector;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.bilibili.utils;

import javax.annotation.Nonnull;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.FETCH_COMMENTS_URL;
import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.WWW_REFERER;
import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.getDefaultCookies;
import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.getUserAgentHeaders;

public class BilibiliCommentExtractor extends CommentsExtractor {
    private static final List<String> SORT_ORDERS = Arrays.asList("Top", "Newest");

    JsonObject data = new JsonObject();
    private int sortOrder = 0;

    public BilibiliCommentExtractor(StreamingService service, ListLinkHandler uiHandler) {
        super(service, uiHandler);
    }

    @Override
    public void onFetchPage(@Nonnull Downloader downloader) throws IOException, ExtractionException {
        try {
            String url = getUrl();
            if (!isRepliesOfComment(url) && sortOrder == 1) {
                url = buildFetchUrl(url, sortOrder, "");
            }
            String response = utils.getRiskCheckedBody(isRepliesOfComment(url)
                    ? getDownloader().get(url, getUserAgentHeaders(getLinkHandler().getOriginalUrl()))
                    : getDownloader().get(url));
            final JsonObject parsed = JsonParser.object().from(response);
            data = parsed.getObject("data");
            if (data == null) {
                throw new ExtractionException("Bilibili comments response missing data");
            }
        } catch (JsonParserException e) {
            throw new ExtractionException("Could not parse Bilibili comments", e);
        }
    }

    @Nonnull
    @Override
    public InfoItemsPage<CommentsInfoItem> getInitialPage() throws IOException, ExtractionException {
        return getPage(new Page(getUrl(), getDefaultCookies()));
    }

    @Override
    public InfoItemsPage<CommentsInfoItem> getPage(Page page) throws IOException, ExtractionException {
        String pageUrl = page.getUrl();
        String initialUrl = getUrl();

        if (data == null) {
            data = new JsonObject();
        }
        JsonArray results;
        if (pageUrl.equals(initialUrl)) { // first page with top comments
            // Copy instead of mutating the cached top_replies array: calling
            // getInitialPage() again used to append replies a second time.
            results = new JsonArray();
            final JsonArray topReplies = data.getArray("top_replies");
            if (topReplies != null) {
                for (int i = 0; i < topReplies.size(); i++) {
                    final JsonObject topReply = topReplies.getObject(i);
                    if (topReply != null) {
                        topReply.put("isTop", true);
                        results.add(topReply);
                    }
                }
            }
            final JsonArray replies = data.getArray("replies");
            if (replies != null) {
                results.addAll(replies);
            }
        } else { // other pages
            try {
                final String responseJson = utils.getRiskCheckedBody(
                        isRepliesOfComment(pageUrl)
                                ? getDownloader().get(pageUrl, getUserAgentHeaders(WWW_REFERER))
                                : getDownloader().get(pageUrl));
                final JsonObject parsedData = JsonParser.object().from(responseJson).getObject("data");
                if (parsedData == null) {
                    throw new ExtractionException("Bilibili comments response missing data");
                }
                data = parsedData;
            } catch (JsonParserException e) {
                // Reusing the previous page's data here duplicated comments
                // and could paginate forever on the same offset.
                throw new ExtractionException("Could not parse Bilibili comments page", e);
            }
            results = data.getArray("replies");
        }

        if (results == null || results.isEmpty()) { // empty page
            return new InfoItemsPage<>(new CommentsInfoItemsCollector(getServiceId()), null);
        }

        final CommentsInfoItemsCollector collector = new CommentsInfoItemsCollector(getServiceId());
        for (int i = 0; i < results.size(); i++) {
            final JsonObject result = results.getObject(i);
            if (result != null) {
                collector.commit(new BilibiliCommentsInfoItemExtractor(result));
            }
        }

        if (!isRepliesOfComment(pageUrl)) { //comments
            final JsonObject cursor = data.getObject("cursor");
            if (cursor == null || cursor.getBoolean("is_end")) {
                return new InfoItemsPage<>(collector, null);
            }
            //data.cursor.pagination_reply.next_offset
            final JsonObject paginationReply = cursor.getObject("pagination_reply");
            final String offset = paginationReply == null ? null
                    : paginationReply.getString("next_offset");
            if (offset == null || offset.isEmpty()) {
                return new InfoItemsPage<>(collector, null);
            }
            return new InfoItemsPage<>(collector, new Page(buildFetchUrl(initialUrl, sortOrder, offset), getDefaultCookies()));
        } else { //replies
            if (9 > results.size() && pageUrl.contains("pn=1")) {
                return new InfoItemsPage<>(collector, null);
            }
            return new InfoItemsPage<>(collector, new Page(utils.getNextPageFromCurrentUrl(pageUrl, "pn", 1), getDefaultCookies()));
        }
    }

    @Override
    public boolean isCommentsDisabled() throws ExtractionException {
        return "LIVE".equals(getId());
    }

    private static boolean isRepliesOfComment(String requestUrl) {
        return requestUrl == null || !requestUrl.contains(FETCH_COMMENTS_URL);
    }

    private static String buildFetchUrl(String url, int sortOrder, String offset) {
        final LinkedHashMap<String, String> params = new LinkedHashMap<>();
        params.put("oid", url != null && url.contains("oid=")
                ? url.split("oid=")[1].split("&")[0] : "");
        params.put("type", "1");
        params.put("mode", sortOrder == 1 ? "2" : "3");
        params.put("pagination_str", "{\"offset\":\""
                + StringEscapeUtils.escapeJson(offset == null ? "" : offset) + "\"}");
        params.put("plat", "1");
        params.put("web_location", "1315875");
        return utils.getWbiResult(FETCH_COMMENTS_URL, params);
    }

    @Override
    public List<String> getSortOrders() {
        return Collections.unmodifiableList(SORT_ORDERS);
    }

    @Override
    public int getSortOrder() {
        return sortOrder;
    }

    @Override
    public void setSortOrder(final int requestedSortOrder) {
        if (requestedSortOrder < -1 || requestedSortOrder >= SORT_ORDERS.size()) {
            throw new IllegalArgumentException("Invalid comment sort order");
        }
        if (requestedSortOrder >= 0) {
            sortOrder = requestedSortOrder;
        }
    }
}
