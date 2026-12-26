package org.schabi.newpipe.vpn

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * On-device storage for the imported WireGuard profile and VPN preferences.
 *
 * The profile (including the private key) is encrypted with AES-256-GCM
 * under a key generated inside the Android Keystore, so the key material
 * never leaves secure hardware/TEE where available and the SharedPreferences
 * file only ever holds ciphertext. No new dependency is needed for this.
 * If the Keystore key is invalidated (e.g. lock-screen reset on some OEMs),
 * [loadProfile] returns null and the user simply re-imports the config.
 *
 * Defaults per the design doc: VPN off, mode download-only, fail-closed.
 */
class VpnProfileRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---- profile (encrypted) ----

    fun saveProfile(profile: WireGuardProfile) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(profileToJson(profile).toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_PROFILE_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(KEY_PROFILE_DATA, Base64.encodeToString(ciphertext, Base64.NO_WRAP))
            .apply()
    }

    fun loadProfile(): WireGuardProfile? {
        val iv = prefs.getString(KEY_PROFILE_IV, null) ?: return null
        val data = prefs.getString(KEY_PROFILE_DATA, null) ?: return null
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(GCM_TAG_BITS, Base64.decode(iv, Base64.NO_WRAP))
            )
            val plain = cipher.doFinal(Base64.decode(data, Base64.NO_WRAP))
            profileFromJson(JSONObject(String(plain, Charsets.UTF_8)))
        } catch (failure: Exception) {
            // Key invalidated or data corrupted: treat as "no profile" and
            // let the user re-import. Never surface key material in errors.
            null
        }
    }

    fun hasProfile(): Boolean = prefs.contains(KEY_PROFILE_DATA)

    fun clearProfile() {
        prefs.edit()
            .remove(KEY_PROFILE_IV)
            .remove(KEY_PROFILE_DATA)
            .putBoolean(KEY_ENABLED, false)
            .apply()
    }

    // ---- preferences (not secret) ----

    /** User's on/off intent. Default OFF: first enable is always manual,
     *  after the consent screen and the Android system dialog. */
    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    var mode: VpnMode
        get() = VpnMode.fromStored(prefs.getString(KEY_MODE, null))
        set(value) = prefs.edit().putString(KEY_MODE, value.name).apply()

    /** Default true: if the tunnel drops, traffic stops rather than
     *  silently falling back to the direct connection. */
    var failClosed: Boolean
        get() = prefs.getBoolean(KEY_FAIL_CLOSED, true)
        set(value) = prefs.edit().putBoolean(KEY_FAIL_CLOSED, value).apply()

    var consentAccepted: Boolean
        get() = prefs.getBoolean(KEY_CONSENT, false)
        set(value) = prefs.edit().putBoolean(KEY_CONSENT, value).apply()

    // ---- Keystore ----

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    // ---- JSON (inside the encrypted blob only) ----

    private fun profileToJson(profile: WireGuardProfile): String = JSONObject().apply {
        put("name", profile.name)
        put("privateKey", profile.privateKey)
        put("addresses", JSONArray(profile.addresses))
        put("dnsServers", JSONArray(profile.dnsServers))
        put("mtu", profile.mtu)
        put("peerPublicKey", profile.peerPublicKey)
        profile.presharedKey?.let { put("presharedKey", it) }
        put("endpoint", profile.endpoint)
        put("allowedIps", JSONArray(profile.allowedIps))
        put("persistentKeepalive", profile.persistentKeepalive)
    }.toString()

    private fun profileFromJson(json: JSONObject): WireGuardProfile {
        fun stringList(key: String): List<String> {
            val array = json.optJSONArray(key) ?: return emptyList()
            return List(array.length()) { array.optString(it) }.filter { it.isNotEmpty() }
        }
        return WireGuardProfile(
            name = json.optString("name", "My WireGuard server"),
            privateKey = json.getString("privateKey"),
            addresses = stringList("addresses"),
            dnsServers = stringList("dnsServers"),
            mtu = json.optInt("mtu", WireGuardProfile.DEFAULT_MTU),
            peerPublicKey = json.getString("peerPublicKey"),
            presharedKey = json.optString("presharedKey").takeIf { it.isNotEmpty() },
            endpoint = json.getString("endpoint"),
            allowedIps = stringList("allowedIps").ifEmpty { listOf("0.0.0.0/0", "::/0") },
            persistentKeepalive = json.optInt("persistentKeepalive", 0)
        )
    }

    companion object {
        private const val PREFS_NAME = "qplay_vpn"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "qplay_vpn_profile_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val KEY_PROFILE_IV = "profile_iv"
        private const val KEY_PROFILE_DATA = "profile_data"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_MODE = "mode"
        private const val KEY_FAIL_CLOSED = "fail_closed"
        private const val KEY_CONSENT = "consent_accepted"
    }
}
