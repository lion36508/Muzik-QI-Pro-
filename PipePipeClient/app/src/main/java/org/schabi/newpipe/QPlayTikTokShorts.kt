package org.schabi.newpipe

import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * QPlay's TikTok Shorts integration intentionally uses TikTok's official
 * embedded player. It does not scrape or download TikTok media URLs.
 *
 * The standard TikTok Display API returns videos for an OAuth-authorized
 * creator; it is not a global public discovery/search feed. Until QPlay has
 * approved Display API credentials, users can add public share links here.
 */
internal data class TikTokShortEntry(
    val videoId: String,
    val shareUrl: String
)

internal object QPlayTikTokShorts {
    private const val PREFS_NAME = "qplay_tiktok_shorts"
    private const val ENTRIES_KEY = "entries_json"
    private const val MAX_SAVED_ENTRIES = 100

    private val videoIdPattern = Regex("""/(?:video|player/v1)/([0-9]{8,22})(?:[/?#]|$)""")
    private val queryIdPattern = Regex("""[?&](?:item_id|video_id)=([0-9]{8,22})(?:[&#]|$)""")
    private val urlPattern = Regex("""https?://[^\s<>"']+""")
    private val redirectClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    @JvmStatic
    fun isTikTokUrl(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(raw.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return false
        if (!uri.userInfo.isNullOrBlank()) return false
        val host = uri.host?.lowercase() ?: return false
        return host == "tiktok.com" || host.endsWith(".tiktok.com")
    }

    fun load(context: Context): List<TikTokShortEntry> {
        val stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(ENTRIES_KEY, "[]") ?: "[]"
        return runCatching {
            val array = JSONArray(stored)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val id = item.optString("id")
                    val url = item.optString("url")
                    if (id.matches(Regex("[0-9]{8,22}")) && isTikTokUrl(url)) {
                        add(TikTokShortEntry(id, url))
                    }
                }
            }.distinctBy { it.videoId }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, entries: List<TikTokShortEntry>) {
        val array = JSONArray()
        entries.distinctBy { it.videoId }.takeLast(MAX_SAVED_ENTRIES).forEach { entry ->
            array.put(JSONObject().put("id", entry.videoId).put("url", entry.shareUrl))
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(ENTRIES_KEY, array.toString())
            .apply()
    }

    fun remove(context: Context, videoId: String) {
        save(context, load(context).filterNot { it.videoId == videoId })
    }

    /**
     * Accepts canonical public video links and TikTok short-share links.
     * Short links are resolved only through normal HTTPS redirects, then the
     * final TikTok host and numeric video ID are validated again.
     */
    suspend fun addFromShareUrl(context: Context, raw: String): TikTokShortEntry {
        val candidate = urlPattern.find(raw.trim())?.value
            ?.trimEnd('.', ',', ';', ')', ']', '>')
            ?: raw.trim()
        if (!isTikTokUrl(candidate)) {
            throw IllegalArgumentException("Paste a public TikTok video link.")
        }

        val directId = extractVideoId(candidate)
        val resolved = if (directId != null) {
            candidate
        } else {
            withContext(Dispatchers.IO) {
                val request = Request.Builder()
                    .url(candidate)
                    .get()
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                    .header("Range", "bytes=0-0")
                    .build()
                redirectClient.newCall(request).execute().use { response ->
                    response.request.url.toString().also {
                        if (!response.isSuccessful && response.code !in 300..399) {
                            throw IllegalArgumentException(
                                "TikTok did not resolve this share link. Copy the full video link and try again."
                            )
                        }
                    }
                }
            }
        }

        if (!isTikTokUrl(resolved)) {
            throw IllegalArgumentException("The share link did not resolve to a TikTok video.")
        }
        val videoId = extractVideoId(resolved)
            ?: throw IllegalArgumentException(
                "This link does not contain a public TikTok video ID. Use a video post link, not a profile or sound link."
            )
        // Preserve the validated public post/share URL for attribution and reopening.
        // The embed itself uses the numeric post ID, not a fabricated author handle.
        val entry = TikTokShortEntry(videoId, resolved)
        val updated = (load(context).filterNot { it.videoId == videoId } + entry)
            .takeLast(MAX_SAVED_ENTRIES)
        save(context, updated)
        return entry
    }

    private fun extractVideoId(raw: String): String? {
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        val path = uri.path.orEmpty()
        return videoIdPattern.find(path)?.groupValues?.getOrNull(1)
            ?: queryIdPattern.find(uri.query?.let { "?$it" }.orEmpty())?.groupValues?.getOrNull(1)
    }

    fun embedPlayerUrl(entry: TikTokShortEntry): String =
        "https://www.tiktok.com/player/v1/${entry.videoId}" +
            "?autoplay=1&loop=1&controls=1&description=1&music_info=1&rel=0"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun QPlayTikTokShortsPage(
    modifier: Modifier = Modifier,
    onOpenYouTube: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(context) {
        context.getSharedPreferences("qplay_tiktok_shorts", Context.MODE_PRIVATE)
    }
    var entries by remember(context) { mutableStateOf(QPlayTikTokShorts.load(context)) }
    var showAddDialog by remember { mutableStateOf(false) }
    var inputUrl by remember { mutableStateOf("") }
    var addError by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }

    val listener = remember(preferences) {
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "entries_json") entries = QPlayTikTokShorts.load(context)
        }
    }
    DisposableEffect(preferences, listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    Column(modifier = modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = onOpenYouTube) { Text("YouTube Shorts") }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    "TikTok",
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                inputUrl = ""
                addError = null
                showAddDialog = true
            }) { Text("Add link") }
        }

        if (entries.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    "TikTok Shorts",
                    color = androidx.compose.ui.graphics.Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Add a public TikTok video link or share a video to QPlay. Videos play in TikTok's official embedded player.",
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = { showAddDialog = true }) { Text("Add TikTok video") }
            }
        } else {
            val pagerState = rememberPagerState(pageCount = { entries.size })
            VerticalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                beyondViewportPageCount = 0
            ) { page ->
                val entry = entries[page]
                Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
                    if (page == pagerState.currentPage) {
                        TikTokEmbedPlayer(
                            entry = entry,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center).size(30.dp),
                            color = androidx.compose.ui.graphics.Color.White
                        )
                    }

                    Row(
                        modifier = Modifier.align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .background(androidx.compose.ui.graphics.Color(0x99000000))
                            .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "TikTok video",
                                color = androidx.compose.ui.graphics.Color.White,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                entry.shareUrl,
                                color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.76f),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                        IconButton(onClick = {
                            QPlayTikTokShorts.remove(context, entry.videoId)
                            entries = QPlayTikTokShorts.load(context)
                        }) {
                            Icon(
                                androidx.compose.material.icons.Icons.Default.Delete,
                                contentDescription = "Remove TikTok video",
                                tint = androidx.compose.ui.graphics.Color.White
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { if (!adding) showAddDialog = false },
            title = { Text("Add TikTok video") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Paste a public TikTok video URL. Short share links are resolved when TikTok allows the redirect.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = {
                            inputUrl = it
                            addError = null
                        },
                        label = { Text("TikTok video link") },
                        singleLine = true,
                        enabled = !adding
                    )
                    addError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = inputUrl.isNotBlank() && !adding,
                    onClick = {
                        adding = true
                        addError = null
                        scope.launch {
                            runCatching {
                                QPlayTikTokShorts.addFromShareUrl(context, inputUrl)
                            }.onSuccess {
                                entries = QPlayTikTokShorts.load(context)
                                showAddDialog = false
                                inputUrl = ""
                            }.onFailure { failure ->
                                addError = failure.message ?: "Could not add this TikTok video."
                            }
                            adding = false
                        }
                    }
                ) {
                    if (adding) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Text("Add")
                }
            },
            dismissButton = {
                TextButton(enabled = !adding, onClick = { showAddDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TikTokEmbedPlayer(
    entry: TikTokShortEntry,
    modifier: Modifier
) {
    val context = LocalContext.current
    val playerUrl = remember(entry.videoId) { QPlayTikTokShorts.embedPlayerUrl(entry) }
    val webView = remember(entry.videoId) {
        WebView(context).apply {
            setBackgroundColor(AndroidColor.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.loadsImagesAutomatically = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val host = request?.url?.host?.lowercase() ?: return true
                    return !(host == "tiktok.com" || host.endsWith(".tiktok.com"))
                }
            }
            tag = playerUrl
            loadUrl(playerUrl)
        }
    }
    AndroidView(
        factory = { webView },
        modifier = modifier,
        update = { view ->
            if (view.tag != playerUrl) {
                view.tag = playerUrl
                view.loadUrl(playerUrl)
            }
        }
    )
    DisposableEffect(webView) {
        onDispose {
            runCatching {
                webView.stopLoading()
                webView.loadUrl("about:blank")
                webView.removeAllViews()
                webView.destroy()
            }
        }
    }
}
