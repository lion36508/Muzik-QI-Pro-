package org.schabi.newpipe

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reads the repository's moving latest-build release tag. The endpoint deliberately targets
 * the tag rather than /releases/latest because CI test builds are prereleases.
 */
object GitHubLatestBuildChecker {
    data class LatestBuild(
        val tag: String,
        val releasePage: String,
        val apkName: String,
        val apkDownloadUrl: String,
        val apkSizeBytes: Long,
        val publishedAt: String
    )

    fun fetch(): LatestBuild {
        val connection = URL(
            "https://api.github.com/repos/lion36508/Muzik-QI-Pro-/releases/tags/latest-build"
        ).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        connection.setRequestProperty("User-Agent", "Muzik-QI-Pro-Android")

        try {
            val responseCode = connection.responseCode
            val stream = if (responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (responseCode !in 200..299) {
                throw IOException(
                    when (responseCode) {
                        404 -> "The latest-build release is not available yet."
                        403, 429 -> "GitHub temporarily limited update checks. Try again later."
                        else -> "GitHub update check failed (HTTP $responseCode)."
                    }
                )
            }

            val release = JSONObject(body)
            val assets = release.optJSONArray("assets")
                ?: throw IOException("GitHub returned a release without APK assets.")
            var apkName = ""
            var apkUrl = ""
            var apkSize = 0L
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkName = name
                    apkUrl = asset.optString("browser_download_url")
                    apkSize = asset.optLong("size", 0L)
                    if (apkUrl.isNotBlank()) break
                }
            }
            if (apkUrl.isBlank()) {
                throw IOException("The latest-build release does not contain a direct APK asset.")
            }

            return LatestBuild(
                tag = release.optString("tag_name", "latest-build"),
                releasePage = release.optString(
                    "html_url",
                    "https://github.com/lion36508/Muzik-QI-Pro-/releases/tag/latest-build"
                ),
                apkName = apkName,
                apkDownloadUrl = apkUrl,
                apkSizeBytes = apkSize,
                publishedAt = release.optString("published_at")
            )
        } finally {
            connection.disconnect()
        }
    }
}
