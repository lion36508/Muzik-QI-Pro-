package org.schabi.newpipe.extractor.services.youtube.extractors;

import static org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.DISABLE_PRETTY_PRINT_PARAMETER;
import static org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.YOUTUBEI_V1_URL;
import static org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getJsonPostResponse;
import static org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.getTextFromObject;
import static org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper.prepareDesktopJsonBuilder;
import static org.schabi.newpipe.extractor.utils.Utils.UTF_8;
import static org.schabi.newpipe.extractor.utils.Utils.isNullOrEmpty;

import org.schabi.newpipe.extractor.*;
import org.schabi.newpipe.extractor.services.youtube.search.filter.YoutubeFilters;
import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonBuilder;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonWriter;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;
import org.schabi.newpipe.extractor.localization.Localization;
import org.schabi.newpipe.extractor.localization.TimeAgoParser;
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper;
import org.schabi.newpipe.extractor.utils.JsonUtils;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;

public class YoutubeSearchExtractor extends YoutubeBaseSearchExtractor {
    private JsonObject initialData;

    public YoutubeSearchExtractor(final StreamingService service,
                                  final SearchQueryHandler linkHandler) {
        super(service, linkHandler);
    }

    @Override
    public void onFetchPage(@Nonnull final Downloader downloader) throws IOException,
            ExtractionException {
        final String query = super.getSearchString();
        final Localization localization = getExtractorLocalization();

        // Get the search parameter for the request
        final YoutubeFilters.YoutubeContentFilterItem contentFilterItem =
                getSelectedContentFilterItem();
        final String params = contentFilterItem.getParams();

        final JsonBuilder<JsonObject> jsonBody = prepareDesktopJsonBuilder(localization,
                getExtractorContentCountry())
                .value("query", query);
        if (!isNullOrEmpty(params)) {
            jsonBody.value("params", params);
        }

        final byte[] body = JsonWriter.string(jsonBody.done()).getBytes(UTF_8);

        initialData = getJsonPostResponse("search", body, localization);
    }

    @Nonnull
    @Override
    public String getUrl() throws ParsingException {
        return super.getUrl() + "&gl=" + getExtractorContentCountry().getCountryCode();
    }

    /**
     * The {@code sectionListRenderer.contents} array, or {@code null} when YouTube
     * returned an error/empty/changed-shape response without it. Callers must not
     * assume the full contents chain exists: nanojson getters return null for
     * missing keys, so the old chained dereferences threw NPE/IndexOutOfBounds
     * instead of a recoverable empty result or {@link ParsingException}.
     */
    private JsonArray getSearchSections() {
        if (initialData == null) {
            return null;
        }
        final JsonObject contents = initialData.getObject("contents");
        final JsonObject twoColumn = contents == null ? null
                : contents.getObject("twoColumnSearchResultsRenderer");
        final JsonObject primary = twoColumn == null ? null
                : twoColumn.getObject("primaryContents");
        final JsonObject sectionList = primary == null ? null
                : primary.getObject("sectionListRenderer");
        return sectionList == null ? null : sectionList.getArray("contents");
    }

    /** First {@code itemSectionRenderer.contents} entry, or {@code null} if absent. */
    private JsonObject getFirstSearchItem() {
        final JsonArray sections = getSearchSections();
        if (sections == null || sections.isEmpty()
                || !(sections.get(0) instanceof JsonObject)) {
            return null;
        }
        final JsonObject itemSectionRenderer =
                ((JsonObject) sections.get(0)).getObject("itemSectionRenderer");
        final JsonArray contents = itemSectionRenderer == null ? null
                : itemSectionRenderer.getArray("contents");
        if (contents == null || contents.isEmpty()
                || !(contents.get(0) instanceof JsonObject)) {
            return null;
        }
        return (JsonObject) contents.get(0);
    }

    @Nonnull
    @Override
    public String getSearchSuggestion() throws ParsingException {
        final JsonObject firstItem = getFirstSearchItem();
        if (firstItem == null) {
            return "";
        }
        final JsonObject didYouMeanRenderer = firstItem.getObject("didYouMeanRenderer");
        final JsonObject showingResultsForRenderer =
                firstItem.getObject("showingResultsForRenderer");

        if (!isNullOrEmpty(didYouMeanRenderer)) {
            return JsonUtils.getString(didYouMeanRenderer,
                    "correctedQueryEndpoint.searchEndpoint.query");
        } else if (!isNullOrEmpty(showingResultsForRenderer)) {
            final String suggestion =
                    getTextFromObject(showingResultsForRenderer.getObject("correctedQuery"));
            return suggestion == null ? "" : suggestion;
        } else {
            return "";
        }
    }

    @Override
    public boolean isCorrectedSearch() {
        final JsonObject firstItem = getFirstSearchItem();
        return firstItem != null
                && !isNullOrEmpty(firstItem.getObject("showingResultsForRenderer"));
    }

    @Nonnull
    @Override
    public List<MetaInfo> getMetaInfo() throws ParsingException {
        final JsonArray sections = getSearchSections();
        // Meta info is optional decoration; its absence must not fail the search.
        return sections == null ? Collections.emptyList()
                : YoutubeParsingHelper.getMetaInfo(sections);
    }

    @Nonnull
    @Override
    public InfoItemsPage<InfoItem> getInitialPageInternal() throws IOException, ExtractionException {
        final MultiInfoItemsCollector collector = new MultiInfoItemsCollector(getServiceId());

        final JsonArray sections = getSearchSections();
        if (sections == null) {
            throw new ParsingException(
                    "YouTube search response did not contain any result sections");
        }

        Page nextPage = null;

        for (final Object section : sections) {
            if (!(section instanceof JsonObject)) {
                continue;
            }
            if (((JsonObject) section).has("itemSectionRenderer")) {
                final JsonObject itemSectionRenderer = ((JsonObject) section)
                        .getObject("itemSectionRenderer");

                if (itemSectionRenderer != null) {
                    collectStreamsFrom(collector, itemSectionRenderer.getArray("contents"));
                }
            } else if (((JsonObject) section).has("continuationItemRenderer")) {
                nextPage = getNextPageFrom(((JsonObject) section)
                        .getObject("continuationItemRenderer"));
            }
        }
        return new InfoItemsPage<>(collector, nextPage);
    }

    @Override
    public InfoItemsPage<InfoItem> getPageInternal(final Page page) throws IOException,
            ExtractionException {
        if (page == null || isNullOrEmpty(page.getUrl())) {
            throw new IllegalArgumentException("Page doesn't contain an URL");
        }

        final Localization localization = getExtractorLocalization();
        final MultiInfoItemsCollector collector = new MultiInfoItemsCollector(getServiceId());

        // @formatter:off
        final byte[] json = JsonWriter.string(prepareDesktopJsonBuilder(localization,
                getExtractorContentCountry())
                .value("continuation", page.getId())
                .done())
                .getBytes(UTF_8);
        // @formatter:on

        // Use the same client headers as the initial request, otherwise YouTube rejects the
        // continuation request with a 400 Precondition check failed response.
        final JsonObject ajaxJson = getJsonPostResponse("search", json, localization);

        final JsonArray commands = ajaxJson == null ? null
                : ajaxJson.getArray("onResponseReceivedCommands");
        final JsonObject appendAction = commands == null || commands.isEmpty()
                || !(commands.get(0) instanceof JsonObject) ? null
                : ((JsonObject) commands.get(0)).getObject("appendContinuationItemsAction");
        final JsonArray continuationItems = appendAction == null ? null
                : appendAction.getArray("continuationItems");
        if (continuationItems == null || continuationItems.isEmpty()) {
            throw new ParsingException(
                    "YouTube search continuation response did not contain any items");
        }

        // Do not assume [0] is the item section and [1] the continuation: the last
        // page has no continuation item, and shelves can add extra entries. The old
        // fixed indexes threw IndexOutOfBounds on exactly those pages.
        Page nextPage = null;
        for (final Object continuationItem : continuationItems) {
            if (!(continuationItem instanceof JsonObject)) {
                continue;
            }
            final JsonObject item = (JsonObject) continuationItem;
            if (item.has("itemSectionRenderer")) {
                final JsonObject itemSectionRenderer = item.getObject("itemSectionRenderer");
                if (itemSectionRenderer != null) {
                    collectStreamsFrom(collector, itemSectionRenderer.getArray("contents"));
                }
            } else if (item.has("continuationItemRenderer")) {
                nextPage = getNextPageFrom(item.getObject("continuationItemRenderer"));
            }
        }
        return new InfoItemsPage<>(collector, nextPage);
    }

    private void collectStreamsFrom(final MultiInfoItemsCollector collector,
                                    final JsonArray contents) throws ParsingException {
        if (contents == null) {
            return;
        }
        final TimeAgoParser timeAgoParser = getTimeAgoParser();

        for (final Object content : contents) {
            if (!(content instanceof JsonObject)) {
                continue;
            }
            final JsonObject item = (JsonObject) content;
            if (item.has("videoRenderer")) {
                collector.commit(new YoutubeStreamInfoItemExtractor(item
                        .getObject("videoRenderer"), timeAgoParser));
            } else if (item.has("channelRenderer")) {
                collector.commit(new YoutubeChannelInfoItemExtractor(item
                        .getObject("channelRenderer")));
            } else if (item.has("playlistRenderer")) {
                collector.commit(new YoutubePlaylistInfoItemExtractor(item
                        .getObject("playlistRenderer")));
            } else if (item.has("lockupViewModel")) {
                final JsonObject lockupViewModel = item.getObject("lockupViewModel");
                final String contentType = lockupViewModel == null ? null
                        : lockupViewModel.getString("contentType");
                if ("LOCKUP_CONTENT_TYPE_PLAYLIST".equals(contentType)
                        || "LOCKUP_CONTENT_TYPE_PODCAST".equals(contentType)) {
                    collector.commit(
                            new YoutubeMixOrPlaylistLockupInfoItemExtractor(lockupViewModel));
                } else if ("LOCKUP_CONTENT_TYPE_VIDEO".equals(contentType)) {
                    collector.commit(new YoutubeLockupStreamInfoItemExtractor(
                            lockupViewModel, timeAgoParser));
                }
            } else if (item.has("shortsLockupViewModel")) {
                collector.commit(new YoutubeShortsInfoItemExtractor(
                        item.getObject("shortsLockupViewModel")) {
                    @Override
                    public String getUploaderName() {
                        return "YouTube Shorts";
                    }
                });
            } else if (item.has("gridShelfViewModel")) {
                final JsonObject gridShelf = item.getObject("gridShelfViewModel");
                final JsonArray shelfContents = gridShelf == null ? null
                        : gridShelf.getArray("contents");
                if (shelfContents != null) {
                    collectStreamsFrom(collector, shelfContents);
                }
            }
        }
    }

    private Page getNextPageFrom(final JsonObject continuationItemRenderer) throws IOException,
            ExtractionException {
        if (isNullOrEmpty(continuationItemRenderer)) {
            return null;
        }

        final JsonObject endpoint = continuationItemRenderer.getObject("continuationEndpoint");
        final JsonObject command = endpoint == null ? null
                : endpoint.getObject("continuationCommand");
        final String token = command == null ? null : command.getString("token");
        if (isNullOrEmpty(token)) {
            // A continuation renderer without a token is the end of the results,
            // not a page the caller can retry.
            return null;
        }

        final String url = YOUTUBEI_V1_URL + "search?"
                + DISABLE_PRETTY_PRINT_PARAMETER;

        return new Page(url, token);
    }
}
