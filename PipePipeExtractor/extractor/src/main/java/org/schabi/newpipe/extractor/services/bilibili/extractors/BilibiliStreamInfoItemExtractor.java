package org.schabi.newpipe.extractor.services.bilibili.extractors;

import javax.annotation.Nullable;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.apache.commons.lang3.StringEscapeUtils;
import org.jsoup.nodes.Element;
import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.localization.DateWrapper;
import org.schabi.newpipe.extractor.services.bilibili.linkHandler.BilibiliChannelLinkHandlerFactory;
import org.schabi.newpipe.extractor.services.bilibili.linkHandler.BilibiliStreamLinkHandlerFactory;
import org.schabi.newpipe.extractor.stream.StreamInfoItemExtractor;
import org.schabi.newpipe.extractor.stream.StreamType;

import static org.schabi.newpipe.extractor.services.bilibili.utils.getDurationFromString;

public class BilibiliStreamInfoItemExtractor implements StreamInfoItemExtractor {

    protected final JsonObject item;

    public BilibiliStreamInfoItemExtractor(final JsonObject json) {
        item = json;
    }

    @Override
    public String getName() throws ParsingException {
        final String title = item == null ? null : item.getString("title");
        if (title == null) {
            return "";
        }
        final String unescaped = StringEscapeUtils.unescapeHtml4(
                title.replace("<em class=\"keyword\">", "")
                        .replace("</em>", ""));
        return unescaped == null ? "" : unescaped;
    }

    @Override
    public String getUrl() throws ParsingException {
        final String arcurl = item == null ? null : item.getString("arcurl");
        if (arcurl == null || arcurl.isEmpty()) {
            return "";
        }
        BilibiliStreamLinkHandlerFactory factory = new BilibiliStreamLinkHandlerFactory();
        return factory.getUrl(factory.getId(arcurl));
    }

    @Override
    public String getThumbnailUrl() throws ParsingException {
        final String pic = item == null ? null : item.getString("pic");
        if (pic == null || pic.isEmpty()) {
            return "";
        }
        return pic.startsWith("//") ? "https:" + pic : pic.replace("http:", "https:");
    }

    @Override
    public StreamType getStreamType() throws ParsingException {
        return StreamType.VIDEO_STREAM;
    }

    @Override
    public long getDuration() throws ParsingException {
        return getDurationFromString(item == null ? null : item.getString("duration"));
    }

    @Override
    public long getViewCount() throws ParsingException {
        return item == null ? -1 : item.getLong("play");
    }

    @Nullable
    @Override
    public String getUploaderId() throws ParsingException {
        final long mid = item == null ? -1 : item.getLong("mid", -1);
        return mid > 0 ? String.valueOf(mid) : null;
    }

    @Override
    public String getUploaderName() throws ParsingException {
        return item == null ? "" : item.getString("author");
    }

    @Override
    public String getUploaderUrl() throws ParsingException {
        final long mid = item == null ? -1 : item.getLong("mid", -1);
        return mid > 0 ? BilibiliChannelLinkHandlerFactory.baseUrl + mid : "";
    }

    @Override
    public String getUploaderAvatarUrl() throws ParsingException {
        final String upic = item == null ? null : item.getString("upic");
        if (upic == null || upic.isEmpty()) {
            return "";
        }
        return upic.startsWith("//") ? "https:" + upic : upic.replace("http:", "https:");
    }

    @Override
    public String getTextualUploadDate() throws ParsingException {
        if (item == null) {
            return null;
        }
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date(item.getInt("pubdate") * 1000L));
    }

    @Override
    public DateWrapper getUploadDate() throws ParsingException {
        final String textualDate = getTextualUploadDate();
        if (textualDate == null) {
            return null;
        }
        return new DateWrapper(LocalDateTime.parse(
                textualDate, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).atOffset(ZoneOffset.ofHours(+8)));
    }

}
