package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.channel.ChannelTabExtractor;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.linkhandler.ChannelTabs;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.services.bilibili.extractors.BilibiliChannelExtractor;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;

import java.io.IOException;

import javax.annotation.Nonnull;

public class NiconicoChannelTabExtractor extends ChannelTabExtractor {
    public NiconicoChannelTabExtractor(StreamingService service, ListLinkHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull Downloader downloader) throws IOException, ExtractionException {

    }

    private boolean isVideosTab() {
        return getLinkHandler() != null
                && getLinkHandler().getContentFilters() != null
                && !getLinkHandler().getContentFilters().isEmpty()
                && getLinkHandler().getContentFilters().get(0) != null
                && ChannelTabs.VIDEOS.equals(
                        getLinkHandler().getContentFilters().get(0).getName());
    }

    private static int parseIntParam(final String url, final String param) {
        if (url == null) {
            return -1;
        }
        final String[] parts = url.split(param + "=");
        if (parts.length < 2) {
            return -1;
        }
        try {
            return Integer.parseInt(parts[1].split("&")[0]);
        } catch (final NumberFormatException e) {
            return -1;
        }
    }

    @Nonnull
    @Override
    public InfoItemsPage<InfoItem> getInitialPage() throws IOException, ExtractionException {
        if(isVideosTab()) {
            NiconicoUserExtractor extractor = new NiconicoUserExtractor(getService(), getLinkHandler());
            extractor.onFetchPage(getDownloader());
            return (InfoItemsPage<InfoItem>) (InfoItemsPage<?>) extractor.getInitialPage();
        }
        return getPage(new Page(getLinkHandler().getUrl()));
    }

    @Override
    public InfoItemsPage<InfoItem> getPage(Page page) throws IOException, ExtractionException {
        if (page == null || page.getUrl() == null) {
            throw new IllegalArgumentException("page does not contain an URL.");
        }
        if(isVideosTab()) {
            NiconicoUserExtractor extractor = new NiconicoUserExtractor(getService(), getLinkHandler());
            return (InfoItemsPage<InfoItem>) (InfoItemsPage<?>) extractor.getPage(page);
        }
        try {
            final Response response = getDownloader().get(page.getUrl(),
                    NiconicoService.getMylistHeaders());
            NiconicoServiceParsingHelper.throwIfBlocked(response);
            JsonObject data = JsonParser.object().from(response.responseBody()).getObject("data");
            if (data == null) {
                throw new ParsingException("Could not parse channel tab data");
            }
            final MultiInfoItemsCollector collector = new MultiInfoItemsCollector(getServiceId());
            if(ChannelTabs.LIVESTREAMS.equals(getTab())){
                JsonArray datalist = data.getArray("programsList");
                if (datalist == null) {
                    return new InfoItemsPage<>(collector, null);
                }
                for(int i = 0; i< datalist.size(); i++){
                    if (datalist.getObject(i) != null) {
                        collector.commit(new NiconicoLiveHistoryInfoItemExtractor(datalist.getObject(i)));
                    }
                }
                final int currentPage = parseIntParam(page.getUrl(), "offset");
                if(datalist.size() == 0 || !data.getBoolean("hasNext") || currentPage < 0){
                    return new InfoItemsPage<>(collector, null);
                }
                String nextPage = page.getUrl().replace("offset=" + currentPage,
                        "offset=" + (currentPage + 10));
                if (ServiceList.NicoNico.getFilterTypes().contains("channels")) {
                    collector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
                }
                return new InfoItemsPage<>(collector, new Page(nextPage));
            }else if(ChannelTabs.ALBUMS.equals(getTab())){
                JsonArray datalist = data.getArray("items");
                if (datalist == null) {
                    return new InfoItemsPage<>(collector, null);
                }
                final String[] nameParts = getUrl() == null ? new String[0]
                        : getUrl().split("&name=");
                String uploaderName = nameParts.length > 1 ? nameParts[1] : "";
                try {
                    uploaderName = java.net.URLDecoder.decode(uploaderName, "UTF-8");
                } catch (final Exception ignored) {
                }
                for(int i = 0; i< datalist.size(); i++){
                    if (datalist.getObject(i) != null) {
                        collector.commit(new NiconicoSeriesInfoItemExtractor(datalist.getObject(i), uploaderName));
                    }
                }
                final int currentPage = parseIntParam(page.getUrl(), "page");
                // pageSize=100 in the tab URL: a short page is the last one
                if(datalist.size() < 100 || currentPage < 0){
                    return new InfoItemsPage<>(collector, null);
                }
                String nextPage = page.getUrl().replace("page=" + currentPage,
                        "page=" + (currentPage + 1));
                if (ServiceList.NicoNico.getFilterTypes().contains("channels")) {
                    collector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
                }
                return new InfoItemsPage<>(collector, new Page(nextPage));
            }else{
                JsonArray datalist = data.getArray("mylists");
                if (datalist != null) {
                    for(int i = 0; i< datalist.size(); i++){
                        if (datalist.getObject(i) != null) {
                            collector.commit(new NiconicoPlaylistInfoItemExtractor(datalist.getObject(i)));
                        }
                    }
                }
                if (ServiceList.NicoNico.getFilterTypes().contains("channels")) {
                    collector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
                }
                return new InfoItemsPage<>(collector, null);
            }
        } catch (JsonParserException e) {
            throw new ParsingException("Could not parse channel tab data", e);
        }
    }
}
