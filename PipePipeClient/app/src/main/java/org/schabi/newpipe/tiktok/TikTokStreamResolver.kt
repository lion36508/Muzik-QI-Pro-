package org.schabi.newpipe.tiktok

import java.net.URI

/**
 * Metadata-only candidate supplied by an explicitly configured/authorized
 * source. This interface does not discover a public For You feed.
 */
data class TikTokVideoCandidate(
    val id: String,
    val canonicalUrl: String,
    val title: String,
    val creator: String,
    val thumbnailUrl: String?,
    val durationSeconds: Int? = null
)

/**
 * A native media result. The resolver must return a real HTTPS stream URL;
 * null means the item is not playable and it must not enter the Shorts feed.
 *
 * No unofficial extractor implementation is bundled in QPlay.
 */
data class TikTokResolvedStream(
    val mediaUri: URI,
    val requestHeaders: Map<String, String> = emptyMap(),
    val isHls: Boolean = false,
    val title: String? = null,
    val creator: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Int? = null
)

data class TikTokPlayableShort(
    val id: String,
    val canonicalUrl: String,
    val title: String,
    val creator: String,
    val thumbnailUrl: String?,
    val mediaUri: URI,
    val requestHeaders: Map<String, String>,
    val durationSeconds: Int? = null,
    val isHls: Boolean = false
)

/** Candidate metadata source, such as a future user-authorized official API adapter. */
fun interface TikTokCandidateSource {
    suspend fun loadCandidates(): List<TikTokVideoCandidate>
}

/**
 * Deliberately an interface only. Official TikTok Display API metadata does
 * not provide a global Shorts discovery feed or a native media stream URL.
 */
fun interface TikTokStreamResolver {
    suspend fun resolve(candidate: TikTokVideoCandidate): TikTokResolvedStream?
}

/** Safe default until a compliant candidate source has been configured. */
object EmptyTikTokCandidateSource : TikTokCandidateSource {
    override suspend fun loadCandidates(): List<TikTokVideoCandidate> = emptyList()
}
