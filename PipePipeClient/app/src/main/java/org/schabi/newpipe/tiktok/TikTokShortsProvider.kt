package org.schabi.newpipe.tiktok

import java.net.URI

/**
 * Converts verified metadata candidates to native-playable Shorts.
 *
 * Every failure path returns an empty list. In particular, no item is emitted
 * when the region gate fails, metadata is absent, resolution fails, or the
 * resolver returns a non-HTTPS/invalid media URI.
 */
class TikTokShortsProvider(
    private val availabilityGate: TikTokAvailabilityGate,
    private val candidateSource: TikTokCandidateSource,
    private val streamResolver: TikTokStreamResolver
) {
    suspend fun loadPlayableShorts(): List<TikTokPlayableShort> {
        if (!availabilityGate.evaluate().isAvailable) return emptyList()

        val candidates = runCatching {
            candidateSource.loadCandidates()
        }.getOrDefault(emptyList())

        val emitted = LinkedHashMap<String, TikTokPlayableShort>()
        candidates
            .asSequence()
            .filter(::isTikTokCandidate)
            .distinctBy { it.id }
            .forEach { candidate ->
                val resolved = runCatching {
                    streamResolver.resolve(candidate)
                }.getOrNull() ?: return@forEach

                val uri = resolved.mediaUri
                if (!isSecurePlayableUri(uri.toString())) return@forEach

                val safeHeaders = resolved.requestHeaders
                    .filterKeys { key ->
                        key.equals("User-Agent", true) ||
                            key.equals("Referer", true) ||
                            key.equals("Cookie", true) ||
                            key.equals("Accept", true) ||
                            key.equals("Accept-Language", true)
                    }
                    .filterValues { value ->
                        value.isNotBlank() && '\\r' !in value && '\\n' !in value
                    }

                emitted.putIfAbsent(
                    candidate.id,
                    TikTokPlayableShort(
                        id = candidate.id,
                        canonicalUrl = candidate.canonicalUrl,
                        title = candidate.title,
                        creator = candidate.creator,
                        thumbnailUrl = candidate.thumbnailUrl,
                        mediaUri = uri,
                        requestHeaders = safeHeaders,
                        durationSeconds = candidate.durationSeconds
                    )
                )
            }
        return emitted.values.toList()
    }

    private fun isTikTokCandidate(candidate: TikTokVideoCandidate): Boolean {
        if (candidate.id.isBlank() || candidate.title.isBlank()) return false
        val uri = runCatching { URI(candidate.canonicalUrl) }.getOrNull() ?: return false
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            (host == "tiktok.com" || host.endsWith(".tiktok.com"))
    }

    private fun isSecurePlayableUri(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank()
    }
}
