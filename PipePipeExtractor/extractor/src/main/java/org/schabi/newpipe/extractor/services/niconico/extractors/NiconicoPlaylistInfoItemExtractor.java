package org.schabi.newpipe.extractor.services.niconico.extractors;

import com.grack.nanojson.JsonObject;

import org.apache.commons.lang3.StringUtils;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItemExtractor;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;

import javax.annotation.Nullable;

public class NiconicoPlaylistInfoItemExtractor implements PlaylistInfoItemExtractor {
    private final JsonObject itemObject;

    public NiconicoPlaylistInfoItemExtractor(JsonObject itemObject) {
        this.itemObject = itemObject;
    }

    @Override
    public String getName() throws ParsingException {
        return StringUtils.defaultIfEmpty(itemObject.getString("name"), itemObject.getString("title"));
    }

    @Override
    public String getUrl() throws ParsingException {
        final JsonObject owner = itemObject == null ? null : itemObject.getObject("owner");
        return String.format("https://www.nicovideo.jp/user/%s/mylist/%s",
                owner == null ? "" : owner.getString("id", ""),
                itemObject == null ? 0 : itemObject.getLong("id"));
    }

    @Override
    public String getThumbnailUrl() throws ParsingException {
        return itemObject.getString("thumbnailUrl");
    }

    @Override
    public String getUploaderName() throws ParsingException {
        final JsonObject owner = itemObject == null ? null : itemObject.getObject("owner");
        return owner == null ? "" : owner.getString("name", "");
    }

    @Nullable
    @Override
    public String getUploaderId() {
        final JsonObject owner = itemObject == null ? null : itemObject.getObject("owner");
        return owner == null ? null : owner.getString("id");
    }

    @Nullable
    @Override
    public String getUploaderUrl() {
        final JsonObject owner = itemObject == null ? null : itemObject.getObject("owner");
        final String id = owner == null ? "" : owner.getString("id", "");
        return id.isEmpty() ? null : NiconicoService.USER_URL + id;
    }

    @Override
    public long getStreamCount() throws ParsingException {
        // if itemsCount not exists then use videoCount
        return Math.max(itemObject.getLong("itemsCount"), itemObject.getLong("videoCount"));
    }
}
