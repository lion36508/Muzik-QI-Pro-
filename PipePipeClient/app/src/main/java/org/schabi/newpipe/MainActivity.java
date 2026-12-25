package org.schabi.newpipe;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import org.schabi.newpipe.util.Constants;

/**
 * Compatibility entry point for links and notifications created by older app versions.
 * All user-visible navigation is owned by MuzikMainActivity.
 */
public class MainActivity extends AppCompatActivity {
    public static final String EXTRA_MUZIK_DESTINATION =
            "com.muzikqi.pro.extra.MAIN_DESTINATION";

    @SuppressWarnings("ConstantConditions")
    public static final boolean DEBUG = !BuildConfig.BUILD_TYPE.equals("release");

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Intent source = getIntent();
        final Intent destination = new Intent(this, MuzikMainActivity.class);
        if (source != null) {
            if (source.hasExtra(Constants.KEY_URL)) {
                destination.putExtra(MuzikMainActivity.EXTRA_OPEN_URL,
                        source.getStringExtra(Constants.KEY_URL));
            }
            if (source.hasExtra(Constants.KEY_OPEN_SEARCH)) {
                destination.putExtra(MuzikMainActivity.EXTRA_SEARCH_QUERY,
                        source.getStringExtra(Constants.KEY_SEARCH_STRING));
                destination.putExtra(MuzikMainActivity.EXTRA_SERVICE_ID,
                        source.getIntExtra(Constants.KEY_SERVICE_ID, 0));
            }

            if (source.hasExtra(EXTRA_MUZIK_DESTINATION)) {
                final String section = source.getStringExtra(EXTRA_MUZIK_DESTINATION);
                if ("subscriptions".equals(section) || "history".equals(section)
                        || "bookmarks".equals(section) || "downloads".equals(section)
                        || "feed".equals(section)) {
                    destination.putExtra(MuzikMainActivity.EXTRA_LIBRARY_SECTION, section);
                } else if ("player".equals(section)) {
                    destination.putExtra(MuzikMainActivity.EXTRA_OPEN_PLAYER, true);
                } else if ("settings".equals(section)) {
                    destination.putExtra(MuzikMainActivity.EXTRA_OPEN_SETTINGS, true);
                } else if ("about".equals(section) || "privacy".equals(section)) {
                    destination.putExtra(MuzikMainActivity.EXTRA_SETTINGS_SECTION, section);
                }
            }
        }

        destination.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(destination);
        finish();
    }
}
