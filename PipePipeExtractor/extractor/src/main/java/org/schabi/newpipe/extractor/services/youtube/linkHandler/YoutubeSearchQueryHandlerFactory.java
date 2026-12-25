package org.schabi.newpipe.extractor.services.youtube.linkHandler;

import org.schabi.newpipe.extractor.search.filter.Filter;
import org.schabi.newpipe.extractor.search.filter.FilterItem;
import org.schabi.newpipe.extractor.services.youtube.search.filter.YoutubeFilters;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandlerFactory;
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler;

import javax.annotation.Nonnull;

import java.util.Collections;
import java.util.List;

public final class YoutubeSearchQueryHandlerFactory extends SearchQueryHandlerFactory {

    public static final String ALL = "all";
    public static final String VIDEOS = "videos";
    public static final String CHANNELS = "channels";
    public static final String PLAYLISTS = "playlists";

    public static final String MUSIC_SONGS = "music_songs";
    public static final String MUSIC_VIDEOS = "music_videos";
    public static final String MUSIC_ALBUMS = "music_albums";
    public static final String MUSIC_PLAYLISTS = "music_playlists";
    public static final String MUSIC_ARTISTS = "music_artists";

    private final YoutubeFilters searchFilters = new YoutubeFilters();

    private static YoutubeSearchQueryHandlerFactory instance = null;

    /**
     * Singleton to get the same objects of filters during search.
     *
     * The content filter holds a variable search parameter: (filter.getParams())
     *
     * @return
     */
    @Nonnull
    public static synchronized YoutubeSearchQueryHandlerFactory getInstance() {
        if (instance == null) {
            instance = new YoutubeSearchQueryHandlerFactory();
        }
        return instance;
    }

    /**
     * Plain YouTube searches must carry the default "All" filter in their handler.
     * This keeps the downstream request and any consumer of the handler from seeing
     * an empty contentFilters list.
     */
    @Override
    public SearchQueryHandler fromQuery(final String query) throws ParsingException {
        return fromQuery(query,
                Collections.singletonList(searchFilters.getDefaultContentFilterItem()), null);
    }

    /**
     * Normalizes a handler created by older callers or URL-based code paths. YouTube
     * requires an explicit content filter even when the intended category is "All".
     */
    public SearchQueryHandler ensureDefaultContentFilter(final SearchQueryHandler query) {
        if (query == null) {
            throw new IllegalArgumentException("Search query must not be null.");
        }
        if (query.getContentFilters() != null && !query.getContentFilters().isEmpty()) {
            return query;
        }
        try {
            return fromQuery(query.getSearchString());
        } catch (final ParsingException e) {
            throw new IllegalArgumentException("Could not attach YouTube's default All search filter.", e);
        }
    }

    @Override
    public synchronized String getUrl(final String searchString,
                         @Nonnull final List<FilterItem> selectedContentFilter,
                         final List<FilterItem> selectedSortFilter) throws ParsingException {
        searchFilters.setSelectedContentFilter(selectedContentFilter);
        searchFilters.setSelectedSortFilter(selectedSortFilter);
        return searchFilters.evaluateSelectedFilters(searchString);
    }

    @Override
    public Filter getAvailableContentFilter() {
        return searchFilters.getContentFilters();
    }

    @Override
    public Filter getAvailableSortFilter() {
        return searchFilters.getSortFilters();
    }

    @Override
    public Filter getContentFilterSortFilterVariant(final int contentFilterId) {
        return searchFilters.getContentFilterSortFilterVariant(contentFilterId);
    }

    @Override
    public FilterItem getFilterItem(final int filterId) {
        return searchFilters.getFilterItem(filterId);
    }
}
