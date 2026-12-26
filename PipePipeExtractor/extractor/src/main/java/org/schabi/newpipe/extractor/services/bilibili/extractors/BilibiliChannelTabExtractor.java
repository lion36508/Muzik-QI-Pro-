package org.schabi.newpipe.extractor.services.bilibili.extractors;

import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.getDefaultCookies;
import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.getHeaders;
import static org.schabi.newpipe.extractor.services.bilibili.utils.getNextPageFromCurrentUrl;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.bilibili.utils;

import java.io.IOException;

import javax.annotation.Nonnull;

public class BilibiliChannelTabExtractor extends ChannelTabExtractor {
    public BilibiliChannelTabExtractor(StreamingService service, ListLinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull Downloader downloader) throws IOException, ExtractionException {

    }

    private boolean isVideosTab() {
        return getLinkHandler().getContentFilters() != null
                && !getLinkHandler().getContentFilters().isEmpty()
                && ChannelTabs.VIDEOS.equals(getLinkHandler().getContentFilters().get(0).getName());
    }

    @Nonnull
    @Override
    public InfoItemsPage<InfoItem> getInitialPage() throws IOException, ExtractionException {
        if(isVideosTab()) {
            BilibiliChannelExtractor extractor = new BilibiliChannelExtractor(getService(), getLinkHandler());
            extractor.onFetchPage(getDownloader());
            return (InfoItemsPage<InfoItem>) (InfoItemsPage<?>) extractor.getInitialPage(); // I don't want to but to support YouTube I have to...
        }
        return getPage(new Page(getLinkHandler().getUrl(), getDefaultCookies()));
    }

    @Override
    public InfoItemsPage<InfoItem> getPage(Page page) throws IOException, ExtractionException {
        if(isVideosTab()) {
            BilibiliChannelExtractor extractor = new BilibiliChannelExtractor(getService(), getLinkHandler());
            return (InfoItemsPage<InfoItem>) (InfoItemsPage<?>) extractor.getPage(page); // I don't want to but to support YouTube I have to...
        }
        final MultiInfoItemsCollector collector = new MultiInfoItemsCollector(getServiceId());
        String response = utils.getRiskCheckedBody(getDownloader().get(page.getUrl(), getHeaders(getOriginalUrl())));
        try {
            JsonObject data = JsonParser.object().from(response).getObject("data");
            final JsonObject itemsLists = data == null ? null : data.getObject("items_lists");
            JsonArray seasons_list = itemsLists == null ? null : itemsLists.getArray("seasons_list");
            JsonArray series_list = itemsLists == null ? null : itemsLists.getArray("series_list");
            if (seasons_list == null) {
                seasons_list = new JsonArray();
            }
            if (series_list == null) {
                series_list = new JsonArray();
            }
            if(seasons_list.size() + series_list.size() == 0){
                return new InfoItemsPage<>(collector, null);
            }
            for(int i=0; i< seasons_list.size();i++){
                final JsonObject item = seasons_list.getObject(i);
                if (item == null) {
                    continue;
                }
                BilibiliPlaylistInfoItemExtractor extractor = new BilibiliPlaylistInfoItemExtractor
                        (item, "seasons_archives");
                if(extractor.getStreamCount() == 0){
                    continue;
                }
                collector.commit(extractor);
            }
            for(int i=0; i< series_list.size();i++){
                final JsonObject item = series_list.getObject(i);
                if (item == null) {
                    continue;
                }
                BilibiliPlaylistInfoItemExtractor extractor = new BilibiliPlaylistInfoItemExtractor
                        (item, "archives");
                if(extractor.getStreamCount() == 0){
                    continue;
                }
                collector.commit(extractor);
            }
        } catch (JsonParserException e) {
            throw new ExtractionException("Could not parse Bilibili channel playlists", e);
        }
        if (ServiceList.BiliBili.getFilterTypes().contains("channels")) {
            collector.applyBlocking(ServiceList.BiliBili.getFilterConfig());
        }
        return new InfoItemsPage<>(collector, new Page(getNextPageFromCurrentUrl(page.getUrl(), "page_num", 1), getDefaultCookies()));
    }
}
