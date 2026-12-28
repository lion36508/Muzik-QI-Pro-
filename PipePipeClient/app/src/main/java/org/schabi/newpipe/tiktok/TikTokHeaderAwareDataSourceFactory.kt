package org.schabi.newpipe.tiktok

import com.google.android.exoplayer2.ext.okhttp.OkHttpDataSource
import com.google.android.exoplayer2.upstream.DataSource
import com.google.android.exoplayer2.util.UnstableApi
import okhttp3.Call

/**
 * Header-aware ExoPlayer 2.18.x data-source factory for a future approved
 * TikTok resolver. This is an adapter only; the existing PlayerService and
 * YouTube/Bilibili data-source configuration are not changed by this class.
 *
 * Request headers are per resolved item and are never persisted by this class.
 */
@Suppress("DEPRECATION")
@OptIn(UnstableApi::class)
object TikTokHeaderAwareDataSourceFactory {
    fun create(
        callFactory: Call.Factory,
        requestHeaders: Map<String, String>
    ): DataSource.Factory {
        val safeHeaders = requestHeaders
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

        return OkHttpDataSource.Factory(callFactory)
            .setDefaultRequestProperties(safeHeaders)
    }
}
