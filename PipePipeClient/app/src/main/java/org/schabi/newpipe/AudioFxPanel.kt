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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import androidx.preference.PreferenceManager

@Composable
fun AudioFxPanel(
    audioSessionId: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val settingsKey = "muzik_dj_audio_fx"
    val engine = remember(audioSessionId) { AudioFxEngine.create(audioSessionId) }
    var masterEnabled by remember(audioSessionId) {
        mutableStateOf(preferences.getBoolean("$settingsKey.enabled", false))
    }
    var bassStrength by remember(audioSessionId) {
        mutableStateOf(preferences.getInt("$settingsKey.bass", 0).toFloat())
    }
    var surroundStrength by remember(audioSessionId) {
        mutableStateOf(preferences.getInt("$settingsKey.surround", 0).toFloat())
    }
    var limiterEnabled by remember(audioSessionId) {
        mutableStateOf(preferences.getBoolean("$settingsKey.limiter", false))
    }
    var selectedPreset by remember(audioSessionId) {
        mutableStateOf(
            AudioFxPreset.values().firstOrNull {
                it.name == preferences.getString("$settingsKey.preset", AudioFxPreset.FLAT.name)
            } ?: AudioFxPreset.FLAT
        )
    }
    val bands = remember(engine) { engine?.bands().orEmpty() }

    LaunchedEffect(engine, bands) {
        engine?.let { activeEngine ->
            bands.forEach { band ->
                val savedLevel = preferences.getInt(
                    "$settingsKey.band.${band.index}",
                    band.currentLevelMb
                )
                activeEngine.setBandLevel(band.index, savedLevel)
            }
            activeEngine.setBassStrength(bassStrength.toInt())
            activeEngine.setVirtualizerStrength(surroundStrength.toInt())
            activeEngine.enableLimiter(limiterEnabled)
            activeEngine.setEnabled(masterEnabled)
        }
    }

    DisposableEffect(engine) {
        onDispose { engine?.close() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("DJ Audio Studio", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    if (engine == null) "No compatible hardware effects are available for this player session."
                    else "Live DSP controls · ExoPlayer audio session $audioSessionId",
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
                            preferences.edit().putBoolean("$settingsKey.enabled", it).apply()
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
                                        bassStrength = preset.bassBoostPercent.toFloat()
                                        surroundStrength = preset.virtualizerPercent.toFloat()
                                        val settings = preferences.edit()
                                            .putString("$settingsKey.preset", preset.name)
                                            .putInt("$settingsKey.bass", preset.bassBoostPercent)
                                            .putInt("$settingsKey.surround", preset.virtualizerPercent)
                                        engine?.bands().orEmpty().forEach { band ->
                                            settings.putInt(
                                                "$settingsKey.band.${band.index}",
                                                band.currentLevelMb
                                            )
                                        }
                                        settings.apply()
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
                        preferences.edit().putInt("$settingsKey.bass", it.toInt()).apply()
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
                        preferences.edit().putInt("$settingsKey.surround", it.toInt()).apply()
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
                            preferences.edit().putBoolean("$settingsKey.limiter", it).apply()
                            engine?.enableLimiter(it)
                        },
                        enabled = masterEnabled && engine?.hasLimiter == true
                    )
                }

                Text("Frequency mixer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Adjust each frequency band exposed by your Android audio hardware. Supported band counts vary by device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (bands.isEmpty()) {
                    Text(
                        "This device does not expose a controllable multiband equalizer for the active audio session.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    bands.forEach { band ->
                        var value by remember(engine, band.index, selectedPreset) {
                            mutableStateOf(
                                preferences.getInt(
                                    "$settingsKey.band.${band.index}",
                                    band.currentLevelMb
                                ).toFloat()
                            )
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
                                    preferences.edit()
                                        .putInt("$settingsKey.band.${band.index}", it.toInt())
                                        .apply()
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
                    preferences.edit().putBoolean("$settingsKey.enabled", false).apply()
                }
            ) { Text("Bypass") }
        }
    )
}

private fun formatFrequency(hz: Int): String =
    if (hz >= 1000) "%.1f kHz".format(Locale.ROOT, hz / 1000f)
    else "$hz Hz"
