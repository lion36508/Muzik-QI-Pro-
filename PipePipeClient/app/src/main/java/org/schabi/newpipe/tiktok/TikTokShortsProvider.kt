package org.schabi.newpipe.tiktok

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
 * Converts verified metadata candidates to native-playable Shorts,
 * inside a hard overall deadline.
 *
 * The old lane could spin for minutes: unbounded candidate fetch, then
 * every candidate resolved in batches with the status only updated on
 * success, so a failing lane sat on "loading…" forever. Now:
 *
 * - The candidate phase is capped ([candidatePhaseMs]) and the whole
 *   load at [overallDeadlineMs], so the status always reaches a
 *   terminal (non-loading) text. Budgets are VPN-realistic (a
 *   Switzerland VPN exit adds round-trip + yt-dlp startup latency);
 *   batches still surface progressively via onBatch/onStatus.
 * - Candidates resolve in batches of [batchSize] with at most
 *   [MAX_CONCURRENT_RESOLVES] yt-dlp processes in flight: resolving
 *   4 in parallel right after the candidate burst, all from one VPN
 *   exit IP, trips TikTok captcha/403 bot checks in countries where
 *   TikTok is not banned. Each resolve is capped at
 *   [resolveTimeoutMs] (or the remaining deadline, if less).
 * - Status is updated on EVERY batch, success or failure, with the
 *   classified failure reason (captcha/login/timeout/geo/...) instead
 *   of silently swallowing resolve errors.
 * - Loading returns as soon as one batch has produced [batchSize]
 *   playable items (topping up from the next batch only if a batch
 *   partially failed and time remains); at most [maxAttempted]
 *   candidates are ever attempted. It does not keep resolving the
 *   whole candidate list before returning.
 *
 * No country/IP/VPN is detected and no gate is consulted: the lane
 * simply tries over the phone's real connection (VPN included).
 * [TikTokLaneState.UNAVAILABLE_IN_COUNTRY] is reported only on the
 * server's explicit geo refusal (see [TikTokFailureClassifier]) —
 * never for a VPN-IP refusal, captcha, 403, DNS or timeout — and the
 * mix just fills from the platforms that work. No item is emitted
 * when resolution returns a non-HTTPS/invalid media URI.
 *
 * The deadline parameters exist so unit tests can exercise the
 * deadline/failure paths without waiting out the production values;
 * production callers use the defaults.
 */
class TikTokShortsProvider(
    private val candidateSource: TikTokCandidateSource,
    private val streamResolver: TikTokStreamResolver,
    private val overallDeadlineMs: Long = OVERALL_DEADLINE_MS,
    private val candidatePhaseMs: Long = CANDIDATE_PHASE_MS,
    private val resolveTimeoutMs: Long = RESOLVE_TIMEOUT_MS,
    private val batchSize: Int = BATCH_SIZE,
    private val maxAttempted: Int = MAX_ATTEMPTED
) {
    suspend fun loadPlayableShorts(
        onStatus: (String) -> Unit = {},
        onBatch: (List<TikTokPlayableShort>) -> Unit = {}
    ): TikTokLoadResult {
        val startedAtNs = System.nanoTime()
        fun remainingMs(): Long =
            overallDeadlineMs - (System.nanoTime() - startedAtNs) / 1_000_000

        onStatus("TikTok: loading…")
        val candidates = try {
            // Abandon the await at the candidate-phase cap: a stuck
            // source must not hold the lane past the overall deadline.
            // The real source's creator jobs are detached and
            // self-bound (they kill their yt-dlp processes), so
            // cancelling this await does not leak them.
            withTimeoutOrNull(candidatePhaseMs) {
                candidateSource.loadCandidates()
            } ?: run {
                val status = "TikTok: timed out, please try again"
                Log.w(TAG, "Candidate phase exceeded ${candidatePhaseMs}ms")
                onStatus(status)
                return TikTokLoadResult(
                    TikTokLaneState.LOAD_FAILED, 0, emptyList(), status
                )
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            val state = TikTokFailureClassifier.classify(failure)
            Log.w(TAG, "Candidate source failed ($state)", failure)
            val status = if (state == TikTokLaneState.UNAVAILABLE_IN_COUNTRY) {
                TIKTOK_UNAVAILABLE_MESSAGE
            } else {
                TikTokFailureClassifier.hint(failure)
                    ?: "TikTok: could not load videos right now"
            }
            onStatus(status)
            return TikTokLoadResult(state, 0, emptyList(), status)
        }
        val valid = candidates.filter(::isTikTokCandidate).distinctBy { it.id }
        Log.i(
            TAG,
            "Candidates: ${candidates.size} raw, ${valid.size} valid; resolving " +
                "in batches of $batchSize, deadline ${remainingMs()}ms left"
        )
        if (valid.isEmpty()) {
            val status = "TikTok: no videos returned right now"
            onStatus(status)
            return TikTokLoadResult(TikTokLaneState.EMPTY, 0, emptyList(), status)
        }

        val emitted = LinkedHashMap<String, TikTokPlayableShort>()
        val resolveErrors = mutableListOf<String>()
        var attempted = 0
        for (batch in valid.chunked(batchSize)) {
            if (emitted.size >= batchSize || attempted >= maxAttempted) break
            val remaining = remainingMs()
            if (remaining <= MIN_RESOLVE_MS) {
                Log.w(TAG, "Overall deadline reached before resolving more")
                if (emitted.isEmpty()) {
                    resolveErrors += "resolve deadline exceeded (timed out)"
                }
                break
            }
            val slice = batch.take(minOf(batchSize, maxAttempted - attempted))
            attempted += slice.size
            onStatus(
                if (emitted.isEmpty()) {
                    "TikTok: resolving…"
                } else {
                    "TikTok: ${emitted.size} videos"
                }
            )
            val resolveSlots = Semaphore(MAX_CONCURRENT_RESOLVES)
            val outcomes = coroutineScope {
                slice.map { candidate ->
                    async(Dispatchers.IO) {
                        resolveSlots.withPermit {
                            // Budget from when this resolve actually
                            // starts (after any slot wait), bounded by
                            // the overall deadline.
                            val budgetMs = minOf(resolveTimeoutMs, remainingMs())
                            if (budgetMs <= MIN_RESOLVE_MS) {
                                ResolveOutcome(
                                    errorText = "resolve deadline exceeded (timed out)"
                                )
                            } else {
                                resolveOne(candidate, budgetMs)
                            }
                        }
                    }
                }.awaitAll()
            }
            val fresh = outcomes.mapNotNull { it.item }
                .filter { emitted.putIfAbsent(it.id, it) == null }
            resolveErrors += outcomes.mapNotNull { it.errorText }
            Log.i(
                TAG,
                "Resolved batch: ${fresh.size} playable, ${emitted.size} total, " +
                    "${outcomes.count { it.errorText != null }} failed, " +
                    "errorStates=" + outcomes.mapNotNull { it.errorText }
                        .map { TikTokFailureClassifier.classify(it) }
                        .groupingBy { it }.eachCount() +
                    ", elapsed=${overallDeadlineMs - remainingMs()}ms"
            )
            val willContinue = emitted.size < batchSize &&
                attempted < minOf(valid.size, maxAttempted) &&
                remainingMs() > MIN_RESOLVE_MS
            when {
                fresh.isNotEmpty() -> {
                    onBatch(fresh)
                    onStatus("TikTok: ${emitted.size} videos")
                }
                emitted.isNotEmpty() ->
                    onStatus("TikTok: ${emitted.size} videos")
                willContinue ->
                    onStatus("TikTok: resolving… (some videos failed, trying more)")
                else -> onStatus(failureStatus(resolveErrors))
            }
        }
        val state = when {
            emitted.isNotEmpty() -> TikTokLaneState.AVAILABLE
            resolveErrors.isNotEmpty() &&
                resolveErrors.all {
                    TikTokFailureClassifier.classify(it) ==
                        TikTokLaneState.UNAVAILABLE_IN_COUNTRY
                } -> TikTokLaneState.UNAVAILABLE_IN_COUNTRY
            else -> TikTokLaneState.LOAD_FAILED
        }
        val status = if (emitted.isNotEmpty()) {
            "TikTok: ${emitted.size} videos"
        } else {
            failureStatus(resolveErrors)
        }
        onStatus(status)
        return TikTokLoadResult(state, valid.size, emitted.values.toList(), status)
    }

    /**
     * Terminal failure text from the classified resolve errors: the
     * unavailable-in-country message only when every error says so,
     * otherwise the first specific hint (captcha/login/timeout/...),
     * otherwise a plain generic failure.
     */
    private fun failureStatus(errors: List<String>): String {
        if (errors.isNotEmpty() && errors.all {
                TikTokFailureClassifier.classify(it) ==
                    TikTokLaneState.UNAVAILABLE_IN_COUNTRY
            }
        ) {
            return TIKTOK_UNAVAILABLE_MESSAGE
        }
        return errors.firstNotNullOfOrNull { TikTokFailureClassifier.hint(it) }
            ?: "TikTok: videos could not be resolved right now"
    }

    private data class ResolveOutcome(
        val item: TikTokPlayableShort? = null,
        val errorText: String? = null
    )

    private suspend fun resolveOne(
        candidate: TikTokVideoCandidate,
        timeoutMs: Long
    ): ResolveOutcome {
        val resolved = try {
            // yt-dlp calls block a thread and ignore cancellation, so run
            // the resolve in a detached scope and abandon the await on
            // timeout: one stuck resolve must not hold the batch hostage.
            // The real resolver additionally kills its yt-dlp process on
            // its own (shorter) timeout, so abandoning here does not
            // leave the process running unbounded.
            val deferred = CoroutineScope(SupervisorJob() + Dispatchers.IO).async {
                streamResolver.resolve(candidate)
            }
            withTimeoutOrNull(timeoutMs) { deferred.await() }
                ?: return ResolveOutcome(
                    errorText = "resolve timed out after ${timeoutMs}ms"
                )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            Log.w(TAG, "Resolve failed for ${candidate.id}", failure)
            return ResolveOutcome(
                errorText = TikTokFailureClassifier.errorTextOf(failure)
            )
        } ?: return ResolveOutcome(errorText = "resolver returned no stream")

        if (!isSecurePlayableUri(resolved.mediaUri.toString())) {
            return ResolveOutcome(
                errorText = "resolver returned a non-HTTPS stream URL"
            )
        }
        val safeHeaders = resolved.requestHeaders
            .filterKeys { key ->
                key.equals("User-Agent", true) ||
                    key.equals("Referer", true) ||
                    key.equals("Origin", true) ||
                    key.equals("Cookie", true) ||
                    key.equals("Accept", true) ||
                    key.equals("Accept-Language", true)
            }
            .filterValues { value ->
                value.isNotBlank() && '\r' !in value && '\n' !in value
            }
        return ResolveOutcome(
            item = TikTokPlayableShort(
                id = candidate.id,
                canonicalUrl = candidate.canonicalUrl,
                title = resolved.title?.takeIf(String::isNotBlank) ?: candidate.title,
                creator = resolved.creator?.takeIf(String::isNotBlank) ?: candidate.creator,
                thumbnailUrl = TikTokUrlMatcher.normalizeThumbnailUrl(
                    resolved.thumbnailUrl ?: candidate.thumbnailUrl
                ),
                mediaUri = resolved.mediaUri,
                requestHeaders = safeHeaders,
                durationSeconds = resolved.durationSeconds ?: candidate.durationSeconds,
                isHls = resolved.isHls || TikTokUrlMatcher.isHlsUrl(resolved.mediaUri.toString())
            )
        )
    }

    private fun isTikTokCandidate(candidate: TikTokVideoCandidate): Boolean {
        if (candidate.id.isBlank() || candidate.title.isBlank()) return false
        return TikTokUrlMatcher.isTikTokVideoUrl(candidate.canonicalUrl)
    }

    private fun isSecurePlayableUri(value: String): Boolean {
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            !uri.host.isNullOrBlank()
    }

    private companion object {
        const val TAG = "TikTokLane"

        /**
         * Terminal status within this budget, start to finish.
         * Allows first-run Python/yt-dlp unpack plus two VPN resolve waves.
         */
        const val OVERALL_DEADLINE_MS = 45_000L

        /** Candidate fetch cap; leaves the rest of the deadline to resolve. */
        const val CANDIDATE_PHASE_MS = 22_000L
        const val RESOLVE_TIMEOUT_MS = 16_000L
        const val BATCH_SIZE = 4

        /** yt-dlp resolves in flight at once (VPN bot-check friendly). */
        const val MAX_CONCURRENT_RESOLVES = 2

        /** Never attempt more than this many resolves in one load. */
        const val MAX_ATTEMPTED = 12

        /** Do not start a resolve batch with less than this left. */
        const val MIN_RESOLVE_MS = 250L
    }
}
