package org.schabi.newpipe

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.ln
import kotlin.math.sqrt

private val DjPanel = Color(0xFF20252D)
private val DjPanelRaised = Color(0xFF303741)
private val DjBlue = Color(0xFF62AFFF)
private val DjGreen = Color(0xFF45D3A8)
private val DjGold = Color(0xFFF1C35A)
private val DjText = Color(0xFFE9EDF2)
private val DjMuted = Color(0xFFAAB3BE)

@Composable
fun AudioFxPanel(
    audioSessionId: Int,
    onDismiss: () -> Unit,
    // DJ presets + jog wheel only in local player (main sound keeps no presets).
    showDjPresets: Boolean = false,
    onJogSeek: ((Long) -> Unit)? = null
) {
    val context = LocalContext.current
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val settingsKey = "muzik_dj_audio_fx"
    // Both players: own 39-band biquad DSP in the audio pipeline (Qiume
    // design). Spectrum = tap on the app's own decoded PCM only, never the
    // microphone; no Visualizer API, no RECORD_AUDIO prompt. DJ presets/jog
    // stay local-only via showDjPresets.
    val useOwnDsp = true
    val engine = remember(audioSessionId) {
        if (useOwnDsp) null else AudioFxEngine.create(audioSessionId)
    }
    val bands = remember(engine) { engine?.bands().orEmpty() }

    var masterEnabled by remember(audioSessionId) {
        mutableStateOf(preferences.getBoolean(settingsKey + ".enabled", false))
    }
    var bassStrength by remember(audioSessionId) {
        mutableStateOf(preferences.getInt(settingsKey + ".bass", 0).toFloat())
    }
    var spaceStrength by remember(audioSessionId) {
        mutableStateOf(preferences.getInt(settingsKey + ".surround", 0).toFloat())
    }
    var trebleStrength by remember(audioSessionId) {
        mutableStateOf(preferences.getInt(settingsKey + ".treble", 50).toFloat())
    }
    // LEVEL rotary 0..100 -> boost 0..300% (100% = unity at rotary 33.3).
    var levelStrength by remember(audioSessionId) {
        mutableStateOf(
            if (preferences.contains(settingsKey + ".boostPercent")) {
                preferences.getInt(settingsKey + ".boostPercent", 100) / 3f
            } else if (preferences.contains(settingsKey + ".level")) {
                // Migrate old -12..+12 dB level onto the boost scale.
                val oldDb = (preferences.getInt(settingsKey + ".level", 50) - 50) / 50f * 12f
                (100f * Math.pow(10.0, oldDb / 20.0).toFloat()).coerceIn(0f, 300f) / 3f
            } else {
                100f / 3f
            }
        )
    }
    val boostPercent = levelStrength * 3f
    val eq12Bands = remember(engine) {
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjEqualizerProcessor.FREQUENCIES_HZ.mapIndexed { index, hz ->
                AudioFxBand(index, hz, -1200, 1200, 0)
            }
        } else {
            engine?.eq12Bands().orEmpty()
        }
    }
    var eq12Levels by remember(engine) {
        mutableStateOf(
            eq12Bands.associate { band ->
                band.index to preferences.getInt(settingsKey + ".eq39." + band.index, 0)
            }
        )
    }
    var limiterEnabled by remember(audioSessionId) {
        mutableStateOf(preferences.getBoolean(settingsKey + ".limiter", false))
    }
    var selectedPreset by remember(audioSessionId) {
        mutableStateOf<AudioFxPreset?>(
            AudioFxPreset.values().firstOrNull {
                it.name == preferences.getString(settingsKey + ".preset", AudioFxPreset.FLAT.name)
            }
        )
    }
    var applyingPreset by remember { mutableStateOf(false) }
    var bandLevels by remember(engine) {
        mutableStateOf(
            bands.associate { band ->
                band.index to preferences.getInt(
                    settingsKey + ".band." + band.index, band.currentLevelMb
                )
            }
        )
    }

    LaunchedEffect(engine, bands) {
        if (useOwnDsp) {
            val dsp = org.schabi.newpipe.dj.DjDspController
            eq12Levels.forEach { (index, level) -> dsp.setBandGainDb(index, level / 100f) }
            dsp.setBassDb(bassStrength / 100f * 12f)
            dsp.setTrebleDb((trebleStrength - 50f) / 50f * 12f)
            dsp.setWiden(1f + spaceStrength / 100f * 0.5f)
            dsp.setBoostPercent(levelStrength * 3f)
            dsp.setMasterEnabled(masterEnabled)
        }
        engine?.let { activeEngine ->
            bandLevels.forEach { (index, level) -> activeEngine.setBandLevel(index, level) }
            if (preferences.contains(settingsKey + ".treble")) {
                val trebleMb = (((trebleStrength - 50f) / 50f) * 1200f).toInt()
                bands.filter { it.centerFrequencyHz >= 2_000 }
                    .forEach { band -> activeEngine.setBandLevel(band.index, trebleMb) }
            }
            eq12Levels.forEach { (index, level) -> activeEngine.setEq12BandLevel(index, level) }
            activeEngine.setBoostPercent(levelStrength * 3f)
            activeEngine.setBassStrength(bassStrength.toInt())
            activeEngine.setVirtualizerStrength(spaceStrength.toInt())
            activeEngine.enableLimiter(limiterEnabled)
            activeEngine.setEnabled(masterEnabled)
        }
    }

    fun saveBand(index: Int, levelMb: Int) {
        val band = bands.firstOrNull { it.index == index } ?: return
        val bounded = levelMb.coerceIn(band.minimumLevelMb, band.maximumLevelMb)
        bandLevels = bandLevels + (index to bounded)
        preferences.edit().putInt(settingsKey + ".band." + index, bounded).apply()
        engine?.setBandLevel(index, bounded)
    }

    fun saveEq12Band(index: Int, levelMb: Int) {
        // Manual fader move = custom curve; no preset chip stays selected.
        if (!applyingPreset) selectedPreset = null
        val bounded = levelMb.coerceIn(-1200, 1200)
        eq12Levels = eq12Levels + (index to bounded)
        preferences.edit().putInt(settingsKey + ".eq39." + index, bounded).apply()
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjDspController.setBandGainDb(index, bounded / 100f)
        } else {
            engine?.setEq12BandLevel(index, bounded)
        }
    }

    fun applyLevel(value: Float) {
        levelStrength = value.coerceIn(0f, 100f)
        preferences.edit().putInt(settingsKey + ".boostPercent", (levelStrength * 3f).toInt()).apply()
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjDspController.setBoostPercent(levelStrength * 3f)
        } else {
            engine?.setBoostPercent(levelStrength * 3f)
        }
    }

    fun applyTreble(value: Float) {
        trebleStrength = value.coerceIn(0f, 100f)
        if (useOwnDsp) {
            // Macro over the top bands; faders keep their own values.
            org.schabi.newpipe.dj.DjDspController.setTrebleDb(
                (trebleStrength - 50f) / 50f * 12f
            )
        } else {
            val gainMb = (((trebleStrength - 50f) / 50f) * 1200f).toInt()
            bands.filter { it.centerFrequencyHz >= 2_000 }.forEach { band ->
                saveBand(band.index, gainMb)
            }
            eq12Bands.filter { it.centerFrequencyHz >= 2_000 }.forEach { band ->
                saveEq12Band(band.index, gainMb)
            }
        }
        preferences.edit().putInt(settingsKey + ".treble", trebleStrength.toInt()).apply()
    }

    fun applyPreset(preset: AudioFxPreset) {
        applyingPreset = true
        selectedPreset = preset
        // One tap must just work: turn the DSP on if it was bypassed.
        if (!masterEnabled) {
            masterEnabled = true
            preferences.edit().putBoolean(settingsKey + ".enabled", true).apply()
        }
        engine?.applyPreset(preset)
        trebleStrength = 50f
        preferences.edit().remove(settingsKey + ".treble").apply()
        bassStrength = preset.bassBoostPercent.toFloat()
        spaceStrength = preset.virtualizerPercent.toFloat()
        preferences.edit()
            .putString(settingsKey + ".preset", preset.name)
            .putInt(settingsKey + ".bass", preset.bassBoostPercent)
            .putInt(settingsKey + ".surround", preset.virtualizerPercent)
            .apply()
        engine?.bands().orEmpty().forEach { band ->
            saveBand(band.index, band.currentLevelMb)
        }
        eq12Bands.forEach { band ->
            val gainDb = if (preset == AudioFxPreset.FLAT) 0f else {
                // Interpolate preset curve across all 39 bands (log-frequency).
                val anchors = preset.gainsDb.sortedBy { it.first }
                val x = ln(band.centerFrequencyHz.toDouble())
                when {
                    anchors.isEmpty() -> 0f
                    x <= ln(anchors.first().first.toDouble()) -> anchors.first().second
                    x >= ln(anchors.last().first.toDouble()) -> anchors.last().second
                    else -> {
                        val hi = anchors.first { ln(it.first.toDouble()) >= x }
                        val lo = anchors.last { ln(it.first.toDouble()) <= x }
                        if (hi.first == lo.first) hi.second else {
                            val t = ((x - ln(lo.first.toDouble())) /
                                (ln(hi.first.toDouble()) - ln(lo.first.toDouble()))).toFloat()
                            lo.second + (hi.second - lo.second) * t
                        }
                    }
                }
            }
            saveEq12Band(band.index, (gainDb * 100f).toInt())
        }
        if (useOwnDsp) {
            val dsp = org.schabi.newpipe.dj.DjDspController
            dsp.setTrebleDb(0f)
            dsp.setBassDb(preset.bassBoostPercent / 100f * 12f)
            dsp.setWiden(1f + preset.virtualizerPercent / 100f * 0.5f)
            dsp.setMasterEnabled(masterEnabled)
        }
        if (masterEnabled) engine?.setEnabled(true)
        applyingPreset = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = DjPanel,
        titleContentColor = DjText,
        textContentColor = DjText,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            "EQUALIZER",
                            color = DjText,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.1.sp
                        )
                        Text(
                            if (useOwnDsp) "OWN DSP  ·  39-BAND BIQUAD"
                            else if (engine == null) "Hardware DSP unavailable"
                            else "HARDWARE DSP  ·  SESSION " + audioSessionId,
                            color = DjMuted,
                            style = MaterialTheme.typography.labelSmall,
                            letterSpacing = 0.7.sp
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (masterEnabled) "DSP ON" else "BYPASS",
                                color = if (masterEnabled) DjGreen else DjMuted,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text("MASTER", color = DjMuted,
                                style = MaterialTheme.typography.labelSmall)
                        }
                        Switch(
                            checked = masterEnabled,
                            onCheckedChange = {
                                masterEnabled = it
                                preferences.edit().putBoolean(settingsKey + ".enabled", it).apply()
                                if (useOwnDsp) {
                                    org.schabi.newpipe.dj.DjDspController.setMasterEnabled(it)
                                } else {
                                    engine?.setEnabled(it)
                                }
                            },
                            enabled = useOwnDsp || (engine != null && (
                                engine.hasEqualizer || engine.hasBassBoost
                                || engine.hasVirtualizer || engine.hasLimiter
                            ))
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = 590.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(13.dp)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF0B1119),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF344252))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "LIVE SPECTRUM",
                                color = DjText,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium,
                                letterSpacing = 1.sp
                            )
                            Text(
                                if (masterEnabled) "DSP ACTIVE" else "DSP BYPASSED",
                                color = if (masterEnabled) DjGreen else DjMuted,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        PcmSpectrumVisualizer()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("20 Hz", color = DjMuted, style = MaterialTheme.typography.labelSmall)
                            Text("MID", color = DjMuted, style = MaterialTheme.typography.labelSmall)
                            Text("20 kHz", color = DjMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = DjPanelRaised,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF354252))
                ) {
                    Column {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 7.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DjRotaryControl(
                            title = "BOOST",
                            value = levelStrength,
                            valueLabel = boostPercent.toInt().toString() + "%",
                            accent = when {
                                boostPercent > 200f -> Color(0xFFFF5252)
                                boostPercent > 130f -> Color(0xFFFFB300)
                                else -> DjGreen
                            },
                            enabled = masterEnabled && (useOwnDsp || engine?.hasLevel == true),
                            onValueChange = { applyLevel(it) }
                        )
                        DjRotaryControl(
                            title = "3D SOUND",
                            value = spaceStrength,
                            valueLabel = spaceStrength.toInt().toString() + "%",
                            accent = DjBlue,
                            enabled = masterEnabled && (useOwnDsp || engine?.hasVirtualizer == true),
                            onValueChange = {
                                spaceStrength = it
                                preferences.edit().putInt(settingsKey + ".surround", it.toInt()).apply()
                                if (useOwnDsp) {
                                    org.schabi.newpipe.dj.DjDspController.setWiden(
                                        1f + it / 100f * 0.5f
                                    )
                                } else {
                                    engine?.setVirtualizerStrength(it.toInt())
                                }
                            }
                        )
                    }
                    if (boostPercent > 130f) {
                        Text(
                            "⚠ Speaker protection ON: limiter + compressor active, " +
                                "deep-bass capped, volume ramps slowly. " +
                                "High boost can still damage hearing/speaker at max volume.",
                            color = Color(0xFFFFB300),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp, horizontal = 7.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DjRotaryControl(
                            title = "BASS",
                            value = bassStrength,
                            valueLabel = bassStrength.toInt().toString() + "%",
                            accent = DjBlue,
                            enabled = masterEnabled && (useOwnDsp || engine?.hasBassBoost == true),
                            onValueChange = {
                                bassStrength = it
                                preferences.edit().putInt(settingsKey + ".bass", it.toInt()).apply()
                                if (useOwnDsp) {
                                    org.schabi.newpipe.dj.DjDspController.setBassDb(
                                        it / 100f * 12f
                                    )
                                } else {
                                    engine?.setBassStrength(it.toInt())
                                }
                            }
                        )
                        DjRotaryControl(
                            title = "TREBLE",
                            value = trebleStrength,
                            valueLabel = "%+.1f dB".format(
                                Locale.ROOT, (trebleStrength - 50f) / 50f * 12f
                            ),
                            accent = DjGold,
                            enabled = masterEnabled && (useOwnDsp || engine?.hasEqualizer == true),
                            onValueChange = { applyTreble(it) }
                        )
                    }
                    }
                }
                if (!useOwnDsp && (engine?.hasBassBoost != true || engine?.hasVirtualizer != true)) {
                    Text(
                        "Some hardware effects are not supported by this phone. Unsupported controls remain disabled.",
                        color = DjMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = DjPanelRaised,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF354252))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "FREQUENCY MIXER",
                                    color = DjText,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleSmall,
                                    letterSpacing = 0.9.sp
                                )
                                Text(
                                    if (useOwnDsp) "39-band own DSP faders (every phone, same sound)"
                                    else if (engine?.has12BandEq == true) "39-band DJ DSP faders" else "Vertical hardware-band faders",
                                    color = DjMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Text(
                                (if (useOwnDsp || engine?.has12BandEq == true) eq12Bands.size else bands.size).toString() + " BANDS",
                                color = DjBlue,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (useOwnDsp || engine?.has12BandEq == true) {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                eq12Bands.forEach { band ->
                                    val group = when {
                                        band.centerFrequencyHz < 250 -> "LOW"
                                        band.centerFrequencyHz < 2000 -> "MID"
                                        band.centerFrequencyHz < 8000 -> "HIGH"
                                        else -> "AIR"
                                    }
                                    if (band.index == 0 || group != when {
                                            eq12Bands[band.index - 1].centerFrequencyHz < 250 -> "LOW"
                                            eq12Bands[band.index - 1].centerFrequencyHz < 2000 -> "MID"
                                            eq12Bands[band.index - 1].centerFrequencyHz < 8000 -> "HIGH"
                                            else -> "AIR"
                                        }) {
                                        Column(
                                            modifier = Modifier.width(30.dp).height(150.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center
                                        ) {
                                            Text(group, color = DjBlue, fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                    DjVerticalFader(
                                        band = band,
                                        levelMb = eq12Levels[band.index] ?: 0,
                                        enabled = masterEnabled,
                                        onLevelChange = { saveEq12Band(band.index, it) }
                                    )
                                }
                            }
                        } else if (bands.isEmpty()) {
                            Text(
                                "This device does not expose a controllable multiband equalizer for this player session.",
                                color = DjMuted,
                                style = MaterialTheme.typography.bodySmall
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                bands.forEach { band ->
                                    val level = bandLevels[band.index] ?: band.currentLevelMb
                                    DjVerticalFader(
                                        band = band,
                                        levelMb = level,
                                        enabled = masterEnabled && engine?.hasEqualizer == true,
                                        onLevelChange = { saveBand(band.index, it) }
                                    )
                                }
                            }
                        }
                    }
                }

                run {
                    Text("EQ MODES · 26 READY · TAP ONE", color = DjText, fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp)
                    Text("Party, Fog, Folk, Bass, Vocal aur baaki modes pehle se set hain. Faders se khud bhi badal sakte ho.",
                        color = DjMuted, style = MaterialTheme.typography.labelSmall)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AudioFxPreset.values().forEach { preset ->
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = { applyPreset(preset) },
                                label = { Text(preset.displayName) },
                                enabled = useOwnDsp || engine != null
                            )
                        }
                    }
                    if (showDjPresets && onJogSeek != null) {
                        DjJogWheel(onJogSeek = onJogSeek)
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = DjPanelRaised
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("DYNAMICS LIMITER", color = DjText, fontWeight = FontWeight.Bold)
                            Text(
                                if (useOwnDsp) "Built into own DSP · auto-headroom + soft clip"
                                else if (engine?.hasLimiter == true) "Peak control · Android DynamicsProcessing"
                                else "Not available on this Android device",
                                color = DjMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Switch(
                            checked = limiterEnabled,
                            onCheckedChange = {
                                limiterEnabled = it
                                preferences.edit().putBoolean(settingsKey + ".limiter", it).apply()
                                engine?.enableLimiter(it)
                            },
                            enabled = !useOwnDsp && masterEnabled && engine?.hasLimiter == true
                        )
                    }
                }
                Text(
                    if (useOwnDsp) "Premium DJ DSP: 39 bands, boost to 300% with compressor + limiter + soft-clip ceiling (-1 dB), speaker protection caps deep bass at high boost. Bypass = untouched audio."
                    else "Changes are applied directly to the active player audio session. Hardware effect availability and band count depend on the phone.",
                    color = DjMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    if (useOwnDsp) {
                        org.schabi.newpipe.dj.DjDspController.setMasterEnabled(false)
                    }
                    engine?.setEnabled(false)
                    masterEnabled = false
                    preferences.edit().putBoolean(settingsKey + ".enabled", false).apply()
                }
            ) { Text("Bypass all") }
        }
    )
}

@Composable
private fun DjRotaryControl(
    title: String,
    value: Float,
    valueLabel: String,
    accent: Color,
    enabled: Boolean,
    onValueChange: (Float) -> Unit
) {
    val currentValue by rememberUpdatedState(value)
    val currentOnValueChange by rememberUpdatedState(onValueChange)
    Column(
        modifier = Modifier.width(142.dp).padding(horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Canvas(
            modifier = Modifier.size(116.dp)
                .pointerInput(enabled) {
                    if (enabled) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            currentOnValueChange((currentValue - dragAmount.y * 0.72f).coerceIn(0f, 100f))
                        }
                    }
                }
                .pointerInput(enabled) {
                    if (enabled) {
                        detectTapGestures { tap ->
                            val direction = if (tap.x > size.width / 2f) 1f else -1f
                            currentOnValueChange((currentValue + direction * 5f).coerceIn(0f, 100f))
                        }
                    }
                }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.40f
            val startAngle = 135f
            val sweepRange = 270f
            val sweep = sweepRange * (value.coerceIn(0f, 100f) / 100f)

            drawCircle(Color(0xFF090D12), radius = radius * 1.22f, center = center)
            drawCircle(
                brush = Brush.linearGradient(
                    listOf(Color(0xFFF5F7FA), Color(0xFF9CA7B2), Color(0xFFE3E7EB), Color(0xFF59636F))
                ),
                radius = radius * 1.12f,
                center = center
            )
            drawCircle(
                color = Color(0xFF515C68),
                radius = radius * 1.04f,
                center = center,
                style = Stroke(2.dp.toPx())
            )
            drawArc(
                color = Color(0xFF455365),
                startAngle = startAngle,
                sweepAngle = sweepRange,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            )
            drawArc(
                color = if (enabled) accent else DjMuted,
                startAngle = startAngle,
                sweepAngle = sweep,
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round)
            )
            for (tick in 0..20) {
                val angle = (startAngle + sweepRange * tick / 20f) * PI / 180.0
                val inner = radius * 0.89f
                val outer = if (tick % 5 == 0) radius * 1.02f else radius * 0.96f
                drawLine(
                    color = DjMuted.copy(alpha = if (tick % 5 == 0) 0.9f else 0.4f),
                    start = Offset(
                        center.x + cos(angle).toFloat() * inner,
                        center.y + sin(angle).toFloat() * inner
                    ),
                    end = Offset(
                        center.x + cos(angle).toFloat() * outer,
                        center.y + sin(angle).toFloat() * outer
                    ),
                    strokeWidth = if (tick % 5 == 0) 2.dp.toPx() else 1.dp.toPx()
                )
            }
            drawCircle(
                brush = Brush.linearGradient(
                    listOf(Color(0xFFFFFFFF), Color(0xFFD9DEE3), Color(0xFF8E99A5), Color(0xFFE9EDF1))
                ),
                radius = radius * 0.91f,
                center = center
            )
            drawCircle(
                color = Color(0xFF6E7882),
                radius = radius * 0.91f,
                center = center,
                style = Stroke(1.dp.toPx())
            )
            drawCircle(
                brush = Brush.linearGradient(
                    listOf(Color(0xFFE7EBEF), Color(0xFF7D8893), Color(0xFFCAD1D8))
                ),
                radius = radius * 0.72f,
                center = center
            )
            drawCircle(
                color = Color(0xFF59636D).copy(alpha = 0.8f),
                radius = radius * 0.72f,
                center = center,
                style = Stroke(1.dp.toPx())
            )
            val pointerAngle = (startAngle + sweep * 0.5f) * PI / 180.0
            drawLine(
                color = if (enabled) accent else DjMuted,
                start = center,
                end = Offset(
                    center.x + cos(pointerAngle).toFloat() * radius * 0.60f,
                    center.y + sin(pointerAngle).toFloat() * radius * 0.60f
                ),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(Color(0xFFD8E1EB), radius = 3.dp.toPx(), center = center)
        }
        Text(title, color = if (enabled) DjText else DjMuted, fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp)
        Text(valueLabel, color = if (enabled) accent else DjMuted,
            fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.titleSmall)
        Text("DRAG TO ADJUST", color = DjMuted, style = MaterialTheme.typography.labelSmall,
            fontSize = 8.sp, letterSpacing = 0.7.sp)
    }
}

@Composable
private fun DjVerticalFader(
    band: AudioFxBand,
    levelMb: Int,
    enabled: Boolean,
    onLevelChange: (Int) -> Unit
) {
    val currentOnLevelChange by rememberUpdatedState(onLevelChange)
    val range = (band.maximumLevelMb - band.minimumLevelMb).coerceAtLeast(1)
    val fraction = ((levelMb - band.minimumLevelMb).toFloat() / range).coerceIn(0f, 1f)
    Column(
        modifier = Modifier.width(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            "%+.1f".format(Locale.ROOT, levelMb / 100f),
            color = if (enabled) DjGold else DjMuted,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold
        )
        Canvas(
            modifier = Modifier.width(42.dp).height(150.dp)
                .pointerInput(enabled, range) {
                    if (enabled) {
                        detectDragGestures(
                            onDragStart = { start ->
                                val f = (1f - start.y / size.height).coerceIn(0f, 1f)
                                currentOnLevelChange((band.minimumLevelMb + f * range).toInt())
                            }
                        ) { change, _ ->
                            change.consume()
                            val f = (1f - change.position.y / size.height).coerceIn(0f, 1f)
                            currentOnLevelChange((band.minimumLevelMb + f * range).toInt())
                        }
                    }
                }
                .pointerInput(enabled, range) {
                    if (enabled) {
                        detectTapGestures { tap ->
                            val f = (1f - tap.y / size.height).coerceIn(0f, 1f)
                            currentOnLevelChange((band.minimumLevelMb + f * range).toInt())
                        }
                    }
                }
        ) {
            val centerX = size.width / 2f
            val top = 7.dp.toPx()
            val bottom = size.height - 7.dp.toPx()
            val trackTop = Offset(centerX, top)
            val trackBottom = Offset(centerX, bottom)
            drawLine(Color(0xFF101720), trackTop, trackBottom, strokeWidth = 7.dp.toPx(), cap = StrokeCap.Round)
            drawLine(Color(0xFF69788A), trackTop, trackBottom, strokeWidth = 1.dp.toPx())
            for (tick in 0..12) {
                val y = top + (bottom - top) * tick / 12f
                val length = if (tick % 3 == 0) 10.dp.toPx() else 5.dp.toPx()
                drawLine(
                    DjMuted.copy(alpha = 0.72f),
                    Offset(centerX - 11.dp.toPx(), y),
                    Offset(centerX - 11.dp.toPx() - length, y),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    DjMuted.copy(alpha = 0.72f),
                    Offset(centerX + 11.dp.toPx(), y),
                    Offset(centerX + 11.dp.toPx() + length, y),
                    strokeWidth = 1.dp.toPx()
                )
            }
            val thumbY = bottom - (bottom - top) * fraction
            drawRoundRect(
                brush = Brush.linearGradient(
                    listOf(Color(0xFFF5F7F9), Color(0xFF9CA6B0), Color(0xFFE5E9ED))
                ),
                topLeft = Offset(centerX - 13.dp.toPx(), thumbY - 8.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(26.dp.toPx(), 16.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
            )
            drawRoundRect(
                color = if (enabled) DjBlue.copy(alpha = 0.9f) else DjMuted,
                topLeft = Offset(centerX - 13.dp.toPx(), thumbY - 8.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(26.dp.toPx(), 16.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()),
                style = Stroke(1.dp.toPx())
            )
            drawLine(
                Color.White.copy(alpha = 0.85f),
                Offset(centerX - 7.dp.toPx(), thumbY - 2.dp.toPx()),
                Offset(centerX + 7.dp.toPx(), thumbY - 2.dp.toPx()),
                strokeWidth = 1.dp.toPx()
            )
        }
        Text(
            formatFrequency(band.centerFrequencyHz),
            color = if (enabled) DjText else DjMuted,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Clip
        )
    }
}

@Composable
private fun DjEqResponseGraph(
    bands: List<AudioFxBand>,
    levels: Map<Int, Int>,
    enabled: Boolean
) {
    Canvas(modifier = Modifier.fillMaxWidth().height(112.dp)) {
        val left = 5.dp.toPx()
        val right = size.width - 5.dp.toPx()
        val top = 5.dp.toPx()
        val bottom = size.height - 5.dp.toPx()
        val chartHeight = bottom - top
        for (line in 0..4) {
            val y = top + chartHeight * line / 4f
            drawLine(
                color = Color(0xFF455365).copy(alpha = 0.48f),
                start = Offset(left, y),
                end = Offset(right, y),
                strokeWidth = 1.dp.toPx()
            )
        }
        for (line in 0..8) {
            val x = left + (right - left) * line / 8f
            drawLine(
                color = Color(0xFF455365).copy(alpha = 0.25f),
                start = Offset(x, top),
                end = Offset(x, bottom),
                strokeWidth = 1.dp.toPx()
            )
        }

        if (bands.isEmpty()) {
            drawLine(
                color = if (enabled) DjBlue else DjMuted,
                start = Offset(left, top + chartHeight / 2f),
                end = Offset(right, top + chartHeight / 2f),
                strokeWidth = 2.dp.toPx()
            )
            return@Canvas
        }

        val maxGain = bands.maxOfOrNull { it.maximumLevelMb }?.coerceAtLeast(1) ?: 1
        val minGain = bands.minOfOrNull { it.minimumLevelMb }?.coerceAtMost(-1) ?: -1
        val span = (maxGain - minGain).coerceAtLeast(1)
        val points = bands.mapIndexed { index, band ->
            val x = if (bands.size == 1) (left + right) / 2f
                else left + (right - left) * index / (bands.size - 1).toFloat()
            val value = if (enabled) levels[band.index] ?: band.currentLevelMb else 0
            val f = ((value - minGain).toFloat() / span).coerceIn(0f, 1f)
            Offset(x, bottom - chartHeight * f)
        }
        val curve = Path().apply {
            points.forEachIndexed { index, point ->
                if (index == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
            }
        }
        points.forEachIndexed { index, point ->
            val bandColor = when (index % 3) {
                0 -> DjBlue
                1 -> DjGreen
                else -> DjGold
            }
            drawLine(
                color = bandColor.copy(alpha = if (enabled) 0.78f else 0.3f),
                start = Offset(point.x, bottom),
                end = point,
                strokeWidth = 5.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        drawPath(
            path = curve,
            color = if (enabled) DjGreen else DjMuted,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
        )
        points.forEach { point ->
            drawCircle(
                color = if (enabled) DjGold else DjMuted,
                radius = 3.dp.toPx(),
                center = point
            )
        }
    }
}

private fun formatFrequency(hz: Int): String =
    if (hz >= 1000) "%.1f kHz".format(Locale.ROOT, hz / 1000f)
    else "$hz Hz"

/**
 * Spectrum from the PCM flowing through the own DSP processor (post-EQ tap).
 * No Visualizer API, no RECORD_AUDIO permission. FFT runs only while this
 * composable is on screen (~30 fps); leaving the panel stops tap + FFT.
 */
@Composable
private fun PcmSpectrumVisualizer() {
    val bars = remember { FloatArray(org.schabi.newpipe.dj.DjSpectrumAnalyzer.BAR_COUNT) }
    var spectrumFrame by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        org.schabi.newpipe.dj.DjDspController.setSpectrumTapEnabled(true)
        onDispose {
            org.schabi.newpipe.dj.DjDspController.setSpectrumTapEnabled(false)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            org.schabi.newpipe.dj.DjDspController.processor?.spectrum?.computeBars(bars)
            spectrumFrame++
            kotlinx.coroutines.delay(33)
        }
    }
    Canvas(modifier = Modifier.fillMaxWidth().height(112.dp)) {
        @Suppress("UNUSED_EXPRESSION") spectrumFrame
        val barCount = bars.size
        val slot = size.width / barCount
        val barWidth = slot * 0.62f
        bars.forEachIndexed { index, value ->
            val x = slot * index + (slot - barWidth) / 2f
            val segments = 14
            val lit = (value * segments).toInt()
            for (segment in 0 until segments) {
                val segmentHeight = size.height / segments
                val y = size.height - segmentHeight * (segment + 1)
                val color = when {
                    segment >= segments - 2 -> Color(0xFFFF5252)
                    segment >= segments - 5 -> DjGold
                    else -> DjGreen
                }
                drawRoundRect(
                    color = if (segment < lit) color else color.copy(alpha = 0.13f),
                    topLeft = Offset(x, y + 1f),
                    size = androidx.compose.ui.geometry.Size(barWidth, segmentHeight - 2f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f, 2f)
                )
            }
        }
    }
}

/** DJ jog wheel: circular drag scrubs playback (full turn = 30 seconds). */
@Composable
private fun DjJogWheel(onJogSeek: (Long) -> Unit) {
    var rotation by remember { mutableStateOf(0f) }
    var lastAngle by remember { mutableStateOf<Float?>(null) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Canvas(
            modifier = Modifier.size(150.dp).pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        lastAngle = kotlin.math.atan2(
                            offset.y - size.height / 2f, offset.x - size.width / 2f
                        )
                    },
                    onDragEnd = { lastAngle = null },
                    onDragCancel = { lastAngle = null }
                ) { change, _ ->
                    change.consume()
                    val angle = kotlin.math.atan2(
                        change.position.y - size.height / 2f,
                        change.position.x - size.width / 2f
                    )
                    val previous = lastAngle
                    if (previous != null) {
                        var delta = angle - previous
                        if (delta > PI) delta -= (2 * PI).toFloat()
                        if (delta < -PI) delta += (2 * PI).toFloat()
                        rotation += delta
                        onJogSeek((delta / (2 * PI) * 30_000).toLong())
                    }
                    lastAngle = angle
                }
            }
        ) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.46f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF3A4552), Color(0xFF141A21), Color(0xFF05080C))
                ), radius = radius, center = center
            )
            drawCircle(DjBlue, radius = radius, center = center, style = Stroke(3.dp.toPx()))
            drawCircle(Color(0xFF0B1119), radius = radius * 0.62f, center = center)
            drawCircle(DjMuted, radius = radius * 0.62f, center = center, style = Stroke(1.dp.toPx()))
            for (tick in 0 until 24) {
                val a = rotation + tick * (2 * PI / 24).toFloat()
                drawLine(
                    if (tick % 6 == 0) DjGold else DjMuted,
                    Offset(center.x + cos(a.toDouble()).toFloat() * radius * 0.78f,
                        center.y + sin(a.toDouble()).toFloat() * radius * 0.78f),
                    Offset(center.x + cos(a.toDouble()).toFloat() * radius * 0.92f,
                        center.y + sin(a.toDouble()).toFloat() * radius * 0.92f),
                    strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                )
            }
            drawCircle(DjGreen, radius = 5.dp.toPx(),
                center = Offset(center.x + cos(rotation.toDouble()).toFloat() * radius * 0.4f,
                    center.y + sin(rotation.toDouble()).toFloat() * radius * 0.4f))
        }
        Text("DJ JOG WHEEL · drag in circle to scrub", color = DjMuted,
            style = MaterialTheme.typography.labelSmall)
    }
}
