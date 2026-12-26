package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import java.io.IOException;

import javax.annotation.Nonnull;

public class NiconicoTrendExtractor extends KioskExtractor<StreamInfoItem> {
    private JsonArray data;
    private Document document;

    public NiconicoTrendExtractor(final StreamingService streamingService,
                                  final ListLinkHandler linkHandler, final String kioskId) {
        super(streamingService, linkHandler, kioskId);
    }

    @Override
    public void onFetchPage(final @Nonnull Downloader downloader)
            throws IOException, ExtractionException {
        switch (getId() == null ? "" : getId()){
            case "Recommended Lives":
                try {
                    final Response response = downloader.get(getUrl(), getExtractorLocalization());
                    NiconicoServiceParsingHelper.throwIfBlocked(response);
                    final JsonObject recommendData = JsonParser.object()
                            .from(response.responseBody()).getObject("data");
                    data = recommendData == null ? null : recommendData.getArray("values");
                    if (data == null) {
                        throw new ParsingException("Could not parse recommended lives");
                    }
                    return ;
                } catch (JsonParserException e) {
                    throw new ParsingException("Could not parse recommended lives", e);
                }
            case "Trending":
            default: {
                final Response response = getDownloader().get(
                        NiconicoService.DAILY_TREND_URL, getExtractorLocalization());
                NiconicoServiceParsingHelper.throwIfBlocked(response);
                document = Jsoup.parse(response.responseBody());
                return;
            }
            case "Top Lives": {
                final Response response = downloader.get(getUrl(), getExtractorLocalization());
                NiconicoServiceParsingHelper.throwIfBlocked(response);
                document = Jsoup.parse(response.responseBody());
            }
        }
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage()
            throws IOException, ExtractionException {
        final StreamInfoItemsCollector collector = new StreamInfoItemsCollector(getServiceId());
        switch (getId() == null ? "" : getId()){
            case "Recommended Lives":
                if (data == null) {
                    throw new ParsingException("Could not parse recommended lives");
                }
                for(int i = 0; i< data.size(); i++){
                    if (data.getObject(i) != null) {
                        collector.commit(new NiconicoLiveRecommendVideoExtractor(data.getObject(i), null,  null));
                    }
                }
                break;
            case "Trending":
            default:
                if (document == null) {
                    throw new ParsingException("Could not parse trending page");
                }
                final Element data = document.select("meta[name=server-response]").first();
                if (data == null) {
                    throw new ParsingException("Could not find server-response meta tag");
                }
                String escapedContent = data.attr("content");

                // Properly unescape HTML entities
                String unescapedContent = Parser.unescapeEntities(escapedContent, false);
                try {
                    final JsonObject rankingData = JsonParser.object()
                            .from(unescapedContent).getObject("data");
                    final JsonObject rankingResponse = rankingData == null ? null
                            : rankingData.getObject("response");
                    final JsonObject teiban = rankingResponse == null ? null
                            : rankingResponse.getObject("$getTeibanRanking");
                    final JsonObject teibanData = teiban == null ? null : teiban.getObject("data");
                    final JsonArray dataJson = teibanData == null ? null
                            : teibanData.getArray("items");
                    if (dataJson == null) {
                        throw new ParsingException("Could not parse trending page");
                    }
                    for(int i = 0; i< dataJson.size(); i++) {
                        if (dataJson.getObject(i) != null) {
                            collector.commit(new NiconicoSeriesContentItemExtractor(dataJson.getObject(i)));
                        }
                    }
                } catch (final ParsingException e) {
                    throw e;
                } catch (Exception e) {
                    throw new ParsingException("Could not parse trending page", e);
                }

                break;
            case "Top Lives":
                if (document == null) {
                    throw new ParsingException("Could not find live ranking data");
                }
                final Element embeddedData = document.selectFirst("script#embedded-data");
                if (embeddedData == null) {
                    throw new ParsingException("Could not find live ranking data");
                }
                try {
                    final JsonObject ranking = JsonParser.object()
                            .from(embeddedData.attr("data-props"))
                            .getObject("ranking");
                    if (ranking == null) {
                        throw new ParsingException("Could not parse live ranking data");
                    }
                    collectRankingPrograms(collector, ranking.getArray("officialAndChannelPrograms"));
                    collectRankingPrograms(collector, ranking.getArray("userPrograms"));
                } catch (final JsonParserException e) {
                    throw new ParsingException("Could not parse live ranking data", e);
                }
                break;
        }
        if (ServiceList.NicoNico.getFilterTypes().contains("recommendations")) {
            collector.applyBlocking(ServiceList.NicoNico.getFilterConfig());
        }
        return new InfoItemsPage<>(collector, null);
    }

    private void collectRankingPrograms(final StreamInfoItemsCollector collector,
                                        final JsonArray programs) {
        if (programs == null) {
            return;
        }
        for (final Object entry : programs) {
            if (entry instanceof JsonObject) {
                final JsonObject program = ((JsonObject) entry).getObject("value");
                if (program != null) {
                    collector.commit(new NiconicoLiveSearchInfoItemExtractor(program));
                }
            }
        }
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(final Page page)
            throws IOException, ExtractionException {
        return InfoItemsPage.emptyPage();
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        return getId();
    }
}
