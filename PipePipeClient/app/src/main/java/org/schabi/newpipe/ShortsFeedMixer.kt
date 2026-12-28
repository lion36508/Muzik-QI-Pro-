package org.schabi.newpipe

/**
 * A provider-aware, weighted interleaver for one vertical Shorts feed.
 *
 * Weights are targets, not promises: when a source is unavailable or has no
 * eligible items, its share is redistributed among the sources that do have
 * items. Input order inside each provider is preserved.
 */
internal data class ShortsFeedSource<T>(
    val id: String,
    val weight: Int,
    val items: List<T>
)

internal object ShortsFeedMixer {
    /**
     * Smooth weighted round-robin. The default product target is 50/20/30:
     * TikTok / YouTube / all other native providers.
     */
    fun <T> mix(
        sources: List<ShortsFeedSource<T>>,
        keyOf: (T) -> String,
        maxItems: Int = Int.MAX_VALUE
    ): List<T> {
        if (maxItems <= 0) return emptyList()

        val uniqueSources = sources
            .filter { it.id.isNotBlank() && it.weight > 0 && it.items.isNotEmpty() }
            .groupBy { it.id }
            .map { (id, grouped) ->
                ShortsFeedSource(
                    id = id,
                    weight = grouped.sumOf { it.weight },
                    items = grouped.flatMap { it.items }
                )
            }
        if (uniqueSources.isEmpty()) return emptyList()

        val indexes = uniqueSources.associate { it.id to 0 }.toMutableMap()
        val scores = uniqueSources.associate { it.id to 0L }.toMutableMap()
        val result = ArrayList<T>(minOf(maxItems, uniqueSources.sumOf { it.items.size }))
        val seen = HashSet<String>()

        while (result.size < maxItems) {
            val available = uniqueSources.filter { source ->
                (indexes[source.id] ?: 0) < source.items.size
            }
            if (available.isEmpty()) break

            val totalWeight = available.sumOf { it.weight }.toLong()
            available.forEach { source ->
                scores[source.id] = (scores[source.id] ?: 0L) + source.weight
            }

            // Keep the first source on ties for deterministic paging/tests.
            var selected = available.first()
            for (candidate in available.drop(1)) {
                if ((scores[candidate.id] ?: 0L) > (scores[selected.id] ?: 0L)) {
                    selected = candidate
                }
            }
            scores[selected.id] = (scores[selected.id] ?: 0L) - totalWeight

            val index = indexes[selected.id] ?: 0
            val item = selected.items[index]
            indexes[selected.id] = index + 1
            if (seen.add(keyOf(item))) result += item
        }

        return result
    }
}
