package org.schabi.newpipe

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import kotlin.random.Random

/**
 * Lawful multi-platform Shorts mix.
 *
 * Only sources whose public extractor exposes search/feed without login
 * are mixed here: YouTube, Bilibili, NicoNico, Dailymotion, Odysee and
 * Rumble, plus the TikTok lane (direct try, no country gate; see tiktok package)
 * assembled at 4 TikTok : 3 YouTube : 3 others. Instagram/Facebook stay
 * public-link-only (no feed scraping, no login/cookie bypass, nothing
 * faked). A source that fails, is switched off, is circuit-broken, or
 * returns no short/vertical-eligible items reports an honest per-source
 * status and never blocks or empties the rest of the mix.
 *
 * Eligibility: extractor-flagged short-form content, or a known duration
 * of 1..180 seconds. Long/unknown-duration and live items are excluded
 * rather than guessed into the Shorts pager.
 */
data class QPlayShortsCursor(
    val serviceId: Int,
    val handler: SearchQueryHandler,
    val page: Page
)

data class QPlayShortsSourceResult(
    val serviceId: Int,
    val sourceName: String,
    val items: List<StreamInfoItem>,
    val cursor: QPlayShortsCursor?,
    /** Honest status when [items] is empty/unavailable; null on success. */
    val status: String?
)

object QPlayShortsMix {
    private const val TAG = "QPlayShortsMix"
    private const val SOURCE_TIMEOUT_MS = 18_000L
    const val MAX_SHORT_SECONDS = 180L

    private data class Spec(
        val service: StreamingService,
        val queries: List<String>
    )

    private fun specs(): List<Spec> = listOf(
        Spec(
            ServiceList.YouTube,
            listOf("#shorts", "trending shorts", "viral shorts",
                "funny shorts", "shorts today", "new shorts")
        ),
        Spec(
            ServiceList.BiliBili,
            listOf("竖屏短视频", "搞笑短视频", "热门短视频", "竖屏")
        ),
        Spec(
            ServiceList.NicoNico,
            listOf("ショート動画", "縦動画", "短い動画", "人気 ショート")
        ),
        Spec(
            ServiceList.Dailymotion,
            listOf("shorts", "vertical video", "funny short video", "viral shorts")
        ),
        Spec(
            ServiceList.Odysee,
            listOf("shorts", "short video", "viral short", "funny shorts")
        ),
        Spec(
            ServiceList.Rumble,
            listOf("shorts", "viral short video", "funny shorts", "short video")
        )
    )

    /** Source names in mix order, for honest status/copy. */
    fun sourceNames(): List<String> = specs().map { it.service.serviceInfo.name }

    fun isEligible(item: StreamInfoItem): Boolean {
        if (item.streamType == StreamType.LIVE_STREAM ||
            item.streamType == StreamType.AUDIO_LIVE_STREAM ||
            item.streamType == StreamType.AUDIO_STREAM
        ) {
            return false
        }
        if (item.isShortFormContent) return true
        return item.duration in 1..MAX_SHORT_SECONDS
    }

    /**
     * Stable per-platform key. Raw video ids collide across platforms
     * (numeric ids), so seen/dedupe keys always carry the service id.
     */
    fun key(item: StreamInfoItem): String = "${item.serviceId}:${item.url}"

    fun isSeen(item: StreamInfoItem, seen: Set<String>): Boolean {
        if (key(item) in seen || item.url in seen) return true
        // Legacy seen entries (pre-mix) stored the bare YouTube video id.
        if (item.serviceId == ServiceList.YouTube.serviceId) {
            val id = Regex("""/shorts/([A-Za-z0-9_-]{6,})""")
                .find(item.url)?.groupValues?.getOrNull(1)
            if (id != null && id in seen) return true
        }
        return false
    }

    /**
     * Assemble the unshown tail from per-platform [pools] at the
     * 4 TikTok : 3 YouTube : 3 others ratio (see [ShortsFeedAssembler]).
     * [shownPrefix] is immutable and excluded; its last platform seeds
     * the no-adjacent rule at the boundary. Each pool is seed-shuffled
     * deterministically, so re-planning the tail on new arrivals keeps a
     * stable relative order for items already in the pool. Seen items
     * are excluded unless that would empty the tail (never blank).
     *
     * Like/Dislike preference ([QPlayShortsPreference], QPlay-local):
     * disliked videos are hard-filtered in every build; platform scores
     * order the "others" rotation (liked platforms earlier, disliked
     * later) without changing the 4/3/3 bucket weights; uploader scores
     * prioritise liked uploaders inside their own platform pool.
     */
    fun assembleTail(
        pools: Map<Int, List<StreamInfoItem>>,
        seed: Long,
        seen: Set<String>,
        shownPrefix: List<StreamInfoItem> = emptyList(),
        excludedKeys: Set<String> = emptySet(),
        preference: QPlayShortsPreference = QPlayShortsPreference.EMPTY
    ): List<StreamInfoItem> {
        val shownKeys = shownPrefix.map { key(it) }.toSet()
        fun build(filterSeen: Boolean): List<StreamInfoItem> {
            val prepared = LinkedHashMap<Int, List<StreamInfoItem>>()
            // Stable pool order: YouTube, TikTok, then the round-robin
            // "others" in spec order adjusted by Like/Dislike platform
            // score (stable sort: equal scores keep spec order), then
            // anything else that showed up.
            val otherIds = specs().map { it.service.serviceId }
                .filter { it != ServiceList.YouTube.serviceId }
                .sortedByDescending { preference.platformScores[it] ?: 0 }
            val orderedIds = (listOf(
                ServiceList.YouTube.serviceId, QPLAY_TIKTOK_SERVICE_ID
            ) + otherIds + pools.keys).distinct()
            for (serviceId in orderedIds) {
                val items = pools[serviceId] ?: continue
                val eligible = items
                    .filter { it.serviceId == serviceId }
                    .filter { serviceId == QPLAY_TIKTOK_SERVICE_ID || isEligible(it) }
                    .distinctBy { key(it) }
                    .filter { key(it) !in shownKeys && key(it) !in excludedKeys }
                    // Disliked videos never come back, even when the
                    // seen-filter is relaxed to avoid an empty tail.
                    .filter { key(it) !in preference.dislikedKeys }
                    .filter { !filterSeen || !isSeen(it, seen) }
                    .shuffled(Random(seed + serviceId * 7919L))
                    // Stable: liked uploaders first inside this pool,
                    // disliked uploaders last; shuffle order otherwise.
                    .sortedByDescending {
                        preference.uploaderScores[
                            QPlayShortsPreference.uploaderKey(it.serviceId, it.uploaderName)
                        ] ?: 0
                    }
                if (eligible.isNotEmpty()) prepared[serviceId] = eligible
            }
            return ShortsFeedAssembler.assemble(
                pools = prepared,
                youtubeId = ServiceList.YouTube.serviceId,
                tiktokId = QPLAY_TIKTOK_SERVICE_ID,
                platformOf = { it.serviceId },
                keyOf = { key(it) },
                previousPlatform = shownPrefix.lastOrNull()?.serviceId
            )
        }
        val fresh = build(filterSeen = true)
        return if (fresh.isNotEmpty()) fresh else build(filterSeen = false)
    }

    /**
     * Back-compat wrapper: assemble a whole feed from [itemsByService]
     * (already-shown keys passed via [existingKeys] are excluded).
     */
    fun interleave(
        itemsByService: Map<Int, List<StreamInfoItem>>,
        seed: Long,
        seen: Set<String>,
        existingKeys: Set<String> = emptySet()
    ): List<StreamInfoItem> = assembleTail(
        pools = itemsByService,
        seed = seed,
        seen = seen,
        excludedKeys = existingKeys
    )

    private fun createHandler(service: StreamingService, query: String): SearchQueryHandler {
        val factory = service.searchQHFactory
            ?: throw IllegalStateException("${service.serviceInfo.name} does not provide search.")
        val defaultFilter = factory.availableContentFilter
            ?.filterGroups
            ?.firstOrNull { it.filterItems.isNotEmpty() }
            ?.filterItems
            ?.firstOrNull()
            ?: throw IllegalStateException(
                "${service.serviceInfo.name} does not expose a search category."
            )
        return factory.fromQuery(query, listOf(defaultFilter), null)
    }

    private suspend fun loadSource(
        context: Context,
        spec: Spec,
        seed: Long
    ): QPlayShortsSourceResult {
        val service = spec.service
        val name = service.serviceInfo.name
        if (!QPlaySourceSettings.isEnabled(context, service.serviceId)) {
            return QPlayShortsSourceResult(
                service.serviceId, name, emptyList(), null,
                "$name is turned off in Platforms."
            )
        }
        if (QPlaySourceCircuitBreaker.isOpen(service.serviceId)) {
            return QPlayShortsSourceResult(
                service.serviceId, name, emptyList(), null,
                "$name is temporarily unavailable."
            )
        }
        // Rotate the seed query per session; if it returns nothing
        // eligible, try the next query once before reporting honestly.
        val start = (kotlin.math.abs(seed) % spec.queries.size).toInt()
        var lastCursor: QPlayShortsCursor? = null
        try {
            for (attempt in 0 until minOf(2, spec.queries.size)) {
                val query = spec.queries[(start + attempt) % spec.queries.size]
                val handler = createHandler(service, query)
                val info = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                    QPlayNetworkRequestGate.withPermit {
                        SearchInfo.getInfo(service, handler)
                    }
                } ?: throw IllegalStateException("$name timed out.")
                val eligible = info.relatedItems
                    .filterIsInstance<StreamInfoItem>()
                    .filter { isEligible(it) }
                    .distinctBy { key(it) }
                lastCursor = info.nextPage?.let { QPlayShortsCursor(service.serviceId, handler, it) }
                if (eligible.isNotEmpty()) {
                    QPlaySourceCircuitBreaker.recordSuccess(service.serviceId)
                    return QPlayShortsSourceResult(
                        service.serviceId, name, eligible, lastCursor, null
                    )
                }
            }
            QPlaySourceCircuitBreaker.recordSuccess(service.serviceId)
            return QPlayShortsSourceResult(
                service.serviceId, name, emptyList(), lastCursor,
                "$name returned no short videos right now."
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Throwable) {
            QPlaySourceCircuitBreaker.recordFailure(service.serviceId, failure = failure)
            Log.w(TAG, "Shorts source failed: $name", failure)
            return QPlayShortsSourceResult(
                service.serviceId, name, emptyList(), null,
                shortsFailureStatus(name, failure)
            )
        }
    }

    private fun shortsFailureStatus(name: String, failure: Throwable): String {
        val msg = failure.message?.lowercase().orEmpty()
        return when {
            failure is QPlayGateBusyException -> "$name · Waiting (network busy)"
            msg.contains("timed out") || msg.contains("timeout") -> "$name · Timed out"
            msg.contains("cloudflare") || msg.contains("captcha") ||
                msg.contains("verification") -> "$name · Verification check"
            msg.contains("429") || msg.contains("rate limit") -> "$name · Rate limited"
            msg.contains("unknownhost") || msg.contains("unable to resolve") ||
                msg.contains("failed to connect") || msg.contains("connection refused") ->
                "$name · Connection failed"
            else -> "$name · Unavailable"
        }
    }

    /**
     * Progressive initial load: [onResult] fires on the main thread as
     * each source lands, so YouTube can show while slower sources fill
     * in. Completes when every source has reported.
     */
    suspend fun loadInitial(
        context: Context,
        seed: Long,
        onResult: (QPlayShortsSourceResult) -> Unit
    ) {
        val appContext = context.applicationContext
        coroutineScope {
            specs().forEach { spec ->
                launch(Dispatchers.IO) {
                    val result = loadSource(appContext, spec, seed)
                    withContext(Dispatchers.Main) { onResult(result) }
                }
            }
        }
    }

    /** Progressive next-page load for every cursor that still has pages. */
    suspend fun loadMore(
        cursors: List<QPlayShortsCursor>,
        onResult: (QPlayShortsSourceResult) -> Unit
    ) {
        coroutineScope {
            cursors.forEach { cursor ->
                launch(Dispatchers.IO) {
                    val service = ServiceList.getById(cursor.serviceId)
                    val name = service?.serviceInfo?.name ?: "Source"
                    val result = try {
                        if (service == null) {
                            throw IllegalStateException("$name is no longer available.")
                        }
                        if (QPlaySourceCircuitBreaker.isOpen(cursor.serviceId)) {
                            QPlayShortsSourceResult(
                                cursor.serviceId, name, emptyList(), cursor,
                                "$name · Paused briefly"
                            )
                        } else {
                            val more = withTimeoutOrNull(SOURCE_TIMEOUT_MS) {
                                QPlayNetworkRequestGate.withPermit {
                                    SearchInfo.getMoreItems(service, cursor.handler, cursor.page)
                                }
                            } ?: throw IllegalStateException("$name timed out.")
                            QPlaySourceCircuitBreaker.recordSuccess(cursor.serviceId)
                            val eligible = more.items
                                .filterIsInstance<StreamInfoItem>()
                                .filter { isEligible(it) }
                                .distinctBy { key(it) }
                            QPlayShortsSourceResult(
                                cursor.serviceId, name, eligible,
                                more.nextPage?.let {
                                    QPlayShortsCursor(cursor.serviceId, cursor.handler, it)
                                },
                                if (eligible.isEmpty()) {
                                    "$name · No more shorts"
                                } else {
                                    null
                                }
                            )
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Throwable) {
                        QPlaySourceCircuitBreaker.recordFailure(cursor.serviceId, failure = failure)
                        Log.w(TAG, "Shorts load-more failed: $name", failure)
                        // Keep the cursor so this source can retry without
                        // blocking the sources that advanced.
                        QPlayShortsSourceResult(
                            cursor.serviceId, name, emptyList(), cursor,
                            shortsFailureStatus(name, failure)
                        )
                    }
                    withContext(Dispatchers.Main) { onResult(result) }
                }
            }
        }
    }
}
