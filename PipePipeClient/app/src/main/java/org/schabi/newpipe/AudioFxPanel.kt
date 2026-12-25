package org.schabi.newpipe

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

@Composable
fun AudioFxPanel(
    audioSessionId: Int,
    onDismiss: () -> Unit
) {
    val engine = remember(audioSessionId) { AudioFxEngine.create(audioSessionId) }
    var masterEnabled by remember(audioSessionId) { mutableStateOf(false) }
    var bassStrength by remember(audioSessionId) { mutableStateOf(0f) }
    var surroundStrength by remember(audioSessionId) { mutableStateOf(0f) }
    var limiterEnabled by remember(audioSessionId) { mutableStateOf(false) }
    var selectedPreset by remember(audioSessionId) { mutableStateOf(AudioFxPreset.FLAT) }
    val bands = remember(engine) { engine?.bands().orEmpty() }

    DisposableEffect(engine) {
        engine?.setEnabled(false)
        onDispose { engine?.close() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Audio DSP", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (engine == null) "No compatible hardware effects are available for this player session."
                    else "Connected to ExoPlayer audio session $audioSessionId",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Hardware effects", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (masterEnabled) "Enabled for this playback session" else "Bypass all Muzik effects",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = masterEnabled,
                        onCheckedChange = {
                            masterEnabled = it
                            engine?.setEnabled(it)
                        },
                        enabled = engine != null
                    )
                }

                Text("Presets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    AudioFxPreset.values().toList().chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { preset ->
                                FilterChip(
                                    selected = selectedPreset == preset,
                                    onClick = {
                                        selectedPreset = preset
                                        engine?.applyPreset(preset)
                                        bassStrength = when (preset) {
                                            AudioFxPreset.FLAT -> 0f
                                            AudioFxPreset.DEEP_BASS -> 68f
                                            AudioFxPreset.CLEAR_VOCALS -> 8f
                                            AudioFxPreset.LO_FI_WARM -> 28f
                                            AudioFxPreset.ANIME_JPOP -> 25f
                                            AudioFxPreset.CLUB_PUNCH -> 82f
                                        }
                                        surroundStrength = when (preset) {
                                            AudioFxPreset.FLAT -> 0f
                                            AudioFxPreset.DEEP_BASS -> 18f
                                            AudioFxPreset.CLEAR_VOCALS -> 12f
                                            AudioFxPreset.LO_FI_WARM -> 8f
                                            AudioFxPreset.ANIME_JPOP -> 22f
                                            AudioFxPreset.CLUB_PUNCH -> 38f
                                        }
                                        if (masterEnabled) engine?.setEnabled(true)
                                    },
                                    enabled = engine != null,
                                    label = { Text(preset.displayName) }
                                )
                            }
                        }
                    }
                }

                Text("Bass boost", fontWeight = FontWeight.SemiBold)
                Text(
                    if (engine?.hasBassBoost == true) "${bassStrength.toInt()}%" else "Not supported by this device",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = bassStrength,
                    onValueChange = {
                        bassStrength = it
                        engine?.setBassStrength(it.toInt())
                    },
                    valueRange = 0f..100f,
                    enabled = masterEnabled && engine?.hasBassBoost == true
                )

                Text("3D virtualizer", fontWeight = FontWeight.SemiBold)
                Text(
                    if (engine?.hasVirtualizer == true) "${surroundStrength.toInt()}%" else "Not supported by this device",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = surroundStrength,
                    onValueChange = {
                        surroundStrength = it
                        engine?.setVirtualizerStrength(it.toInt())
                    },
                    valueRange = 0f..100f,
                    enabled = masterEnabled && engine?.hasVirtualizer == true
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Dynamics limiter", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (engine?.hasLimiter == true) "Android DynamicsProcessing · API 28+"
                            else "Not available on this Android build/device",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = limiterEnabled,
                        onCheckedChange = {
                            limiterEnabled = it
                            engine?.enableLimiter(it)
                        },
                        enabled = masterEnabled && engine?.hasLimiter == true
                    )
                }

                Text("Equalizer bands", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (bands.isEmpty()) {
                    Text(
                        "This device does not expose a controllable multiband equalizer for the active audio session.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    bands.forEach { band ->
                        var value by remember(engine, band.index) {
                            mutableStateOf(band.currentLevelMb.toFloat())
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(formatFrequency(band.centerFrequencyHz), fontWeight = FontWeight.Medium)
                                Text(
                                    "%+.1f dB".format(Locale.ROOT, value / 100f),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Slider(
                                value = value,
                                onValueChange = {
                                    value = it
                                    engine?.setBandLevel(band.index, it.toInt())
                                },
                                valueRange = band.minimumLevelMb.toFloat()..band.maximumLevelMb.toFloat(),
                                enabled = masterEnabled && engine?.hasEqualizer == true
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    engine?.setEnabled(false)
                    masterEnabled = false
                }
            ) { Text("Bypass") }
        }
    )
}

private fun formatFrequency(hz: Int): String =
    if (hz >= 1000) "%.1f kHz".format(Locale.ROOT, hz / 1000f)
    else "$hz Hz"
