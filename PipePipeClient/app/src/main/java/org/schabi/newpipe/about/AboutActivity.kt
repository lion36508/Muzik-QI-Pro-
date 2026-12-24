package org.schabi.newpipe.about

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import org.schabi.newpipe.MuzikMainActivity

/**
 * Compatibility bridge for old About and Privacy links.
 * The About, Privacy and licence pages are rendered by Muzik's Compose shell.
 */
class AboutActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_OPEN_PRIVACY = "com.muzikqi.pro.about.OPEN_PRIVACY"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val section = if (intent.getBooleanExtra(EXTRA_OPEN_PRIVACY, false)) "privacy" else "about"
        startActivity(
            Intent(this, MuzikMainActivity::class.java)
                .putExtra(MuzikMainActivity.EXTRA_SETTINGS_SECTION, section)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }
}
