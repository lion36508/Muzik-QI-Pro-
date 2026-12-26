package org.schabi.newpipe.extractor.services.niconico.extractors;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.downloader.Response;
import org.schabi.newpipe.extractor.services.niconico.NiconicoService;
import org.schabi.newpipe.extractor.services.niconico.NiconicoServiceParsingHelper;
import org.schabi.newpipe.extractor.suggestion.SuggestionExtractor;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import static org.schabi.newpipe.extractor.utils.Utils.UTF_8;

import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

public class NiconicoSuggestionExtractor extends SuggestionExtractor {
    public NiconicoSuggestionExtractor(final StreamingService service) {
        super(service);
    }

    @Override
    public List<String> suggestionList(final String query)
            throws IOException, ExtractionException {
        final List<String> suggestions = new ArrayList<>();
        if (query == null || query.isEmpty()) {
            return suggestions;
        }
        final String encoded = URLEncoder.encode(query, UTF_8);
        final Response rawResponse = NewPipe.getDownloader()
                .get(NiconicoService.SUGGESTION_URL + encoded);
        NiconicoServiceParsingHelper.throwIfBlocked(rawResponse);
        try {
            final JsonArray jsonArray = JsonParser.object()
                    .from(rawResponse.responseBody()).getArray("candidates");
            if (jsonArray == null) {
                return suggestions;
            }
            for (int i = 0; i < jsonArray.size(); i++) {
                final String suggestion = jsonArray.getString(i);
                if (suggestion != null && !suggestion.isEmpty()) {
                    suggestions.add(suggestion);
                }
            }
        } catch (final JsonParserException e) {
            throw new ExtractionException("could not parse search suggestions.", e);
        }

        return suggestions;
    }
}
