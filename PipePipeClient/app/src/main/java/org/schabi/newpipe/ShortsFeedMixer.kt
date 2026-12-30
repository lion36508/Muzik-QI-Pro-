package org.schabi.newpipe

/**
 * Shorts feed assembler: 4 TikTok : 3 YouTube : 3 others per 10 slots
 * (smooth weighted round-robin, weights 4/3/3, seeded so the sequence
 * starts Y T O T Y O T Y O T …). "Others" rotate round-robin across
 * their platforms. No two adjacent items share a platform — including
 * across the boundary with the already-shown prefix — unless only one
 * platform has items left.
 *
 * Pure and deterministic given the pools: the caller keeps per-platform
 * pools, merges arrivals into them, and re-plans only the unshown tail
 * (shown prefix stays immutable). When a bucket is empty its weight is
 * redistributed among the buckets that still have items, keeping the
 * no-adjacent rule while more than one platform remains (a fixed slot
 * pattern with substitution skewed the tail into same-platform runs
 * when TikTok was missing; weighted round-robin degrades cleanly).
 */
internal object ShortsFeedAssembler {
    enum class Bucket { YOUTUBE, TIKTOK, OTHER }

    /** Target shares per 10: 4 TikTok, 3 YouTube, 3 other. */
    private val WEIGHTS: Map<Bucket, Int> = mapOf(
        Bucket.TIKTOK to 4,
        Bucket.YOUTUBE to 3,
        Bucket.OTHER to 3
    )

    /** Tie-break order for equal scores. */
    private val TIE_ORDER: List<Bucket> =
        listOf(Bucket.TIKTOK, Bucket.YOUTUBE, Bucket.OTHER)

    /**
     * Assemble the tail from [pools] (platform id -> items, iteration
     * order = round-robin order for "other" platforms).
     * [previousPlatform] is the platform of the last shown item, so the
     * first tail item never repeats it when an alternative exists.
     * Items are de-duplicated by [keyOf]; input order inside a pool is
     * preserved.
     */
    fun <T> assemble(
        pools: Map<Int, List<T>>,
        youtubeId: Int,
        tiktokId: Int,
        platformOf: (T) -> Int,
        keyOf: (T) -> String,
        previousPlatform: Int? = null,
        maxItems: Int = Int.MAX_VALUE
    ): List<T> {
        if (maxItems <= 0) return emptyList()

        val seenKeys = HashSet<String>()
        val queues = LinkedHashMap<Int, ArrayDeque<T>>()
        for ((platformId, items) in pools) {
            val queue = ArrayDeque<T>()
            for (item in items) {
                if (platformOf(item) != platformId) continue
                if (seenKeys.add(keyOf(item))) queue.addLast(item)
            }
            if (queue.isNotEmpty()) queues[platformId] = queue
        }
        if (queues.isEmpty()) return emptyList()

        fun bucketOf(platformId: Int): Bucket = when (platformId) {
            youtubeId -> Bucket.YOUTUBE
            tiktokId -> Bucket.TIKTOK
            else -> Bucket.OTHER
        }

        val otherOrder = queues.keys.filter { bucketOf(it) == Bucket.OTHER }
        var previousPlatformHint: Int? = previousPlatform
        var otherPointer = 0

        fun remaining(bucket: Bucket): Int = queues.entries
            .filter { bucketOf(it.key) == bucket }
            .sumOf { it.value.size }

        fun platformsWithItems(): List<Int> =
            queues.entries.filter { it.value.isNotEmpty() }.map { it.key }

        /** Next "other" platform in round-robin order, avoiding [avoid]. */
        fun nextOtherPlatform(avoid: Int?): Int? {
            if (otherOrder.isEmpty()) return null
            var fallback: Int? = null
            for (step in otherOrder.indices) {
                val index = (otherPointer + step) % otherOrder.size
                val platformId = otherOrder[index]
                if (queues[platformId]?.isEmpty() != false) continue
                if (platformId == avoid) {
                    if (fallback == null) fallback = platformId
                    continue
                }
                otherPointer = index + 1
                return platformId
            }
            return fallback?.also { platformId ->
                otherPointer = otherOrder.indexOf(platformId) + 1
            }
        }

        fun takeFrom(bucket: Bucket, avoid: Int?): T? {
            val platformId = when (bucket) {
                Bucket.YOUTUBE -> youtubeId.takeIf { queues[it]?.isNotEmpty() == true }
                Bucket.TIKTOK -> tiktokId.takeIf { queues[it]?.isNotEmpty() == true }
                Bucket.OTHER -> nextOtherPlatform(avoid)
            } ?: return null
            if (platformId == avoid && platformsWithItems().size > 1) return null
            return queues[platformId]?.removeFirstOrNull()
        }

        // Smooth weighted round-robin. Scores are seeded so the first
        // pick is YouTube (unless the shown prefix ends with YouTube,
        // in which case the no-adjacent rule picks TikTok first and the
        // 4/3/3 counts stay exact over every window of 10).
        val scores = mutableMapOf(
            Bucket.YOUTUBE to 2L,
            Bucket.TIKTOK to 0L,
            Bucket.OTHER to 0L
        )

        /** Platform the next item of [bucket] would come from, if any. */
        fun nextPlatformOf(bucket: Bucket): Int? = when (bucket) {
            Bucket.YOUTUBE -> youtubeId.takeIf { queues[it]?.isNotEmpty() == true }
            Bucket.TIKTOK -> tiktokId.takeIf { queues[it]?.isNotEmpty() == true }
            Bucket.OTHER -> otherOrder.firstOrNull { platformId ->
                queues[platformId]?.isNotEmpty() == true &&
                    platformId != previousPlatformHint
            } ?: otherOrder.firstOrNull { queues[it]?.isNotEmpty() == true }
        }

        val result = ArrayList<T>()
        var previous = previousPlatform
        while (result.size < maxItems && platformsWithItems().isNotEmpty()) {
            previousPlatformHint = previous
            val available = TIE_ORDER.filter { remaining(it) > 0 }
            val totalWeight = available.sumOf { WEIGHTS.getValue(it) }.toLong()
            available.forEach { bucket ->
                scores[bucket] = (scores[bucket] ?: 0L) + WEIGHTS.getValue(bucket)
            }
            // No same-platform adjacency while an alternative exists.
            val candidates = available.filter { bucket ->
                nextPlatformOf(bucket)?.let { it != previous } == true
            }.ifEmpty { available }
            val bucket = candidates.maxWithOrNull(
                compareBy<Bucket> { scores[it] ?: 0L }
                    .thenBy { -TIE_ORDER.indexOf(it) }
            ) ?: break
            scores[bucket] = (scores[bucket] ?: 0L) - totalWeight
            val item = takeFrom(bucket, previous)
                ?: platformsWithItems().firstOrNull()
                    ?.let { queues[it]?.removeFirstOrNull() }
                ?: break
            result += item
            previous = platformOf(item)
        }
        return result
    }
}
