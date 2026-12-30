package org.schabi.newpipe

import android.content.Context
import androidx.preference.PreferenceManager
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import java.util.Locale

/**
 * QPlay's own Like/Dislike for Shorts — purely local, never sent to
 * YouTube/TikTok/etc. (no login, no platform API).
 *
 * Storage follows the [QPlaySourceSettings] pattern: default
 * SharedPreferences, one JSON array per list (org.json, no new
 * dependency). A liked entry keeps everything the Library "Liked" list
 * needs to render and reopen the video: platform (service id), url,
 * title, thumbnail, uploader and stream type. Dislikes keep the same
 * fields so the feed can both block that exact video forever and learn
 * a mild platform/uploader preference.
 *
 * Like and Dislike are mutually exclusive: liking removes a dislike of
 * the same video and vice versa. Both lists are newest-first and capped.
 */
data class QPlayLikedVideo(
    val serviceId: Int,
    val url: String,
    val title: String,
    val thumbnailUrl: String?,
    val uploaderName: String,
    val streamType: String,
    val savedAtMs: Long
) {
    /** Stable per-platform key, same shape as QPlayShortsMix.key. */
    val key: String get() = "$serviceId:$url"

    fun toStreamInfoItem(): StreamInfoItem {
        val type = runCatching { StreamType.valueOf(streamType) }
            .getOrDefault(StreamType.VIDEO_STREAM)
        return StreamInfoItem(serviceId, url, title, type).apply {
            thumbnailUrl = this@QPlayLikedVideo.thumbnailUrl
            uploaderName = this@QPlayLikedVideo.uploaderName
            setShortFormContent(true)
        }
    }
}

/**
 * Feed-preference snapshot derived from likes/dislikes.
 *
 * - [dislikedKeys]: exact videos that must never enter the feed again.
 * - [platformScores]: likes minus dislikes per platform; orders the
 *   "others" rotation in the assembler (liked platforms earlier,
 *   disliked platforms later). The fixed 4 TikTok : 3 YouTube : 3
 *   others bucket weights are unchanged.
 * - [uploaderScores]: likes minus dislikes per "serviceId:uploader";
 *   items from liked uploaders are prioritised inside their platform
 *   pool, items from disliked uploaders sink inside it.
 */
data class QPlayShortsPreference(
    val dislikedKeys: Set<String>,
    val platformScores: Map<Int, Int>,
    val uploaderScores: Map<String, Int>
) {
    companion object {
        val EMPTY = QPlayShortsPreference(emptySet(), emptyMap(), emptyMap())

        fun uploaderKey(serviceId: Int, uploaderName: String?): String =
            "$serviceId:${uploaderName.orEmpty().trim().lowercase(Locale.ROOT)}"
    }
}

object QPlayLikesStore {
    private const val LIKES_KEY = "qplay_liked_videos_v1"
    private const val DISLIKES_KEY = "qplay_disliked_videos_v1"
    private const val MAX_LIKES = 500
    private const val MAX_DISLIKES = 1000

    // Parsed-list cache: rail buttons query per composed page, so avoid
    // re-parsing JSON on every recomposition. Writes refresh the cache.
    @Volatile private var likesCache: List<QPlayLikedVideo>? = null
    @Volatile private var dislikesCache: List<QPlayLikedVideo>? = null

    private fun prefs(context: Context) =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    private fun entryOf(item: StreamInfoItem): QPlayLikedVideo = QPlayLikedVideo(
        serviceId = item.serviceId,
        url = item.url,
        title = item.name.orEmpty(),
        thumbnailUrl = item.thumbnailUrl,
        uploaderName = item.uploaderName.orEmpty(),
        streamType = item.streamType?.name ?: StreamType.VIDEO_STREAM.name,
        savedAtMs = System.currentTimeMillis()
    )

    @Synchronized
    fun liked(context: Context): List<QPlayLikedVideo> {
        likesCache?.let { return it }
        return read(context, LIKES_KEY).also { likesCache = it }
    }

    @Synchronized
    fun disliked(context: Context): List<QPlayLikedVideo> {
        dislikesCache?.let { return it }
        return read(context, DISLIKES_KEY).also { dislikesCache = it }
    }

    fun isLiked(context: Context, item: StreamInfoItem): Boolean =
        liked(context).any { it.key == QPlayShortsMix.key(item) }

    fun isDisliked(context: Context, item: StreamInfoItem): Boolean =
        disliked(context).any { it.key == QPlayShortsMix.key(item) }

    fun dislikedKeys(context: Context): Set<String> =
        disliked(context).map { it.key }.toSet()

    /** Toggles Like; returns the new liked state. Liking clears a dislike. */
    @Synchronized
    fun toggleLike(context: Context, item: StreamInfoItem): Boolean {
        val key = QPlayShortsMix.key(item)
        val current = liked(context)
        return if (current.any { it.key == key }) {
            write(context, LIKES_KEY, current.filterNot { it.key == key })
                .also { likesCache = it }
            false
        } else {
            write(context, LIKES_KEY, (listOf(entryOf(item)) + current).take(MAX_LIKES))
                .also { likesCache = it }
            val dislikes = disliked(context)
            if (dislikes.any { it.key == key }) {
                write(context, DISLIKES_KEY, dislikes.filterNot { it.key == key })
                    .also { dislikesCache = it }
            }
            true
        }
    }

    /** Toggles Dislike; returns the new disliked state. Disliking clears a like. */
    @Synchronized
    fun toggleDislike(context: Context, item: StreamInfoItem): Boolean {
        val key = QPlayShortsMix.key(item)
        val current = disliked(context)
        return if (current.any { it.key == key }) {
            write(context, DISLIKES_KEY, current.filterNot { it.key == key })
                .also { dislikesCache = it }
            false
        } else {
            write(context, DISLIKES_KEY, (listOf(entryOf(item)) + current).take(MAX_DISLIKES))
                .also { dislikesCache = it }
            val likes = liked(context)
            if (likes.any { it.key == key }) {
                write(context, LIKES_KEY, likes.filterNot { it.key == key })
                    .also { likesCache = it }
            }
            true
        }
    }

    /** Removes a like by key (Library "Liked" list). */
    @Synchronized
    fun removeLike(context: Context, key: String) {
        write(context, LIKES_KEY, liked(context).filterNot { it.key == key })
            .also { likesCache = it }
    }

    fun preference(context: Context): QPlayShortsPreference {
        val likes = liked(context)
        val dislikes = disliked(context)
        if (likes.isEmpty() && dislikes.isEmpty()) return QPlayShortsPreference.EMPTY
        val platformScores = mutableMapOf<Int, Int>()
        val uploaderScores = mutableMapOf<String, Int>()
        fun add(entry: QPlayLikedVideo, delta: Int) {
            platformScores[entry.serviceId] =
                (platformScores[entry.serviceId] ?: 0) + delta
            if (entry.uploaderName.isNotBlank()) {
                val uploaderKey =
                    QPlayShortsPreference.uploaderKey(entry.serviceId, entry.uploaderName)
                uploaderScores[uploaderKey] = (uploaderScores[uploaderKey] ?: 0) + delta
            }
        }
        likes.forEach { add(it, +1) }
        dislikes.forEach { add(it, -1) }
        return QPlayShortsPreference(
            dislikedKeys = dislikes.map { it.key }.toSet(),
            platformScores = platformScores,
            uploaderScores = uploaderScores
        )
    }

    private fun read(context: Context, prefKey: String): List<QPlayLikedVideo> {
        val raw = prefs(context).getString(prefKey, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { index ->
                val obj = array.getJSONObject(index)
                QPlayLikedVideo(
                    serviceId = obj.getInt("serviceId"),
                    url = obj.getString("url"),
                    title = obj.optString("title"),
                    thumbnailUrl = obj.optString("thumbnailUrl").takeIf { it.isNotBlank() },
                    uploaderName = obj.optString("uploaderName"),
                    streamType = obj.optString("streamType", StreamType.VIDEO_STREAM.name),
                    savedAtMs = obj.optLong("savedAtMs", 0L)
                )
            }.filter { it.url.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    /** Persists [entries] and returns them (for cache refresh). */
    private fun write(
        context: Context,
        prefKey: String,
        entries: List<QPlayLikedVideo>
    ): List<QPlayLikedVideo> {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject()
                    .put("serviceId", entry.serviceId)
                    .put("url", entry.url)
                    .put("title", entry.title)
                    .put("thumbnailUrl", entry.thumbnailUrl ?: "")
                    .put("uploaderName", entry.uploaderName)
                    .put("streamType", entry.streamType)
                    .put("savedAtMs", entry.savedAtMs)
            )
        }
        prefs(context).edit().putString(prefKey, array.toString()).apply()
        return entries
    }
}
