package org.schabi.newpipe.download;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Compatibility bridge for old download notifications and shortcuts.
 * The download manager UI is owned by MuzikMainActivity.
 */
public class DownloadActivity extends AppCompatActivity {
    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        startActivity(new Intent(this, org.schabi.newpipe.MuzikMainActivity.class)
                .putExtra(org.schabi.newpipe.MuzikMainActivity.EXTRA_LIBRARY_SECTION, "downloads")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
