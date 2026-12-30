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
 * Rumble. TikTok is not integrated at all; Instagram/Facebook stay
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
    private const val SOURCE_TIMEOUT_MS = 15_000L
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
     * Weighted interleave so the feed feels like a world mix, not blocks
     * of one platform: YouTube appears most, every other available
     * source regularly. Each source is seed-shuffled first (fresh order
     * per session), seen/existing items are excluded, and if filtering
     * would empty the mix the unfiltered pool is used (never blank).
     */
    fun interleave(
        itemsByService: Map<Int, List<StreamInfoItem>>,
        seed: Long,
        seen: Set<String>,
        existingKeys: Set<String> = emptySet()
    ): List<StreamInfoItem> {
        val yt = ServiceList.YouTube.serviceId
        val pattern = listOf(
            yt,
            ServiceList.BiliBili.serviceId,
            yt,
            ServiceList.NicoNico.serviceId,
            ServiceList.Dailymotion.serviceId,
            yt,
            ServiceList.Odysee.serviceId,
            ServiceList.Rumble.serviceId
        )
        fun build(filterSeen: Boolean): List<StreamInfoItem> {
            val queues = itemsByService.mapValues { (serviceId, items) ->
                ArrayDeque(
                    items.filter { isEligible(it) }
                        .distinctBy { key(it) }
                        .filter { key(it) !in existingKeys }
                        .filter { !filterSeen || !isSeen(it, seen) }
                        .shuffled(Random(seed + serviceId * 7919L))
                )
            }
            val out = mutableListOf<StreamInfoItem>()
            val used = mutableSetOf<String>()
            var progressed = true
            while (progressed) {
                progressed = false
                for (serviceId in pattern) {
                    val queue = queues[serviceId] ?: continue
                    while (queue.isNotEmpty()) {
                        val next = queue.removeFirst()
                        if (used.add(key(next))) {
                            out += next
                            progressed = true
                            break
                        }
                    }
                }
                // Any source not in the pattern still drains.
                for ((_, queue) in queues) {
                    while (queue.isNotEmpty()) {
                        val next = queue.removeFirst()
                        if (used.add(key(next))) {
                            out += next
                            progressed = true
                            break
                        }
                    }
                }
            }
            return out
        }
        val fresh = build(filterSeen = true)
        return if (fresh.size >= 3) fresh else build(filterSeen = false)
    }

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
            QPlaySourceCircuitBreaker.recordFailure(service.serviceId)
            Log.w(TAG, "Shorts source failed: $name", failure)
            return QPlayShortsSourceResult(
                service.serviceId, name, emptyList(), null,
                "$name is unavailable right now."
            )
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
                                "$name is temporarily unavailable."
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
                                    "$name returned no more short videos."
                                } else {
                                    null
                                }
                            )
                        }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Throwable) {
                        QPlaySourceCircuitBreaker.recordFailure(cursor.serviceId)
                        Log.w(TAG, "Shorts load-more failed: $name", failure)
                        // Keep the cursor so this source can retry without
                        // blocking the sources that advanced.
                        QPlayShortsSourceResult(
                            cursor.serviceId, name, emptyList(), cursor,
                            "$name is unavailable right now."
                        )
                    }
                    withContext(Dispatchers.Main) { onResult(result) }
                }
            }
        }
    }
}
