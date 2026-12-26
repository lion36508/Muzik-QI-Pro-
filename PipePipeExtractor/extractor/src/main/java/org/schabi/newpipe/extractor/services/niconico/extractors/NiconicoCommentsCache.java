package org.schabi.newpipe.extractor.services.niconico.extractors;

import java.io.IOException;
import java.util.*;

import org.schabi.newpipe.extractor.downloader.Downloader;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.exceptions.ParsingException;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;
import com.grack.nanojson.JsonWriter;

import edu.umd.cs.findbugs.annotations.NonNull;

import static org.schabi.newpipe.extractor.utils.Utils.UTF_8;

public class NiconicoCommentsCache {
    volatile String id;
    volatile JsonObject[] comments;

    public JsonObject[] getComments(@NonNull final JsonObject watch,
                                    final Downloader downloader,
                                    final String lastId) throws ExtractionException {
        if (comments != null && Objects.equals(this.id, lastId)) {
            return comments;
        }
        // NOTE: this.id is only set after a successful fetch below. Setting it
        // up front poisoned the cache: a failed fetch made every retry return
        // the previous video's comments (or null) without refetching.
        final JsonObject comment = watch == null ? null : watch.getObject("comment");
        final JsonObject nvComment = comment == null ? null : comment.getObject("nvComment");
        if (nvComment == null) {
            throw new ParsingException("Missing Niconico comment thread data");
        }
        String url = "https://public.nvcomment.nicovideo.jp/v1/threads";

        final Map<String, List<String>> headers = new HashMap<>();
        headers.put("x-frontend-id", Collections.singletonList("6"));
        final String commentResponse;
        try {
            final Response response = downloader.post(url, headers,
                    JsonWriter.string(nvComment).getBytes(UTF_8));
            NiconicoServiceParsingHelper.throwIfBlocked(response);
            if (response.responseCode() / 100 != 2) {
                throw new ExtractionException("Could not get comments, HTTP "
                        + response.responseCode());
            }
            commentResponse = response.responseBody();
        } catch (IllegalArgumentException | IOException e) {
            throw new ExtractionException(
                    "Could not get comments. Url: "
                            + url
                            + ", Thread: "
                            + JsonWriter.string(nvComment), e);
        }

        try {
            final JsonObject data = JsonParser.object().from(commentResponse).getObject("data");
            final JsonArray threads = data == null ? null : data.getArray("threads");
            if (threads == null) {
                throw new ParsingException("Could not parse comment json data. Response: "
                        + commentResponse);
            }
            final List<JsonObject> commentsList = new ArrayList<>();
            for (int i = 0; i < threads.size(); i++) {
                final JsonObject thread = threads.getObject(i);
                final JsonArray threadComments = thread == null ? null : thread.getArray("comments");
                if (threadComments != null) {
                    for (Object threadComment : threadComments) {
                        if (threadComment instanceof JsonObject) {
                            commentsList.add((JsonObject) threadComment);
                        }
                    }
                }
            }
            Collections.reverse(commentsList);
            final JsonObject[] result = commentsList.toArray(new JsonObject[0]);
            comments = result;
            this.id = lastId;
            return result;
        } catch (final JsonParserException e) {
            throw new ParsingException("Could not parse comment json data. Response: "
                    + commentResponse, e);
        }
    }
}
