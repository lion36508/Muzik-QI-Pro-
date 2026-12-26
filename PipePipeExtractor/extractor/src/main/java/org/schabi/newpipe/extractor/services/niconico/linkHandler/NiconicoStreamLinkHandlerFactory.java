package org.schabi.newpipe.extractor.services.niconico.linkHandler;

import org.schabi.newpipe.extractor.exceptions.ParsingException;
import org.schabi.newpipe.extractor.linkhandler.LinkHandlerFactory;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.utils.Parser;

import java.util.regex.Pattern;

import edu.umd.cs.findbugs.annotations.NonNull;

public class NiconicoStreamLinkHandlerFactory extends LinkHandlerFactory {
    @NonNull
    @Override
    public String getId(final String url) throws ParsingException {
        if (url == null || url.isEmpty()) {
            throw new ParsingException("Missing stream url");
        }
        if(url.contains("live.nicovideo.jp")){
            return url;
        }
        final String id = Parser.matchGroup(NiconicoService.SMILEVIDEO, url, 2);
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Could not parse stream id from url");
        }
        return id.split(Pattern.quote("?"))[0];
    }

    @Override
    public String getUrl(final String id) throws ParsingException {
        if (id == null || id.isEmpty()) {
            throw new ParsingException("Missing stream id");
        }
        if(id.contains("live.nicovideo.jp")){
            return id;
        }
        return NiconicoService.WATCH_URL + id;
    }

    @Override
    public boolean onAcceptUrl(final String url) throws ParsingException {
        try {
            getId(url);
            return true;
        } catch (final ParsingException e) {
            return false;
        }
    }
}
