package org.schabi.newpipe

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class DeviceMediaHistoryRecord(
    val uri: String,
    val title: String,
    val subtitle: String,
    val durationMs: Long,
    val isVideo: Boolean,
    val playedAtSeconds: Long
) {
    fun toDeviceMediaItem(): DeviceMediaItem = DeviceMediaItem(
        uri = Uri.parse(uri),
        title = title,
        subtitle = subtitle,
        durationMs = durationMs,
        sizeBytes = 0L,
        dateAddedSeconds = playedAtSeconds,
        isVideo = isVideo
    )
}

/**
 * Local-file history is kept separately from extractor StreamHistoryDAO because content://
 * MediaStore URIs are not remote StreamingService URLs and must not be fabricated as such.
 * Remote YouTube/Bilibili plays are recorded by HistoryRecordManager in Room.
 */
object DeviceMediaHistoryStore {
    private const val PREFS = "muzik_device_media_history"
    private const val KEY_ITEMS = "items"
    private const val MAX_ITEMS = 100

    fun record(context: Context, item: DeviceMediaItem) {
        val updated = (listOf(
            DeviceMediaHistoryRecord(
                uri = item.uri.toString(),
                title = item.title,
                subtitle = item.subtitle,
                durationMs = item.durationMs,
                isVideo = item.isVideo,
                playedAtSeconds = System.currentTimeMillis() / 1000L
            )
        ) + read(context).filterNot { it.uri == item.uri.toString() }).take(MAX_ITEMS)

        val json = JSONArray()
        updated.forEach { row ->
            json.put(
                JSONObject().apply {
                    put("uri", row.uri)
                    put("title", row.title)
                    put("subtitle", row.subtitle)
                    put("durationMs", row.durationMs)
                    put("isVideo", row.isVideo)
                    put("playedAt", row.playedAtSeconds)
                }
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, json.toString())
            .apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_ITEMS)
            .apply()
    }

    fun read(context: Context): List<DeviceMediaHistoryRecord> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val json = JSONArray(raw)
            (0 until json.length()).mapNotNull { index ->
                val row = json.optJSONObject(index) ?: return@mapNotNull null
                val uri = row.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                DeviceMediaHistoryRecord(
                    uri = uri,
                    title = row.optString("title", "Local media"),
                    subtitle = row.optString("subtitle", ""),
                    durationMs = row.optLong("durationMs", 0L),
                    isVideo = row.optBoolean("isVideo", false),
                    playedAtSeconds = row.optLong("playedAt", 0L)
                )
            }.sortedByDescending { it.playedAtSeconds }
        }.getOrDefault(emptyList())
    }
}
