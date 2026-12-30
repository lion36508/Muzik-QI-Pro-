package org.schabi.newpipe.tiktok

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URI

/** Outcome of one TikTok lane load, including why it produced nothing. */
data class TikTokLoadResult(
    val state: TikTokLaneState,
    val candidateCount: Int,
    val items: List<TikTokPlayableShort>,
    /** Human status for sourceStatus UI, e.g. "TikTok: 12 videos". */
    val statusText: String
)

/**
 * Converts verified metadata candidates to native-playable Shorts.
 *
 * Progressive: candidates resolve in parallel batches (cap
 * [RESOLVE_PARALLELISM], per-call timeout) and each finished batch is
 * emitted through `onBatch` immediately, so the first TikToks reach the
 * feed while the rest are still resolving — the old lane emitted nothing
 * until every sequential resolve finished, then appended a block at the
 * tail. No country is detected and no gate is consulted: the lane simply
 * tries to fetch. If the server/network refuses (banned country), the
 * result state is [TikTokLaneState.UNAVAILABLE_IN_COUNTRY] and the mix
 * just fills from the platforms that work. No item is emitted when
 * resolution returns a non-HTTPS/invalid media URI.
 */
class TikTokShortsProvider(
    private val candidateSource: TikTokCandidateSource,
    private val streamResolver: TikTokStreamResolver
) {
    suspend fun loadPlayableShorts(
        onStatus: (String) -> Unit = {},
        onBatch: (List<TikTokPlayableShort>) -> Unit = {}
    ): TikTokLoadResult {
        onStatus("TikTok: loading…")
        val candidates = try {
            candidateSource.loadCandidates()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            val state = TikTokFailureClassifier.classify(failure)
            Log.w(TAG, "Candidate source failed ($state)", failure)
            val status = if (state == TikTokLaneState.UNAVAILABLE_IN_COUNTRY) {
                TIKTOK_UNAVAILABLE_MESSAGE
            } else {
                "TikTok: could not load videos right now"
            }
            onStatus(status)
            return TikTokLoadResult(state, 0, emptyList(), status)
        }
        val valid = candidates.filter(::isTikTokCandidate).distinctBy { it.id }
        Log.i(
            TAG,
            "Candidates: ${candidates.size} raw, ${valid.size} valid; resolving " +
                "in batches of $BATCH_SIZE (parallel $RESOLVE_PARALLELISM)"
        )
        if (valid.isEmpty()) {
            val status = "TikTok: no videos returned right now"
            onStatus(status)
            return TikTokLoadResult(TikTokLaneState.EMPTY, 0, emptyList(), status)
        }

        val emitted = LinkedHashMap<String, TikTokPlayableShort>()
        // Resolve the first batches eagerly; later batches keep resolving
        // in the background (the lane job outlives tab switches) and merge
        // into the feed pools as they land.
        for (batch in valid.chunked(BATCH_SIZE)) {
            val resolvedBatch = coroutineScope {
                batch.map { candidate ->
                    async(Dispatchers.IO) { resolveOne(candidate) }
                }.awaitAll()
            }.filterNotNull()
            val fresh = resolvedBatch.filter { emitted.putIfAbsent(it.id, it) == null }
            Log.i(
                TAG,
                "Resolved batch: ${fresh.size} playable, ${emitted.size} total"
            )
            if (fresh.isNotEmpty()) {
                onBatch(fresh)
                onStatus("TikTok: ${emitted.size} videos")
            }
        }
        val state = if (emitted.isEmpty()) {
            TikTokLaneState.LOAD_FAILED
        } else {
            TikTokLaneState.AVAILABLE
        }
        val status = if (emitted.isEmpty()) {
            "TikTok: videos could not be resolved right now"
        } else {
            "TikTok: ${emitted.size} videos"
        }
        onStatus(status)
        return TikTokLoadResult(state, valid.size, emitted.values.toList(), status)
    }

    private suspend fun resolveOne(
        candidate: TikTokVideoCandidate
    ): TikTokPlayableShort? {
        val resolved = try {
            // yt-dlp calls block a thread and ignore cancellation, so run
            // the resolve in a detached scope and abandon the await on
            // timeout: one stuck resolve must not hold the batch hostage.
            val deferred = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
                streamResolver.resolve(candidate)
            }
            withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { deferred.await() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            Log.w(TAG, "Resolve failed for ${candidate.id}", failure)
            null
        } ?: return null

        if (!isSecurePlayableUri(resolved.mediaUri.toString())) return null
        val safeHeaders = resolved.requestHeaders
            .filterKeys { key ->
                key.equals("User-Agent", true) ||
                    key.equals("Referer", true) ||
                    key.equals("Cookie", true) ||
                    key.equals("Accept", true) ||
                    key.equals("Accept-Language", true)
            }
            .filterValues { value ->
                value.isNotBlank() && '\r' !in value && '\n' !in value
            }
        return TikTokPlayableShort(
            id = candidate.id,
            canonicalUrl = candidate.canonicalUrl,
            title = candidate.title,
            creator = candidate.creator,
            thumbnailUrl = candidate.thumbnailUrl,
            mediaUri = resolved.mediaUri,
            requestHeaders = safeHeaders,
            durationSeconds = candidate.durationSeconds
        )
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

    private companion object {
        const val TAG = "TikTokLane"
        const val RESOLVE_PARALLELISM = 4
        const val BATCH_SIZE = 4
        const val RESOLVE_TIMEOUT_MS = 25_000L
    }
}
