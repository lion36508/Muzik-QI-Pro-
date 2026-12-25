package org.schabi.newpipe

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import java.io.File
import java.util.Locale

@Composable
fun DownloadPreferencesPage(modifier: Modifier, onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val audioKey = remember(context) { context.getString(R.string.download_path_audio_key) }
    val videoKey = remember(context) { context.getString(R.string.download_path_video_key) }
    val crossNetworkKey = remember(context) { context.getString(R.string.downloads_cross_network) }
    // The existing Giga service uses downloads_cross_network to decide whether it may
    // continue on a metered network. Keep the new UI and the legacy manager on one policy.
    // The native download manager's metered-network permission is the source of truth.
    // This also migrates installations where the newer standalone flag diverged.
    var wifiOnly by remember {
        mutableStateOf(!preferences.getBoolean(crossNetworkKey, false))
    }
    var threads by remember { mutableStateOf(preferences.getInt("muzik_download_threads", 3).coerceIn(1, 3)) }
    var audioFolder by remember { mutableStateOf(preferences.getString(audioKey, null)) }
    var videoFolder by remember { mutableStateOf(preferences.getString(videoKey, null)) }
    var folderTarget by remember { mutableStateOf("audio") }
    var cacheBytes by remember { mutableStateOf(cacheSize(context.cacheDir)) }
    var clearedBytes by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
                val key = if (folderTarget == "audio") audioKey else videoKey
                preferences.edit().putString(key, uri.toString()).apply()
                if (folderTarget == "audio") audioFolder = uri.toString() else videoFolder = uri.toString()
                error = null
            }.onFailure {
                error = it.localizedMessage ?: "Could not save this storage folder."
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack) { Text("Back") }
            Text("Downloads & storage", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Network policy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Download over Wi-Fi only", fontWeight = FontWeight.Medium)
                        Text(
                            "New Giga missions are blocked on mobile data while this is enabled.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = wifiOnly,
                        onCheckedChange = {
                            wifiOnly = it
                            preferences.edit()
                                .putBoolean("muzik_download_wifi_only", it)
                                .putBoolean(crossNetworkKey, !it)
                                .apply()
                        }
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Transfer threads per download", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Controls the maximum parallel chunk threads used by each new Giga mission.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    (1..3).forEach { count ->
                        FilterChip(
                            selected = threads == count,
                            onClick = {
                                threads = count
                                preferences.edit().putInt("muzik_download_threads", count).apply()
                            },
                            label = { Text("$count") }
                        )
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Storage folders", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Audio destination", fontWeight = FontWeight.Medium)
                Text(
                    audioFolder ?: "Giga default audio folder",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedButton(
                    onClick = {
                        folderTarget = "audio"
                        folderPicker.launch(audioFolder?.let(Uri::parse))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Choose audio folder") }

                Text("Video destination", fontWeight = FontWeight.Medium)
                Text(
                    videoFolder ?: "Giga default video folder",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                OutlinedButton(
                    onClick = {
                        folderTarget = "video"
                        folderPicker.launch(videoFolder?.let(Uri::parse))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Choose video folder") }
                Text(
                    "The selected folder is saved as a persistent Android Storage Access Framework grant.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Cache & temporary files", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Current app cache: ${formatCacheSize(cacheBytes)}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (clearedBytes != null) {
                    Text("Cleared ${formatCacheSize(clearedBytes!!)}", color = MaterialTheme.colorScheme.secondary)
                }
                Button(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Clear thumbnail and temporary cache") }
            }
        }

        if (error != null) {
            Text(error.orEmpty(), color = MaterialTheme.colorScheme.error)
        }
        Text(
            "To scan phone or SD-card media, open Library → Music on this device or Videos on this device.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear app cache?", fontWeight = FontWeight.Bold) },
            text = { Text("This removes temporary app cache files. Your downloads, Room history, playlists and MediaStore files are not deleted.") },
            confirmButton = {
                Button(onClick = {
                    val before = cacheSize(context.cacheDir)
                    runCatching {
                        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                        context.cacheDir.mkdirs()
                    }.onSuccess {
                        clearedBytes = before
                        cacheBytes = cacheSize(context.cacheDir)
                        error = null
                    }.onFailure {
                        error = it.localizedMessage ?: "Could not clear the cache."
                    }
                    showClearConfirm = false
                }) { Text("Clear cache") }
            },
            dismissButton = {
                OutlinedButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

private fun cacheSize(root: File): Long =
    runCatching {
        if (!root.exists()) return@runCatching 0L
        root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }.getOrDefault(0L)

private fun formatCacheSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = listOf("KB", "MB", "GB")
    var value = bytes.toDouble()
    var index = -1
    while (value >= 1024.0 && index < units.lastIndex) {
        value /= 1024.0
        index++
    }
    return "%.1f %s".format(Locale.ROOT, value, units[index.coerceAtLeast(0)])
}
