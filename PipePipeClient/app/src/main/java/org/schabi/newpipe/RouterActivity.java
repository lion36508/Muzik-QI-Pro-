package org.schabi.newpipe;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;

import androidx.appcompat.app.AppCompatActivity;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.ServiceList;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.util.Constants;
import org.schabi.newpipe.util.urlfinder.UrlFinder;

/**
 * Receives Android share intents and deep links, then forwards them to Muzik's
 * app-owned Compose navigation. No upstream chooser or provider UI is shown.
 */
public class RouterActivity extends AppCompatActivity {
    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Intent source = getIntent();
        final String sharedText = source == null ? null : source.getStringExtra(Intent.EXTRA_TEXT);
        String url = source != null && source.getData() != null
                ? source.getData().toString()
                : UrlFinder.firstUrlFromInput(sharedText == null ? "" : sharedText);

        final int defaultServiceId = source == null
                ? ServiceList.YouTube.getServiceId()
                : source.getIntExtra(Constants.KEY_SERVICE_ID, ServiceList.YouTube.getServiceId());

        final Intent destination;
        if (!TextUtils.isEmpty(url)) {
            if (QPlayTikTokShorts.isTikTokUrl(url)) {
                // TikTok videos use the official embedded player in the Shorts feed.
                destination = new Intent(this, MuzikMainActivity.class)
                        .putExtra(MuzikMainActivity.EXTRA_TIKTOK_SHORT_URL, url);
            } else {
                int serviceId = defaultServiceId;
                try {
                    serviceId = NewPipe.getServiceByUrl(url).getServiceId();
                } catch (final ExtractionException ignored) {
                    // The Compose detail screen reports unsupported links in the app's own UI.
                }

                destination = new Intent(this, MuzikMainActivity.class)
                        .putExtra(MuzikMainActivity.EXTRA_OPEN_URL, url)
                        .putExtra(MuzikMainActivity.EXTRA_SERVICE_ID, serviceId)
                        .putExtra(MuzikMainActivity.EXTRA_AUTO_PLAY, false);
            }
        } else {
            destination = new Intent(this, MuzikMainActivity.class)
                    .putExtra(MuzikMainActivity.EXTRA_SEARCH_QUERY, sharedText == null ? "" : sharedText)
                    .putExtra(MuzikMainActivity.EXTRA_SERVICE_ID, defaultServiceId);
        }

        destination.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(destination);
        finish();
    }
}
