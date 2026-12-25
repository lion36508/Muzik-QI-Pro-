package org.schabi.newpipe.util

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import org.schabi.newpipe.App
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.plugin.PluginLogin
import org.schabi.newpipe.extractor.plugin.PluginManifest
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.plugin.AndroidPluginPreferences
import org.schabi.newpipe.plugin.PluginManager

/**
 * Holds optional provider cookies as ordinary HTTP request headers.
 *
 * Interactive sign-in and automatic session rotation are disabled. The application does not
 * construct hidden browser runtimes; users can still clear saved cookies or enter plugin tokens.
 */
object LoginSessions {
    class Account(
        val name: String,
        val prefs: SharedPreferences,
        val cookiesKey: String,
        val refreshUrl: String,
        val cookieUrl: String,
        val loginCookie: String,
        val webUrls: List<String>,
        val checkYoutubeAttestation: Boolean = false,
        val onExpired: (Context) -> Unit = {},
    ) {
        val stored: String? get() = prefs.getString(cookiesKey, null)
        fun isLoggedIn() = !stored.isNullOrEmpty()
        fun hasLoginCookies(header: String?): Boolean = if (checkYoutubeAttestation) {
            YoutubeParsingHelper.hasAuthenticationCookies(header)
        } else {
            header?.split(';')?.any { it.trim().startsWith("$loginCookie=") } == true
        }
        val missesKey get() = "misses_$name/$cookiesKey"
    }

    private fun defaultPrefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context)

    @JvmStatic
    fun youtube(context: Context) = Account(
        "YouTube", defaultPrefs(context), context.getString(R.string.youtube_cookies_key),
        "https://www.youtube.com/", "https://www.youtube.com/", "LOGIN_INFO",
        listOf("https://www.youtube.com/", "https://music.youtube.com/",
            "https://m.youtube.com/", "https://accounts.google.com/", "https://www.google.com/"),
        checkYoutubeAttestation = true,
    ) { ctx -> App.reconcileYoutubePlayerClient(ctx) }

    @JvmStatic
    fun bilibili(context: Context) = Account(
        "BiliBili", defaultPrefs(context), context.getString(R.string.bilibili_cookies_key),
        "https://www.bilibili.com/", "https://www.bilibili.com/", "SESSDATA",
        listOf("https://www.bilibili.com/", "https://passport.bilibili.com/"),
    )

    @JvmStatic
    fun niconico(context: Context) = Account(
        "NicoNico", defaultPrefs(context), context.getString(R.string.niconico_cookies_key),
        "https://www.nicovideo.jp/", "https://www.nicovideo.jp/", "user_session",
        listOf("https://www.nicovideo.jp/", "https://account.nicovideo.jp/"),
    )

    fun plugin(context: Context, manifest: PluginManifest): Account? {
        val login = manifest.login ?: return null
        if (login.type != PluginLogin.Type.COOKIE) return null
        val url = requireNotNull(login.url)
        val cookie = requireNotNull(login.cookie)
        return Account(
            manifest.name,
            context.getSharedPreferences(
                AndroidPluginPreferences.fileName(manifest.pluginId), Context.MODE_PRIVATE
            ),
            login.key, url, url, cookie, listOf(url),
        )
    }

    private fun all(context: Context): List<Account> =
        listOf(youtube(context), bilibili(context), niconico(context)) +
            PluginManager.getLoadedManifests().mapNotNull { plugin(context, it) }

    @JvmStatic
    fun onLogout(context: Context, account: Account) {
        state(context).edit { remove(account.missesKey) }
    }

    @JvmStatic
    fun logoutAll(context: Context) {
        state(context).edit { clear() }
        all(context).forEach { account ->
            account.prefs.edit { putString(account.cookiesKey, "") }
        }
        ServiceHelper.initServices(context)
        InfoCache.getInstance().clearCache()
        App.reconcileYoutubePlayerClient(context)
    }

    /** Session refresh is intentionally disabled in browser-free mode. */
    @JvmStatic
    fun scheduleRefresh(context: Context) = Unit

    private fun state(context: Context) =
        context.getSharedPreferences("login_sessions", Context.MODE_PRIVATE)
}
