package org.schabi.newpipe.player.helper

import android.content.Context
import android.util.Log
import com.google.android.exoplayer2.database.StandaloneDatabaseProvider
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.upstream.DefaultDataSource
import com.google.android.exoplayer2.upstream.FileDataSource
import com.google.android.exoplayer2.upstream.TransferListener
import com.google.android.exoplayer2.upstream.cache.CacheDataSink
import com.google.android.exoplayer2.upstream.cache.CacheDataSource
import com.google.android.exoplayer2.upstream.cache.CacheKeyFactory
import com.google.android.exoplayer2.ext.okhttp.OkHttpDataSource
import com.google.android.exoplayer2.upstream.DataSpec
import com.google.android.exoplayer2.upstream.DefaultHttpDataSource
import com.google.android.exoplayer2.upstream.cache.CacheWriter
import android.net.Uri
import com.google.android.exoplayer2.upstream.cache.LeastRecentlyUsedCacheEvictor
import com.google.android.exoplayer2.upstream.cache.SimpleCache
import org.schabi.newpipe.DownloaderImpl
import java.io.File
import java.io.IOException

/**
 * Disk-cached [DataSource.Factory] around a fixed [upstream].
 *
 * The upstream is fully configured by the caller (user agent, headers); this class never
 * modifies it, so one playback's request headers cannot leak into another.
 */
class CacheFactory(
    private val context: Context,
    private val transferListener: TransferListener?,
    private val upstream: DataSource.Factory,
    private val cacheKeyFactory: CacheKeyFactory? = null,
) : DataSource.Factory {

    private val cache: SimpleCache = obtainCache(context)
    private val maxFileSize: Long = PlayerHelper.getPreferredFileSize()

    override fun createDataSource(): DataSource {
        val upstreamSource = DefaultDataSource.Factory(context, upstream)
            .apply { transferListener?.let { setTransferListener(it) } }
            .createDataSource()
        return CacheDataSource(
            cache,
            upstreamSource,
            FileDataSource(),
            CacheDataSink(cache, maxFileSize),
            CACHE_FLAGS,
            null,
            cacheKeyFactory,
        )
    }

    companion object {
        private const val TAG = "CacheFactory"
        private const val CACHE_FOLDER_NAME = "exoplayer"
        private const val DEFAULT_PRELOAD_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        private const val CACHE_FLAGS = CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR

        private var sharedCache: SimpleCache? = null

        @Synchronized
        private fun obtainCache(context: Context): SimpleCache {
            sharedCache?.let { return it }
            val cacheParent = context.externalCacheDir ?: context.cacheDir
            val cacheDir = File(cacheParent, CACHE_FOLDER_NAME)
            if (!cacheDir.exists()) {
                cacheDir.mkdirs()
            }
            val evictor = LeastRecentlyUsedCacheEvictor(PlayerHelper.getPreferredCacheSize())
            val created = try {
                SimpleCache(cacheDir, evictor, StandaloneDatabaseProvider(context)).also {
                    Log.d(TAG, "initExoPlayerCache: cacheDir = ${cacheDir.absolutePath}")
                }
            } catch (e: Exception) {
                clearCacheFolderLock(cacheDir)
                SimpleCache(cacheDir, evictor, StandaloneDatabaseProvider(context))
            }
            sharedCache = created
            return created
        }

        private fun clearCacheFolderLock(cacheDir: File) {
            try {
                val method = SimpleCache::class.java
                    .getDeclaredMethod("unlockFolder", File::class.java)
                method.isAccessible = true
                method.invoke(null, cacheDir)
            } catch (e: Exception) {
                Log.w(TAG, "Could not unlock cache folder", e)
            }
        }

        /**
         * Preloads the first [bytes] of [url] into the shared player cache
         * (Shorts pipeline: next ~30%, next+1 ~20%). Blocking; call on IO.
         * [onWriter] exposes the writer so the caller can cancel far items.
         *
         * [cacheKey] MUST be a key playback will use. Playback keys
         * differ by path: ProgressiveMediaSource reads under the
         * MediaItem customCacheKey (PlayerHelper.cacheKeyOf(info,
         * stream); canonical URL for TikTok), while DashMediaSource
         * ignores customCacheKey and reads under the plain segment URL
         * (DashUtil.resolveCacheKey). YouTube/Bilibili Shorts usually
         * play via a generated DASH manifest but can fall back to
         * progressive, so callers pass both keys: bytes are downloaded
         * once under [cacheKey] and the cached spans are duplicated
         * locally under [alsoCacheKeys] (no second network fetch).
         * [headers] must likewise match playback's request headers, or
         * hotlink-protected CDNs (Bilibili/TikTok) refuse the preload.
         * Already-cached ranges are skipped, so re-preloading at a higher
         * fraction resumes from the cached bytes instead of restarting.
         *
         * Returns the number of bytes verified cached under [cacheKey]
         * in [0, bytes) after the write (0 if the response was rejected,
         * e.g. an HTML error/challenge page instead of media), so callers
         * never mark a preload complete on unverified bytes. A short
         * stream legitimately returns less than [bytes].
         */
        @JvmStatic
        @JvmOverloads
        fun preloadBytes(
            context: Context,
            url: String,
            bytes: Long,
            cacheKey: String? = null,
            headers: Map<String, String> = emptyMap(),
            alsoCacheKeys: List<String> = emptyList(),
            onWriter: (CacheWriter) -> Unit = {}
        ): Long {
            if (url.isEmpty() || bytes <= 0L) return 0L
            val key = cacheKey?.takeIf { it.isNotBlank() } ?: url
            val cache = obtainCache(context)
            if (cache.getCachedLength(key, 0L, bytes) >= bytes) {
                Log.d(TAG, "Preload already cached: $bytes bytes for $key")
                alsoCacheKeys.forEach { duplicateCachedRange(cache, key, it, bytes) }
                return bytes
            }
            var userAgent = DEFAULT_PRELOAD_USER_AGENT
            val properties = HashMap<String, String>()
            for ((name, value) in headers) {
                if (value.isBlank() || '\r' in value || '\n' in value) continue
                if (name.equals("User-Agent", ignoreCase = true)) {
                    userAgent = value
                } else {
                    properties[name] = value
                }
            }
            val sharedClient = runCatching { DownloaderImpl.getInstance()?.client }.getOrNull()
            val httpUpstream = if (sharedClient != null) {
                OkHttpDataSource.Factory(sharedClient)
                    .setUserAgent(userAgent)
                    .setDefaultRequestProperties(properties)
                    .createDataSource()
            } else {
                DefaultHttpDataSource.Factory()
                    .setUserAgent(userAgent)
                    .setDefaultRequestProperties(properties)
                    .setConnectTimeoutMs(8_000)
                    .setReadTimeoutMs(15_000)
                    .setAllowCrossProtocolRedirects(true)
                    .createDataSource()
            }
            // A hotlink/challenge refusal often answers 200 text/html;
            // caching that page under the media key poisons playback
            // (the player then fails on HTML bytes). Reject non-media
            // content types before any byte reaches the cache. Missing
            // or generic (octet-stream) types are allowed: several CDNs
            // serve real media that way.
            val upstream = object : DataSource by httpUpstream {
                override fun open(dataSpec: DataSpec): Long {
                    val length = httpUpstream.open(dataSpec)
                    val contentType = httpUpstream.responseHeaders.entries
                        .firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                        ?.value?.firstOrNull()?.lowercase()
                    if (contentType != null &&
                        (contentType.startsWith("text/html") ||
                            contentType.startsWith("application/xhtml"))
                    ) {
                        runCatching { httpUpstream.close() }
                        throw IOException(
                            "Preload rejected non-media content type: $contentType"
                        )
                    }
                    return length
                }
            }
            val dataSource = CacheDataSource(
                cache, upstream, FileDataSource(),
                CacheDataSink(cache, PlayerHelper.getPreferredFileSize()),
                CACHE_FLAGS, null, null
            )
            val spec = DataSpec.Builder()
                .setUri(Uri.parse(url))
                .setPosition(0L)
                .setLength(bytes)
                .setKey(key)
                .build()
            val writer = CacheWriter(dataSource, spec, null, null)
            onWriter(writer)
            writer.cache()
            // Verify what actually landed on disk (short stream, early
            // EOF, eviction) instead of trusting the requested length.
            val verified = cache.getCachedLength(key, 0L, bytes)
            if (verified < bytes) {
                Log.w(
                    TAG,
                    "Preload short: verified $verified of $bytes bytes for $key"
                )
            }
            if (verified > 0L) {
                alsoCacheKeys.forEach {
                    duplicateCachedRange(cache, key, it, verified)
                }
            }
            return verified
        }

        /** Copy cached spans [0, bytes) from one key to another, locally. */
        private fun duplicateCachedRange(
            cache: SimpleCache,
            fromKey: String,
            toKey: String,
            bytes: Long
        ) {
            if (fromKey == toKey || toKey.isBlank()) return
            runCatching {
                if (cache.getCachedLength(toKey, 0L, bytes) >= bytes) return
                for (span in cache.getCachedSpans(fromKey)) {
                    if (!span.isCached || span.position >= bytes) continue
                    val length = minOf(span.length, bytes - span.position)
                    if (length <= 0L) continue
                    if (cache.getCachedLength(toKey, span.position, length) >= length) {
                        continue
                    }
                    val source = span.file ?: continue
                    val target = cache.startFile(toKey, span.position, length)
                    try {
                        var copied = 0L
                        source.inputStream().use { input ->
                            target.outputStream().use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var remaining = length
                                while (remaining > 0) {
                                    val read = input.read(
                                        buffer, 0,
                                        minOf(buffer.size.toLong(), remaining).toInt()
                                    )
                                    if (read < 0) break
                                    output.write(buffer, 0, read)
                                    remaining -= read
                                    copied += read
                                }
                            }
                        }
                        // Commit only bytes actually copied: claiming the
                        // full span length when the source file was short
                        // (truncated/evicted) registers phantom cached
                        // bytes the player then tries to read.
                        if (copied > 0L) {
                            cache.commitFile(target, copied)
                        } else {
                            runCatching { target.delete() }
                        }
                    } catch (failure: Exception) {
                        runCatching { target.delete() }
                        throw failure
                    }
                }
            }.onFailure { failure ->
                Log.w(TAG, "Could not duplicate cache range to $toKey", failure)
            }
        }

        /** Bytes already cached under [cacheKey] in [0, length). */
        @JvmStatic
        fun cachedBytes(context: Context, cacheKey: String, length: Long): Long =
            runCatching {
                obtainCache(context).getCachedLength(cacheKey, 0L, length)
            }.getOrDefault(0L)

        /** Clears media entries without destroying the process; used by cold-cache benchmarks. */
        @JvmStatic
        @Synchronized
        @Throws(IOException::class)
        fun clearMediaCache() {
            val cache = sharedCache ?: return
            for (key in HashSet(cache.keys)) {
                cache.removeResource(key)
            }
        }
    }
}
