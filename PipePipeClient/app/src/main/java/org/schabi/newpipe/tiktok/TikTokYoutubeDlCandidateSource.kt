package org.schabi.newpipe.tiktok

import android.content.Context
import android.util.Log
import androidx.preference.PreferenceManager
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import java.util.Locale

/**
 * Initializes the bundled yt-dlp/Python runtime once, on an IO dispatcher.
 * No app-managed VPN, proxy, browser, cookie harvesting, or scraper code is used.
 */
internal object TikTokYoutubeDlRuntime {
    private val mutex = Mutex()

    @Volatile
    private var initialized = false

    suspend fun ensureInitialized(context: Context) {
        if (initialized) return
        mutex.withLock {
            if (!initialized) {
                withContext(Dispatchers.IO) {
                    YoutubeDL.getInstance().init(context.applicationContext)
                }
                initialized = true
            }
        }
    }
}

/**
 * Uses yt-dlp's built-in flat-playlist mode for public creator profile URLs.
 * The URL list can be overridden through the qplay_tiktok_public_creator_urls
 * preference (one URL per line); otherwise a small public starter list is used.
 */
class TikTokYoutubeDlCandidateSource(
    context: Context
) : TikTokCandidateSource {
    private val appContext = context.applicationContext

    override suspend fun loadCandidates(): List<TikTokVideoCandidate> =
        withContext(Dispatchers.IO) {
            TikTokYoutubeDlRuntime.ensureInitialized(appContext)
            readFeedUrls().flatMap { feedUrl ->
                runCatching {
                    val request = YoutubeDLRequest(feedUrl)
                        .addOption("--flat-playlist")
                        .addOption("--dump-single-json")
                        .addOption("--skip-download")
                        .addOption("--no-warnings")
                        .addOption("--no-progress")
                        .addOption("--playlist-end", MAX_PER_CREATOR)

                    val output = YoutubeDL.getInstance().execute(request).out
                    parseFlatPlaylist(output, feedUrl)
                }.onFailure { failure ->
                    Log.w(TAG, "Unable to load public TikTok creator feed: $feedUrl", failure)
                }.getOrDefault(emptyList())
            }.distinctBy { it.id }.take(MAX_TOTAL_ITEMS)
        }

    private fun readFeedUrls(): List<String> {
        val preferences = PreferenceManager.getDefaultSharedPreferences(appContext)
        val configured = preferences.getString(PUBLIC_FEEDS_PREF, null)
            ?.lineSequence()
            ?.map(String::trim)
            ?.filter(String::isNotBlank)
            ?.filter(::isPublicCreatorUrl)
            ?.distinct()
            ?.take(MAX_CREATORS)
            ?.toList()
            .orEmpty()

        return (configured.ifEmpty { DEFAULT_PUBLIC_CREATOR_FEEDS })
            .filter(::isPublicCreatorUrl)
            .take(MAX_CREATORS)
    }

    private fun isPublicCreatorUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val path = uri.path.orEmpty()
        return uri.scheme.equals("https", ignoreCase = true) &&
            (host == "tiktok.com" || host == "www.tiktok.com") &&
            CREATOR_PATH.matches(path)
    }

    private fun parseFlatPlaylist(
        output: String,
        sourceUrl: String
    ): List<TikTokVideoCandidate> {
        val playlist = JSONObject(output)
        val entries = playlist.optJSONArray("entries") ?: return emptyList()
        val fallbackCreator = sourceUrl.substringAfter("/@").substringBefore('/').ifBlank { "TikTok" }

        return buildList {
            for (index in 0 until entries.length()) {
                val entry = entries.optJSONObject(index) ?: continue
                val id = entry.optString("id").trim()
                val canonicalUrl = entry.optString("webpage_url")
                    .ifBlank { entry.optString("original_url") }
                    .ifBlank { entry.optString("url") }
                    .trim()
                val title = entry.optString("title").trim().ifBlank { "TikTok video" }
                val thumbnail = entry.optString("thumbnail").takeIf(String::isNotBlank)
                    ?: entry.optJSONArray("thumbnails")
                        ?.optJSONObject(0)
                        ?.optString("url")
                        ?.takeIf(String::isNotBlank)
                if (id.isBlank() || !isTikTokVideoUrl(canonicalUrl)) continue

                val duration = entry.optDouble("duration", Double.NaN)
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?.toInt()
                // Keep the Shorts feed short-form; unknown durations are retained.
                if (duration != null && duration > MAX_SHORT_SECONDS) continue

                add(
                    TikTokVideoCandidate(
                        id = id,
                        canonicalUrl = canonicalUrl,
                        title = title,
                        creator = entry.optString("uploader")
                            .ifBlank { entry.optString("channel") }
                            .ifBlank { fallbackCreator },
                        thumbnailUrl = thumbnail,
                        durationSeconds = duration
                    )
                )
                if (size >= MAX_TOTAL_ITEMS) break
            }
        }
    }

    private fun isTikTokVideoUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            (host == "tiktok.com" || host == "www.tiktok.com") &&
            uri.path.orEmpty().contains("/video/")
    }

    private companion object {
        const val TAG = "TikTokYtDlpFeed"
        const val PUBLIC_FEEDS_PREF = "qplay_tiktok_public_creator_urls"
        const val MAX_CREATORS = 3
        const val MAX_PER_CREATOR = "5"
        const val MAX_TOTAL_ITEMS = 12
        const val MAX_SHORT_SECONDS = 180
        val CREATOR_PATH = Regex("""/@[A-Za-z0-9._-]+/?""")
        val DEFAULT_PUBLIC_CREATOR_FEEDS = listOf(
            "https://www.tiktok.com/@tiktok",
            "https://www.tiktok.com/@nasa",
            "https://www.tiktok.com/@natgeo"
        )
    }
}

/**
 * Resolves one already-listed public TikTok video through yt-dlp's built-in
 * extractor, then returns the direct HTTPS URL and yt-dlp-provided headers.
 */
class YoutubeDlTikTokStreamResolver(
    context: Context
) : TikTokStreamResolver {
    private val appContext = context.applicationContext

    override suspend fun resolve(candidate: TikTokVideoCandidate): TikTokResolvedStream? =
        withContext(Dispatchers.IO) {
            TikTokYoutubeDlRuntime.ensureInitialized(appContext)

            val request = YoutubeDLRequest(candidate.canonicalUrl)
                .addOption("--no-playlist")
                .addOption("--no-warnings")
                .addOption("-f", "best[ext=mp4]/best")

            val info = YoutubeDL.getInstance().getInfo(request)
            val directUrl = info.url?.takeIf(::isHttpsUrl) ?: return@withContext null
            TikTokResolvedStream(
                mediaUri = URI(directUrl),
                requestHeaders = info.httpHeaders.orEmpty()
            )
        }

    private fun isHttpsUrl(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
    }
}
