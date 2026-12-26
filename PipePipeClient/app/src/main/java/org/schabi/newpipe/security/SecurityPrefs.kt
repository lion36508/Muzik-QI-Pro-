package org.schabi.newpipe.security

import android.content.Context
import androidx.preference.PreferenceManager
import java.security.MessageDigest
import java.util.UUID

/** SharedPreferences wrapper for consent / remote-control state. No DataStore in this repo. */
object SecurityPrefs {
    // v2: re-consent required for the anonymous watched-title/platform stats
    // disclosure (see ConsentScreen section 3). Users who accepted v1 are
    // shown the consent screen again before any of the new reporting runs.
    const val CURRENT_CONSENT_VERSION = 2

    private const val KEY_CONSENT_VERSION = "muzik_security_consent_accepted_version"
    private const val KEY_STATS_SHARING_ENABLED = "muzik_security_stats_sharing_enabled"
    private const val KEY_INSTALL_ID_HASH = "muzik_security_install_id_hash"
    private const val KEY_LAST_VERIFIED_AT = "muzik_security_last_verified_config_at"
    private const val KEY_FIRST_SEEN_AT = "muzik_security_first_seen_at"
    private const val KEY_CACHED_CONFIG = "muzik_security_cached_config_json"
    private const val KEY_CACHED_AT = "muzik_security_cached_config_at"

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    fun consentAcceptedVersion(context: Context): Int =
        prefs(context).getInt(KEY_CONSENT_VERSION, 0)

    fun hasConsent(context: Context): Boolean =
        consentAcceptedVersion(context) >= CURRENT_CONSENT_VERSION

    fun acceptConsent(context: Context) {
        prefs(context).edit().putInt(KEY_CONSENT_VERSION, CURRENT_CONSENT_VERSION).apply()
    }

    /**
     * Anonymous usage-stats opt-out (Settings → Privacy →
     * "Share anonymous usage stats"). Default ON after consent; turning it
     * OFF stops ALL anonymous reporting: presence heartbeat, watched
     * title/platform, download logs and crash-report uploads.
     */
    fun statsSharingEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_STATS_SHARING_ENABLED, true)

    fun setStatsSharingEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_STATS_SHARING_ENABLED, enabled).apply()
    }

    /**
     * Anonymous install id: a random UUID is generated once on-device and only its
     * SHA-256 hash is stored/sent. It is not tied to any name, email, phone or account.
     */
    fun installId(context: Context): String {
        val store = prefs(context)
        store.getString(KEY_INSTALL_ID_HASH, null)?.takeIf { it.isNotBlank() }?.let { return it }
        val hash = sha256Hex(UUID.randomUUID().toString())
        store.edit().putString(KEY_INSTALL_ID_HASH, hash).apply()
        return hash
    }

    fun lastVerifiedConfigAt(context: Context): Long =
        prefs(context).getLong(KEY_LAST_VERIFIED_AT, 0L)

    /** First time the security layer ran; used as the 24h-offline grace reference. */
    fun firstSeenAt(context: Context): Long {
        val store = prefs(context)
        var value = store.getLong(KEY_FIRST_SEEN_AT, 0L)
        if (value <= 0L) {
            value = System.currentTimeMillis() / 1000L
            store.edit().putLong(KEY_FIRST_SEEN_AT, value).apply()
        }
        return value
    }

    fun cachedConfigJson(context: Context): String? =
        prefs(context).getString(KEY_CACHED_CONFIG, null)

    fun cachedConfigAt(context: Context): Long =
        prefs(context).getLong(KEY_CACHED_AT, 0L)

    fun saveVerifiedConfig(context: Context, payloadJson: String, verifiedAtSeconds: Long) {
        prefs(context).edit()
            .putString(KEY_CACHED_CONFIG, payloadJson)
            .putLong(KEY_CACHED_AT, verifiedAtSeconds)
            .putLong(KEY_LAST_VERIFIED_AT, verifiedAtSeconds)
            .apply()
    }

    fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
