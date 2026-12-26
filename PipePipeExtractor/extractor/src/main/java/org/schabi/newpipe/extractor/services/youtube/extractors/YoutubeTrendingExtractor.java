package org.schabi.newpipe.extractor.services.youtube.extractors;

/*
 * Created by Christian Schabesberger on 12.08.17.
 *
 * Copyright (C) Christian Schabesberger 2018 <chris.schabesberger@mailbox.org>
 * YoutubeTrendingExtractor.java is part of NewPipe.
 *
 * NewPipe is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * NewPipe is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with NewPipe.  If not, see <http://www.gnu.org/licenses/>.
 */

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonWriter;

import org.schabi.newpipe.extractor.Page;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.kiosk.KioskExtractor;
import org.schabi.newpipe.extractor.linkhandler.ListLinkHandler;
import org.schabi.newpipe.extractor.localization.TimeAgoParser;
import org.schabi.newpipe.extractor.stream.StreamInfoItem;
import org.schabi.newpipe.extractor.stream.StreamInfoItemsCollector;

import java.io.IOException;
import java.util.Objects;

import javax.annotation.Nonnull;

import static org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getJsonPostResponse;
import static org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getTextAtKey;
import static org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.prepareDesktopJsonBuilder;
import static org.schabi.newpipe.extractor.utils.Utils.UTF_8;
import static org.schabi.newpipe.extractor.utils.Utils.isNullOrEmpty;

public class YoutubeTrendingExtractor extends KioskExtractor<StreamInfoItem> {
    private JsonObject initialData;

    public YoutubeTrendingExtractor(final StreamingService service,
                                    final ListLinkHandler linkHandler,
                                    final String kioskId) {
        super(service, linkHandler, kioskId);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader)
            throws IOException, ExtractionException {
        // @formatter:off
        final byte[] body = JsonWriter.string(prepareDesktopJsonBuilder(getExtractorLocalization(),
                        getExtractorContentCountry())
                .value("browseId", "UC4R8DWoMoI7CAwX8_LjQHig")
                .done())
                .getBytes(UTF_8);
        // @formatter:on

        initialData = getJsonPostResponse("browse", body, getExtractorLocalization());
    }

    @Override
    public InfoItemsPage<StreamInfoItem> getPage(final Page page) {
        return InfoItemsPage.emptyPage();
    }

    @Nonnull
    @Override
    public String getName() throws ParsingException {
        final JsonObject header = initialData == null ? null : initialData.getObject("header");
        String name = null;
        if (header == null) {
            return "Unknown";
        } else if (header.has("feedTabbedHeaderRenderer")) {
            name = getTextAtKey(header.getObject("feedTabbedHeaderRenderer"), "title");
        } else if (header.has("c4TabbedHeaderRenderer")) {
            name = getTextAtKey(header.getObject("c4TabbedHeaderRenderer"), "title");
        } else if (header.has("carouselHeaderRenderer")) {
            final JsonObject carousel = header.getObject("carouselHeaderRenderer");
            final JsonArray carouselContents = carousel == null ? null
                    : carousel.getArray("contents");
            final JsonObject topic = carouselContents == null || carouselContents.isEmpty()
                    || !(carouselContents.get(0) instanceof JsonObject) ? null
                    : ((JsonObject) carouselContents.get(0))
                            .getObject("topicChannelDetailsRenderer");
            final JsonObject title = topic == null ? null : topic.getObject("title");
            name = title == null ? null : title.getString("simpleText");
        }

        if (isNullOrEmpty(name)) {
            name = "Unknown";
        }
        return name;
    }

    @Nonnull
    @Override
    public InfoItemsPage<StreamInfoItem> getInitialPage() throws ParsingException {
        final StreamInfoItemsCollector collector = new StreamInfoItemsCollector(getServiceId());
        final TimeAgoParser timeAgoParser = getTimeAgoParser();
        final JsonObject tabContent = getTrendingTabRenderer().getObject("content");
        if (tabContent == null) {
            throw new ParsingException("Could not get trending page");
        }

        if (tabContent.has("richGridRenderer")
                && tabContent.getObject("richGridRenderer") != null
                && tabContent.getObject("richGridRenderer").getArray("contents") != null) {
            tabContent.getObject("richGridRenderer")
                    .getArray("contents")
                    .stream()
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    // Filter Trending shorts and Recently trending sections
                    .filter(content -> content.has("richItemRenderer"))
                    .map(content -> {
                        final JsonObject richItem = content.getObject("richItemRenderer");
                        final JsonObject richContent = richItem == null ? null
                                : richItem.getObject("content");
                        return richContent == null ? null
                                : richContent.getObject("videoRenderer");
                    })
                    .filter(Objects::nonNull)
                    .forEachOrdered(videoRenderer -> collector.commit(
                            new YoutubeStreamInfoItemExtractor(videoRenderer, timeAgoParser)));
        } else if (tabContent.has("sectionListRenderer")
                && tabContent.getObject("sectionListRenderer") != null
                && tabContent.getObject("sectionListRenderer").getArray("contents") != null) {
            tabContent.getObject("sectionListRenderer")
                    .getArray("contents")
                    .stream()
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .flatMap(content -> {
                        final JsonObject section = content.getObject("itemSectionRenderer");
                        final JsonArray sectionContents = section == null ? null
                                : section.getArray("contents");
                        return sectionContents == null
                                ? java.util.stream.Stream.empty() : sectionContents.stream();
                    })
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .map(content -> content.getObject("shelfRenderer"))
                    .filter(Objects::nonNull)
                    // Filter Trending shorts and Recently trending sections which have a title,
                    // contrary to normal trends
                    .filter(shelfRenderer -> !shelfRenderer.has("title"))
                    .flatMap(shelfRenderer -> {
                        final JsonObject shelfContent = shelfRenderer.getObject("content");
                        final JsonObject expanded = shelfContent == null ? null
                                : shelfContent.getObject("expandedShelfContentsRenderer");
                        final JsonArray items = expanded == null ? null
                                : expanded.getArray("items");
                        return items == null ? java.util.stream.Stream.empty() : items.stream();
                    })
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .map(item -> item.getObject("videoRenderer"))
                    .filter(Objects::nonNull)
                    .forEachOrdered(videoRenderer -> collector.commit(
                            new YoutubeStreamInfoItemExtractor(videoRenderer, timeAgoParser)));
        }
        // try 1
        if (collector.getItems().isEmpty()
                && tabContent.getObject("sectionListRenderer") != null
                && tabContent.getObject("sectionListRenderer").getArray("contents") != null) {
            tabContent.getObject("sectionListRenderer")
                    .getArray("contents")
                    .stream()
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .flatMap(content -> {
                        final JsonObject section = content.getObject("itemSectionRenderer");
                        final JsonArray sectionContents = section == null ? null
                                : section.getArray("contents");
                        return sectionContents == null
                                ? java.util.stream.Stream.empty() : sectionContents.stream();
                    })
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .map(content -> content.getObject("shelfRenderer"))
                    .filter(Objects::nonNull)
                    .flatMap(shelfRenderer -> {
                        final JsonObject shelfContent = shelfRenderer.getObject("content");
                        final JsonObject horizontal = shelfContent == null ? null
                                : shelfContent.getObject("horizontalListRenderer");
                        final JsonArray items = horizontal == null ? null
                                : horizontal.getArray("items");
                        return items == null ? java.util.stream.Stream.empty() : items.stream();
                    })
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .map(item -> item.getObject("gridVideoRenderer"))
                    .filter(Objects::nonNull)
                    .forEachOrdered(videoRenderer -> collector.commit(
                            new YoutubeStreamInfoItemExtractor(videoRenderer, timeAgoParser)));
        }
        // try 2
        if (collector.getItems().isEmpty()
                && tabContent.getObject("richGridRenderer") != null
                && tabContent.getObject("richGridRenderer").getArray("contents") != null) {
            tabContent.getObject("richGridRenderer")
                    .getArray("contents")
                    .stream()
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    // Filter Trending shorts and Recently trending sections
                    .filter(content -> content.has("richSectionRenderer"))
                    .map(content -> {
                        final JsonObject richSection = content.getObject("richSectionRenderer");
                        final JsonObject sectionContent = richSection == null ? null
                                : richSection.getObject("content");
                        return sectionContent == null ? null
                                : sectionContent.getObject("richShelfRenderer");
                    })
                    .filter(Objects::nonNull)
                    .flatMap(richShelfRenderer -> {
                        final JsonArray shelfContents = richShelfRenderer.getArray("contents");
                        return shelfContents == null
                                ? java.util.stream.Stream.empty() : shelfContents.stream();
                    })
                    .filter(JsonObject.class::isInstance)
                    .map(JsonObject.class::cast)
                    .filter(content -> content.has("richItemRenderer"))
                    .map(content -> {
                        final JsonObject richItem = content.getObject("richItemRenderer");
                        final JsonObject richContent = richItem == null ? null
                                : richItem.getObject("content");
                        return richContent == null ? null
                                : richContent.getObject("videoRenderer");
                    })
                    .filter(Objects::nonNull)
                    .forEachOrdered(videoRenderer -> collector.commit(
                            new YoutubeStreamInfoItemExtractor(videoRenderer, timeAgoParser)));
        }
        if (collector.getItems().isEmpty()) {
            throw new ParsingException("Could not get trending page");
        }

        if (ServiceList.YouTube.getFilterTypes().contains("recommendations")) {
            collector.applyBlocking(ServiceList.YouTube.getFilterConfig());
        }
        return new InfoItemsPage<>(collector, null);
    }

    private JsonObject getTrendingTabRenderer() throws ParsingException {
        final JsonObject contents = initialData == null ? null
                : initialData.getObject("contents");
        final JsonObject browse = contents == null ? null
                : contents.getObject("twoColumnBrowseResultsRenderer");
        final JsonArray tabs = browse == null ? null : browse.getArray("tabs");
        if (tabs == null) {
            throw new ParsingException("Could not get \"Now\" trending tab");
        }
        return tabs
                .stream()
                .filter(JsonObject.class::isInstance)
                .map(JsonObject.class::cast)
                .map(tab -> tab.getObject("tabRenderer"))
                .filter(Objects::nonNull)
                .filter(tabRenderer -> tabRenderer.getBoolean("selected"))
                // There should be at most one tab selected
                .findFirst()
                .orElseThrow(() -> new ParsingException("Could not get \"Now\" trending tab"));
    }
}
