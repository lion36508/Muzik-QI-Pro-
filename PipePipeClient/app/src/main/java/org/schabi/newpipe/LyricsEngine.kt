package org.schabi.newpipe

import org.json.JSONArray
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class SyncedLyricLine(
    val timestampMs: Long,
    val text: String
)

object LyricsEngine {
    fun fetch(trackName: String, artistName: String, durationMs: Long): List<SyncedLyricLine> {
        val track = trackName.trim()
        if (track.isBlank()) return emptyList()
        val query = listOf(track, artistName.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val connection = URL("https://lrclib.net/api/search?q=$encoded")
            .openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 7_000
        connection.readTimeout = 7_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "Muzik-QI-Pro-Android/1.0")

        try {
            val code = connection.responseCode
            if (code !in 200..299) {
                if (code == 404 || code == 204) return emptyList()
                throw IOException("LRCLIB returned HTTP $code")
            }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val results = JSONArray(body)
            val normalizedTrack = track.lowercase(Locale.ROOT)
            val candidates = (0 until results.length()).mapNotNull { index ->
                results.optJSONObject(index)
            }.filter { !it.isNull("syncedLyrics") && it.optString("syncedLyrics").isNotBlank() }

            val best = candidates.firstOrNull {
                it.optString("trackName").trim().equals(track, ignoreCase = true)
            } ?: candidates.firstOrNull {
                it.optString("trackName").trim().lowercase(Locale.ROOT).contains(normalizedTrack)
            } ?: candidates.firstOrNull()
                ?: return emptyList()

            val rawLyrics = best.optString("syncedLyrics")
            val lines = rawLyrics.lineSequence().mapNotNull { rawLine ->
                val match = TIMESTAMP_REGEX.find(rawLine) ?: return@mapNotNull null
                val minutes = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val seconds = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                val fraction = match.groupValues[3].padEnd(3, '0').take(3)
                    .toLongOrNull() ?: 0L
                val timestamp = (minutes * 60L + seconds) * 1000L + fraction
                val text = match.groupValues[4].trim()
                if (text.isBlank()) null else SyncedLyricLine(timestamp, text)
            }.distinctBy { it.timestampMs to it.text }
                .sortedBy { it.timestampMs }
                .toList()

            return if (durationMs > 0L) {
                lines.filter { it.timestampMs <= durationMs + 5_000L }
            } else {
                lines
            }
        } finally {
            connection.disconnect()
        }
    }

    private val TIMESTAMP_REGEX =
        Regex("^\\[(\\d{1,2}):(\\d{2})(?:[.:](\\d{1,3}))?\\](.*)$")
}
