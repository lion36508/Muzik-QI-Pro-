package org.schabi.newpipe.extractor.services.bilibili.extractors;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;
import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.services.bilibili.utils;
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.GET_SUGGESTION_URL;
import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.WWW_REFERER;
import static org.schabi.newpipe.extractor.services.bilibili.BilibiliService.getHeaders;

public class BilibiliSuggestionExtractor extends SuggestionExtractor {
    public BilibiliSuggestionExtractor(StreamingService service) {
        super(service);
    }

    @Override
    public List<String> suggestionList(String query) throws IOException, ExtractionException {
        List<String> resultList = new ArrayList<>();
        if (query == null || query.isEmpty()) {
            return resultList;
        }
        // Encode: a raw query with spaces/&/# broke the request or injected params.
        final String response = utils.getRiskCheckedBody(NewPipe.getDownloader().get(
                GET_SUGGESTION_URL + utils.formatParamWithPercentSpace(query),
                getHeaders(WWW_REFERER)));
        try {
            final JsonObject result = JsonParser.object().from(response).getObject("result");
            final JsonArray tags = result == null ? null : result.getArray("tag");
            if (tags == null) {
                return resultList;
            }
            for (int i = 0; i < tags.size(); i++) {
                final JsonObject tag = tags.getObject(i);
                final String value = tag == null ? null : tag.getString("value");
                if (value != null) {
                    resultList.add(value);
                }
            }
        } catch (JsonParserException e) {
            throw new ExtractionException("Could not parse Bilibili suggestions", e);
        }
        return resultList;
    }
}
