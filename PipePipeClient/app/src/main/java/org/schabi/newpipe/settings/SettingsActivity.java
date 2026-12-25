package org.schabi.newpipe.settings;

import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.appcompat.app.AppCompatActivity;

import org.schabi.newpipe.extractor.ServiceList;

/**
 * Compatibility bridge for preferences and settings shortcuts from older app versions.
 * Settings UI is implemented by MuzikMainActivity.
 */
public class SettingsActivity extends AppCompatActivity {
    public static final String EXTRA_CONTENT_FILTER = "content_filter";
    public static final String EXTRA_PLUGINS = "plugins";
    public static final String EXTRA_EXOPLAYER = "exoplayer";
    public static final String EXTRA_SETTINGS_SCREEN = "com.muzikqi.pro.settings.SCREEN";
    public static final String EXTRA_ACCOUNT_SERVICE_ID = "account_service_id";

    /** Keep account-action routing available to the shared error resolver. */
    public static boolean hasAccountSettings(final int serviceId) {
        return serviceId == ServiceList.YouTube.getServiceId()
                || serviceId == ServiceList.BiliBili.getServiceId()
                || serviceId == ServiceList.NicoNico.getServiceId();
    }

    // Legacy preference fragments are retained for engine compatibility but the app shell
    // redirects settings to Compose before any of these screens can be displayed.
    public void setMenuSearchItem(final MenuItem item) {
        // Intentionally no legacy toolbar UI.
    }

    public void setSearchActive(final boolean active) {
        // Search is owned by MuzikMainActivity.
    }

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Intent source = getIntent();
        final Intent destination = new Intent(this, org.schabi.newpipe.MuzikMainActivity.class);
        final String screen = source.getStringExtra(EXTRA_SETTINGS_SCREEN);
        if (screen != null) {
            final String section = switch (screen) {
                case "playback", "gestures", "exoplayer" -> "playback";
                case "appearance", "theme" -> "appearance";
                case "downloads", "storage" -> "downloads";
                case "content", "filters", "account" -> "search";
                default -> "about";
            };
            destination.putExtra(org.schabi.newpipe.MuzikMainActivity.EXTRA_SETTINGS_SECTION, section);
        } else if (source.getBooleanExtra(EXTRA_CONTENT_FILTER, false)
                || source.hasExtra(EXTRA_ACCOUNT_SERVICE_ID)) {
            destination.putExtra(org.schabi.newpipe.MuzikMainActivity.EXTRA_SETTINGS_SECTION, "search");
        } else if (source.getBooleanExtra(EXTRA_EXOPLAYER, false)) {
            destination.putExtra(org.schabi.newpipe.MuzikMainActivity.EXTRA_SETTINGS_SECTION, "playback");
        } else {
            destination.putExtra(org.schabi.newpipe.MuzikMainActivity.EXTRA_OPEN_SETTINGS, true);
        }

        destination.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(destination);
        finish();
    }
}
