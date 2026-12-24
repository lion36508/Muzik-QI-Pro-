package org.schabi.newpipe.player;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

/**
 * Compatibility bridge for old player-queue shortcuts and notification actions.
 * Player controls and queue navigation are rendered by MuzikMainActivity.
 */
public final class PlayQueueActivity extends AppCompatActivity {
    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        startActivity(new Intent(this, org.schabi.newpipe.MuzikMainActivity.class)
                .putExtra(org.schabi.newpipe.MuzikMainActivity.EXTRA_OPEN_PLAYER, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
