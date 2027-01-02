package org.schabi.newpipe

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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
    // Both players: own 39-band biquad DSP in the audio pipeline. Spectrum =
    // tap on the app's own decoded PCM only, never the microphone; no
    // Visualizer API, no RECORD_AUDIO prompt. DJ presets/jog stay local-only
    // via showDjPresets.
    val useOwnDsp = true
    val engine = remember(audioSessionId) {
        if (useOwnDsp) null else AudioFxEngine.create(audioSessionId)
    }
    val bands = remember(engine) { engine?.bands().orEmpty() }

    // SMART AUTO management, default ON (2026-12-28 redesign after Bikash's
    // device video: overlapped MASTER/toggle, clipped "39 BANDS", cramped
    // knobs, faders jumping +12/-12, no smart handling). Smart = auto DSP
    // on/off, soft-limited smoothed gains, capped macros, loudness-first
    // boost (never pulled down), peak limiter + noise guard always armed.
    var smartEnabled by remember(audioSessionId) {
        mutableStateOf(preferences.getBoolean(settingsKey + ".smart", true))
    }
    var manualExpanded by remember { mutableStateOf(false) }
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

    // ---- Smart status shown to the user (same DjSmartManager maths the
    // processor runs, so display and sound can never disagree) ----
    val bassDbNow = bassStrength / 100f * 6f
    val trebleDbNow = (trebleStrength - 50f) / 50f * 6f
    val rawBandDb = FloatArray(eq12Bands.size) { (eq12Levels[it] ?: 0) / 100f }
    val hasEffect = org.schabi.newpipe.dj.DjSmartManager.hasAudibleEffect(
        rawBandDb, bassDbNow, trebleDbNow,
        1f + spaceStrength / 100f * 0.35f, boostPercent
    )
    val effectiveGainsDb = FloatArray(eq12Bands.size) { i ->
        val hz = eq12Bands[i].centerFrequencyHz.toDouble()
        val bassWeight = when {
            hz <= 100.0 -> 1f
            hz >= 500.0 -> 0f
            else -> (ln(500.0 / hz) / ln(5.0)).toFloat()
        }
        val trebleWeight = when {
            hz >= 8000.0 -> 1f
            hz <= 2000.0 -> 0f
            else -> (ln(hz / 2000.0) / ln(4.0)).toFloat()
        }
        org.schabi.newpipe.dj.DjSmartManager.softLimitGainDb(
            org.schabi.newpipe.dj.DjSmartManager.smoothedBandGainDb(rawBandDb, i, smartEnabled) +
                org.schabi.newpipe.dj.DjSmartManager.managedMacroDb(bassDbNow, smartEnabled) * bassWeight +
                org.schabi.newpipe.dj.DjSmartManager.managedMacroDb(trebleDbNow, smartEnabled) * trebleWeight,
            smartEnabled
        )
    }
    val stackedPeakDb = org.schabi.newpipe.dj.DjSmartManager.stackedPeakDb(effectiveGainsDb)
    val managedBoostPercent = org.schabi.newpipe.dj.DjSmartManager.managedBoostPercent(
        boostPercent, stackedPeakDb, smartEnabled
    )
    // Gain staging (2026-12-31): effective is boost minus auto-headroom
    // plus capped makeup (DjGainStaging, same maths the processor runs),
    // so the readout matches the sound and moves continuously with the
    // bass/treble/boost controls instead of dipping at boost 100%.
    val maxBandGainDb = effectiveGainsDb.maxOrNull() ?: 0f
    val widenNow = 1f + spaceStrength / 100f * 0.35f
    val effectiveBoostPercent = org.schabi.newpipe.dj.DjGainStaging
        .effectiveBoostPercent(managedBoostPercent, stackedPeakDb, maxBandGainDb, widenNow)
    val effectiveBoostDb = org.schabi.newpipe.dj.DjGainStaging
        .broadbandGainDb(managedBoostPercent, stackedPeakDb, maxBandGainDb, widenNow)
    val dspLabel = when {
        !masterEnabled -> "BYPASS"
        hasEffect -> "DSP ON"
        else -> "AUTO BYPASS"
    }

    fun setMaster(enabled: Boolean) {
        masterEnabled = enabled
        preferences.edit().putBoolean(settingsKey + ".enabled", enabled).apply()
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjDspController.setMasterEnabled(enabled)
        } else {
            engine?.setEnabled(enabled)
        }
    }

    // Automatic DSP on/off: in Smart mode any control leaving neutral turns
    // the DSP on by itself, and returning everything to flat/neutral
    // auto-bypasses it. The user never has to hunt for a master switch.
    fun syncAutoDsp(effectPresent: Boolean, smart: Boolean? = null) {
        if ((smart ?: smartEnabled) && masterEnabled != effectPresent) {
            setMaster(effectPresent)
        }
    }

    fun effectWith(
        levels: Map<Int, Int>? = null,
        bass: Float? = null,
        treble: Float? = null,
        space: Float? = null,
        boost: Float? = null
    ): Boolean {
        val useLevels = levels ?: eq12Levels
        return org.schabi.newpipe.dj.DjSmartManager.hasAudibleEffect(
            FloatArray(eq12Bands.size) { (useLevels[it] ?: 0) / 100f },
            (bass ?: bassStrength) / 100f * 6f,
            ((treble ?: trebleStrength) - 50f) / 50f * 6f,
            1f + (space ?: spaceStrength) / 100f * 0.35f,
            boost ?: boostPercent
        )
    }

    LaunchedEffect(engine, bands) {
        if (useOwnDsp) {
            val dsp = org.schabi.newpipe.dj.DjDspController
            dsp.setSmartMode(smartEnabled)
            dsp.setAllBandGainsDb(
                FloatArray(eq12Bands.size) { i -> (eq12Levels[i] ?: 0) / 100f }
            )
            dsp.setBassDb(bassStrength / 100f * 6f)
            dsp.setTrebleDb((trebleStrength - 50f) / 50f * 6f)
            dsp.setWiden(1f + spaceStrength / 100f * 0.35f)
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
        val updated = eq12Levels + (index to bounded)
        eq12Levels = updated
        preferences.edit().putInt(settingsKey + ".eq39." + index, bounded).apply()
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjDspController.setBandGainDb(index, bounded / 100f)
        } else {
            engine?.setEq12BandLevel(index, bounded)
        }
        if (!applyingPreset) syncAutoDsp(effectWith(levels = updated))
    }

    fun applyLevel(value: Float) {
        levelStrength = value.coerceIn(0f, 100f)
        preferences.edit().putInt(settingsKey + ".boostPercent", (levelStrength * 3f).toInt()).apply()
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjDspController.setBoostPercent(levelStrength * 3f)
        } else {
            engine?.setBoostPercent(levelStrength * 3f)
        }
        syncAutoDsp(effectWith(boost = levelStrength * 3f))
    }

    fun applyBass(value: Float) {
        bassStrength = value.coerceIn(0f, 100f)
        preferences.edit().putInt(settingsKey + ".bass", bassStrength.toInt()).apply()
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjDspController.setBassDb(bassStrength / 100f * 6f)
        } else {
            engine?.setBassStrength(bassStrength.toInt())
        }
        syncAutoDsp(effectWith(bass = bassStrength))
    }

    fun applySpace(value: Float) {
        spaceStrength = value.coerceIn(0f, 100f)
        preferences.edit().putInt(settingsKey + ".surround", spaceStrength.toInt()).apply()
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjDspController.setWiden(1f + spaceStrength / 100f * 0.35f)
        } else {
            engine?.setVirtualizerStrength(spaceStrength.toInt())
        }
        syncAutoDsp(effectWith(space = spaceStrength))
    }

    fun applyTreble(value: Float) {
        trebleStrength = value.coerceIn(0f, 100f)
        if (useOwnDsp) {
            org.schabi.newpipe.dj.DjDspController.setTrebleDb(
                (trebleStrength - 50f) / 50f * 6f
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
        syncAutoDsp(effectWith(treble = trebleStrength))
    }

    fun applyPreset(preset: AudioFxPreset) {
        applyingPreset = true
        selectedPreset = preset
        // One tap must just work: turn the DSP on if it was bypassed.
        if (!masterEnabled && preset != AudioFxPreset.FLAT) {
            setMaster(true)
        }
        engine?.applyPreset(preset)
        trebleStrength = 50f
        // Preset curve already includes the tuned bass balance; don't double-stack
        // the bass macro on top (which previously triggered heavy headroom pullback).
        bassStrength = 0f
        spaceStrength = preset.virtualizerPercent.toFloat()
        val editor = preferences.edit()
            .putString(settingsKey + ".preset", preset.name)
            .remove(settingsKey + ".treble")
            .putInt(settingsKey + ".bass", 0)
            .putInt(settingsKey + ".surround", preset.virtualizerPercent)
        if (preset == AudioFxPreset.FLAT) {
            levelStrength = 100f / 3f
            editor.putInt(settingsKey + ".boostPercent", 100)
            if (useOwnDsp) org.schabi.newpipe.dj.DjDspController.setBoostPercent(100f)
            else engine?.setBoostPercent(100f)
        }
        engine?.bands().orEmpty().forEach { band ->
            saveBand(band.index, band.currentLevelMb)
        }
        val anchors = preset.gainsDb.sortedBy { it.first }
        val updatedMap = HashMap<Int, Int>(eq12Bands.size)
        val gainsDb = FloatArray(eq12Bands.size)
        eq12Bands.forEach { band ->
            val gainDb = if (preset == AudioFxPreset.FLAT || anchors.isEmpty()) 0f else {
                val x = ln(band.centerFrequencyHz.toDouble())
                when {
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
            val boundedMb = (gainDb * 100f).toInt().coerceIn(-1200, 1200)
            updatedMap[band.index] = boundedMb
            if (band.index in gainsDb.indices) gainsDb[band.index] = boundedMb / 100f
            editor.putInt(settingsKey + ".eq39." + band.index, boundedMb)
            if (!useOwnDsp) engine?.setEq12BandLevel(band.index, boundedMb)
        }
        editor.apply()
        eq12Levels = updatedMap
        if (useOwnDsp) {
            val dsp = org.schabi.newpipe.dj.DjDspController
            dsp.setAllBandGainsDb(gainsDb)
            dsp.setTrebleDb(0f)
            dsp.setBassDb(0f)
            dsp.setWiden(1f + preset.virtualizerPercent / 100f * 0.35f)
        }
        if (preset == AudioFxPreset.FLAT) {
            syncAutoDsp(false)
        } else if (!masterEnabled) {
            setMaster(true)
        }
        applyingPreset = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = DjPanel,
        titleContentColor = DjText,
        textContentColor = DjText,
        title = {
            // Clean header: title block takes the flexible width, status is
            // one small pill. No MASTER text, no switch here to overlap.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        "EQUALIZER",
                        color = DjText,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.1.sp,
                        maxLines = 1
                    )
                    Text(
                        if (useOwnDsp) "Smart sound · 39-band"
                        else if (engine == null) "Hardware DSP unavailable"
                        else "Hardware DSP · session " + audioSessionId,
                        color = DjMuted,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(10.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (dspLabel == "DSP ON") DjGreen.copy(alpha = 0.18f)
                        else DjPanelRaised,
                    border = BorderStroke(
                        1.dp,
                        if (dspLabel == "DSP ON") DjGreen else DjMuted.copy(alpha = 0.4f)
                    )
                ) {
                    Text(
                        dspLabel,
                        color = if (dspLabel == "DSP ON") DjGreen else DjMuted,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = 620.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1) SMART AUTO management card (default ON).
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = DjPanelRaised,
                    border = BorderStroke(
                        1.dp,
                        if (smartEnabled) DjGreen.copy(alpha = 0.65f)
                        else Color(0xFF354252)
                    )
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    "SMART AUTO",
                                    color = DjText,
                                    fontWeight = FontWeight.Black,
                                    style = MaterialTheme.typography.titleSmall,
                                    letterSpacing = 0.9.sp,
                                    maxLines = 1
                                )
                                Text(
                                    if (smartEnabled)
                                        "Sab kuch auto manage hai — noise, distortion aur speaker safety apne aap. Bas mode tap karo."
                                    else
                                        "Manual mode: raw values chalengi. Safety limiter phir bhi hamesha on rahega.",
                                    color = DjMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Switch(
                                checked = smartEnabled,
                                onCheckedChange = { enabled ->
                                    smartEnabled = enabled
                                    preferences.edit()
                                        .putBoolean(settingsKey + ".smart", enabled)
                                        .apply()
                                    if (useOwnDsp) {
                                        org.schabi.newpipe.dj.DjDspController
                                            .setSmartMode(enabled)
                                    }
                                    // Turning Smart on immediately settles the
                                    // DSP state: effect = on, flat = bypass.
                                    if (enabled) syncAutoDsp(hasEffect, smart = true)
                                }
                            )
                        }
                        if (smartEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SmartStatusChip(
                                    "Boost " + boostPercent.toInt() + "% → effective " +
                                        effectiveBoostPercent.toInt() + "% (" +
                                        "%+.1f".format(Locale.ROOT, effectiveBoostDb) + " dB)"
                                )
                                SmartStatusChip(
                                    "100% = phone jitni awaaz, boost sirf upar add karta hai"
                                )
                                SmartStatusChip("Noise guard ON")
                                SmartStatusChip("Limiter ready")
                            }
                            Text(
                                when {
                                    !hasEffect ->
                                        "Abhi sab flat hai, isliye DSP auto-bypass hai. Koi mode tap karte hi khud on ho jayega."
                                    else ->
                                        "Boost awaaz ko kam nahi karta: 100% par phone jitni hi awaaz, upar sirf extra gain. Limiter sirf peak pakadta hai."
                                },
                                color = DjMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        "DSP (manual)",
                                        color = DjText,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        "Smart off hai, isliye DSP khud on/off karo.",
                                        color = DjMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Switch(
                                    checked = masterEnabled,
                                    onCheckedChange = { setMaster(it) },
                                    enabled = useOwnDsp || (engine != null && (
                                        engine.hasEqualizer || engine.hasBassBoost
                                            || engine.hasVirtualizer || engine.hasLimiter
                                        ))
                                )
                            }
                        }
                    }
                }

                // 2) One-tap smart presets, prominent, right under Smart.
                run {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "EQ MODES",
                            color = DjText,
                            fontWeight = FontWeight.Black,
                            style = MaterialTheme.typography.labelLarge,
                            letterSpacing = 1.sp,
                            maxLines = 1,
                            modifier = Modifier.weight(1f)
                        )
                        SmartStatusChip("26 ready · tap one")
                    }
                    Text(
                        "Party, Fog, Folk, Bass, Vocal aur baaki modes pehle se set hain. Ek tap, kaam khatm.",
                        color = DjMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    // Mode cards: name + Yuki's short Hindi line under it.
                    // Every line always shows (never selection-only), so the
                    // 7 unclear names stay understandable.
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AudioFxPreset.values().forEach { preset ->
                            val selected = selectedPreset == preset
                            val enabled = useOwnDsp || engine != null
                            Surface(
                                modifier = Modifier.width(132.dp)
                                    .clickable(enabled = enabled) { applyPreset(preset) },
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) DjBlue.copy(alpha = 0.28f) else DjPanelRaised,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) DjBlue else DjMuted.copy(alpha = 0.35f)
                                )
                            ) {
                                Column(
                                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        preset.displayName,
                                        color = if (enabled) DjText else DjMuted,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        preset.description,
                                        color = DjMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    if (showDjPresets && onJogSeek != null) {
                        DjJogWheel(onJogSeek = onJogSeek)
                    }
                }

                // 3) Clean compact spectrum (own PCM only, never the mic).
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF0B1119),
                    border = BorderStroke(1.dp, Color(0xFF344252))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "LIVE SPECTRUM",
                                color = DjText,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium,
                                letterSpacing = 1.sp,
                                maxLines = 1,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                dspLabel,
                                color = if (dspLabel == "DSP ON") DjGreen else DjMuted,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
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

                // 4) Simple knobs, roomy 2x2. Always touchable: moving one
                // auto-enables the DSP in Smart mode.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = DjPanelRaised,
                    border = BorderStroke(1.dp, Color(0xFF354252))
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 8.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DjRotaryControl(
                                modifier = Modifier.weight(1f),
                                title = "BOOST",
                                value = levelStrength,
                                valueLabel = boostPercent.toInt().toString() + "%",
                                accent = when {
                                    managedBoostPercent > 200f -> Color(0xFFFF5252)
                                    managedBoostPercent > 130f -> Color(0xFFFFB300)
                                    else -> DjGreen
                                },
                                enabled = useOwnDsp || engine?.hasLevel == true,
                                onValueChange = { applyLevel(it) }
                            )
                            DjRotaryControl(
                                modifier = Modifier.weight(1f),
                                title = "3D SOUND",
                                value = spaceStrength,
                                valueLabel = spaceStrength.toInt().toString() + "%",
                                accent = DjBlue,
                                enabled = useOwnDsp || engine?.hasVirtualizer == true,
                                onValueChange = { applySpace(it) }
                            )
                        }
                        if (managedBoostPercent > 130f) {
                            Text(
                                "Speaker protection on hai: peak limiter active, deep-bass capped. Zyada boost par kaan/speaker ka dhyaan rakho.",
                                color = Color(0xFFFFB300),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = 8.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DjRotaryControl(
                                modifier = Modifier.weight(1f),
                                title = "BASS",
                                value = bassStrength,
                                valueLabel = bassStrength.toInt().toString() + "%",
                                accent = DjBlue,
                                enabled = useOwnDsp || engine?.hasBassBoost == true,
                                onValueChange = { applyBass(it) }
                            )
                            DjRotaryControl(
                                modifier = Modifier.weight(1f),
                                title = "TREBLE",
                                value = trebleStrength,
                                valueLabel = "%+.1f dB".format(
                                    Locale.ROOT, (trebleStrength - 50f) / 50f * 6f
                                ),
                                accent = DjGold,
                                enabled = useOwnDsp || engine?.hasEqualizer == true,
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

                // 5) Manual advanced faders, collapsed by default. Smart
                // still soft-limits extremes even from here.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = DjPanelRaised,
                    border = BorderStroke(1.dp, Color(0xFF354252))
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable { manualExpanded = !manualExpanded },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    "MANUAL FADERS",
                                    color = DjText,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleSmall,
                                    letterSpacing = 0.9.sp,
                                    maxLines = 1
                                )
                                Text(
                                    if (smartEnabled)
                                        "Advanced hai. Smart galat extreme ko bhi safe rakhega."
                                    else "Advanced hai. Raw fader values chalengi.",
                                    color = DjMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            // One-line pill, flexible title beside it: this can
                            // never wrap vertically or clip at the edge again.
                            SmartStatusChip(
                                (if (useOwnDsp || engine?.has12BandEq == true)
                                    eq12Bands.size else bands.size).toString() +
                                    " BANDS · " + if (manualExpanded) "HIDE" else "SHOW"
                            )
                        }
                        if (manualExpanded) {
                            if (useOwnDsp || engine?.has12BandEq == true) {
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                                                modifier = Modifier.width(28.dp).height(150.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Text(
                                                    group,
                                                    color = DjBlue,
                                                    fontWeight = FontWeight.Bold,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                        DjVerticalFader(
                                            band = band,
                                            levelMb = eq12Levels[band.index] ?: 0,
                                            enabled = true,
                                            onLevelChange = { saveEq12Band(band.index, it) }
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "Drag = dheere-dheere badlega, tap = chhota step. Ekdum +12/-12 jump nahi hoga.",
                                        color = DjMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    TextButton(onClick = {
                                        val editor = preferences.edit()
                                        val zeros = HashMap<Int, Int>(eq12Bands.size)
                                        eq12Bands.forEach {
                                            zeros[it.index] = 0
                                            editor.putInt(settingsKey + ".eq39." + it.index, 0)
                                            if (!useOwnDsp) engine?.setEq12BandLevel(it.index, 0)
                                        }
                                        editor.apply()
                                        selectedPreset = null
                                        eq12Levels = zeros
                                        if (useOwnDsp) {
                                            org.schabi.newpipe.dj.DjDspController.setAllBandGainsDb(
                                                FloatArray(eq12Bands.size)
                                            )
                                        }
                                        syncAutoDsp(effectWith(levels = zeros))
                                    }) { Text("Flat karo") }
                                }
                            } else if (bands.isEmpty()) {
                                Text(
                                    "This device does not expose a controllable multiband equalizer for this player session.",
                                    color = DjMuted,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    bands.forEach { band ->
                                        val level = bandLevels[band.index] ?: band.currentLevelMb
                                        DjVerticalFader(
                                            band = band,
                                            levelMb = level,
                                            enabled = engine?.hasEqualizer == true,
                                            onLevelChange = { saveBand(band.index, it) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 6) Protection status: limiter is part of Smart management,
                // not a switch the user can forget to turn on.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = DjPanelRaised
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                "SMART PROTECTION",
                                color = DjText,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Text(
                                if (useOwnDsp)
                                    "Peak limiter + noise guard hamesha ready, awaaz dabti nahi. Ceiling -1 dB, isse upar peak ja hi nahi sakta."
                                else if (engine?.hasLimiter == true)
                                    "Peak control · Android DynamicsProcessing"
                                else "Not available on this Android device",
                                color = DjMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = useOwnDsp || limiterEnabled,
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
                    if (useOwnDsp)
                        "39 bands, boost 300% tak: 100% = phone jitni awaaz, upar sirf extra. Flat = bilkul untouched awaaz."
                    else
                        "Changes are applied directly to the active player audio session. Hardware effect availability and band count depend on the phone.",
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
                onClick = { setMaster(false) }
            ) { Text("Bypass all") }
        }
    )
}

@Composable
private fun SmartStatusChip(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = DjPanel,
        border = BorderStroke(1.dp, DjMuted.copy(alpha = 0.35f))
    ) {
        Text(
            text,
            color = DjText,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun DjRotaryControl(
    modifier: Modifier = Modifier,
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
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Canvas(
            modifier = Modifier.size(94.dp)
                .pointerInput(enabled) {
                    if (enabled) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            currentOnValueChange((currentValue - dragAmount.y * 0.38f).coerceIn(0f, 100f))
                        }
                    }
                }
                .pointerInput(enabled) {
                    if (enabled) {
                        detectTapGestures { tap ->
                            val direction = if (tap.x > size.width / 2f) 1f else -1f
                            currentOnValueChange((currentValue + direction * 2f).coerceIn(0f, 100f))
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
            val pointerAngle = (startAngle + sweep) * PI / 180.0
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
    val currentLevelMb by rememberUpdatedState(levelMb)
    val range = (band.maximumLevelMb - band.minimumLevelMb).coerceAtLeast(1)
    val fraction = ((levelMb - band.minimumLevelMb).toFloat() / range).coerceIn(0f, 1f)
    Column(
        modifier = Modifier.width(44.dp),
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
            modifier = Modifier.width(40.dp).height(142.dp)
                .pointerInput(enabled, range) {
                    if (enabled) {
                        // Relative drag only: the fader follows the finger's
                        // movement from wherever it is. Touching the top or
                        // bottom can no longer slam it to +12/-12 in one jump
                        // (Bikash device video). 0.6x = fine, smooth control.
                        var accumulatedMb = 0f
                        detectDragGestures(
                            onDragStart = { accumulatedMb = 0f }
                        ) { change, dragAmount ->
                            change.consume()
                            accumulatedMb += -dragAmount.y / size.height * range * 0.6f
                            val stepMb = accumulatedMb.toInt()
                            if (stepMb != 0) {
                                accumulatedMb -= stepMb
                                currentOnLevelChange(
                                    (currentLevelMb + stepMb)
                                        .coerceIn(band.minimumLevelMb, band.maximumLevelMb)
                                )
                            }
                        }
                    }
                }
                .pointerInput(enabled, range) {
                    if (enabled) {
                        detectTapGestures { tap ->
                            // Tap moves at most 3 dB toward the tapped point,
                            // never an instant extreme jump.
                            val f = (1f - tap.y / size.height).coerceIn(0f, 1f)
                            val target = (band.minimumLevelMb + f * range).toInt()
                            val step = (target - currentLevelMb).coerceIn(-300, 300)
                            currentOnLevelChange(
                                (currentLevelMb + step)
                                    .coerceIn(band.minimumLevelMb, band.maximumLevelMb)
                            )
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
 * Spectrum from the PCM flowing through the own DSP processor (post-EQ tap),
 * scaled by the system media volume: the tap sits before the device volume
 * stage, so unscaled bars danced at full height at volume 0. No Visualizer
 * API, no RECORD_AUDIO permission, no idle/demo animation — paused, silent,
 * muted or no live player means flat. FFT runs only while this composable
 * is on screen (~30 fps); leaving the panel stops tap + FFT.
 */
@Composable
private fun PcmSpectrumVisualizer() {
    val context = LocalContext.current
    val bars = remember { FloatArray(org.schabi.newpipe.dj.DjSpectrumAnalyzer.BAR_COUNT) }
    var spectrumFrame by remember { mutableStateOf(0) }
    DisposableEffect(Unit) {
        org.schabi.newpipe.dj.DjDspController.setSpectrumTapEnabled(true)
        onDispose {
            org.schabi.newpipe.dj.DjDspController.setSpectrumTapEnabled(false)
        }
    }
    LaunchedEffect(Unit) {
        var volumeFraction = 0f
        var frame = 0
        while (true) {
            // Re-read the system volume ~7x/sec: volume-key changes (incl.
            // hitting 0 / mute) flatten the bars within ~150 ms without a
            // binder call on every frame.
            if (frame % 4 == 0) {
                volumeFraction =
                    org.schabi.newpipe.dj.DjDspController.systemVolumeFraction(context)
            }
            org.schabi.newpipe.dj.DjDspController.fillSpectrumBars(bars, volumeFraction)
            spectrumFrame++
            frame++
            kotlinx.coroutines.delay(33)
        }
    }
    Canvas(modifier = Modifier.fillMaxWidth().height(84.dp)) {
        @Suppress("UNUSED_EXPRESSION") spectrumFrame
        val barCount = bars.size
        val slot = size.width / barCount
        val barWidth = slot * 0.62f
        bars.forEachIndexed { index, value ->
            val x = slot * index + (slot - barWidth) / 2f
            val segments = 10
            val lit = (value * segments).toInt()
            for (segment in 0 until segments) {
                val segmentHeight = size.height / segments
                val y = size.height - segmentHeight * (segment + 1)
                val color = when {
                    segment >= segments - 1 -> Color(0xFFFF5252)
                    segment >= segments - 3 -> DjGold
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
