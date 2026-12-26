package org.schabi.newpipe

import android.content.Context
import androidx.preference.PreferenceManager

/**
 * Per-source on/off switches (Settings > Platforms & connectors).
 *
 * Default: every source ON. Turning a feed/search source off removes it
 * from All Mix, source chips and all-sources search. Turning a link-only
 * source off makes pasted links for it fail with a clear "turned off"
 * message instead of extracting. This is a local user preference only;
 * it never enables a source that is not already built in / installed.
 */
object QPlaySourceSettings {

    private fun key(serviceId: Int): String = "qplay_source_enabled_$serviceId"

    fun isEnabled(context: Context, serviceId: Int): Boolean =
        PreferenceManager.getDefaultSharedPreferences(context)
            .getBoolean(key(serviceId), true)

    fun setEnabled(context: Context, serviceId: Int, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context)
            .edit()
            .putBoolean(key(serviceId), enabled)
            .apply()
    }
}
