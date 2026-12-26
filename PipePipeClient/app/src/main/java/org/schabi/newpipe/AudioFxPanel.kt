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

private val DjPanel = Color(0xFF151B24)
private val DjPanelRaised = Color(0xFF202936)
private val DjBlue = Color(0xFF55AFFF)
private val DjGreen = Color(0xFF44D7B0)
private val DjGold = Color(0xFFFFC857)
private val DjText = Color(0xFFF1F4F8)
private val DjMuted = Color(0xFF9DAAB8)

@Composable
fun AudioFxPanel(
    audioSessionId: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember(context) { PreferenceManager.getDefaultSharedPreferences(context) }
    val settingsKey = "muzik_dj_audio_fx"
    val engine = remember(audioSessionId) { AudioFxEngine.create(audioSessionId) }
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
    var limiterEnabled by remember(audioSessionId) {
        mutableStateOf(preferences.getBoolean(settingsKey + ".limiter", false))
    }
    var selectedPreset by remember(audioSessionId) {
        mutableStateOf(
            AudioFxPreset.values().firstOrNull {
                it.name == preferences.getString(settingsKey + ".preset", AudioFxPreset.FLAT.name)
            } ?: AudioFxPreset.FLAT
        )
    }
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
        engine?.let { activeEngine ->
            bandLevels.forEach { (index, level) -> activeEngine.setBandLevel(index, level) }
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

    fun applyPreset(preset: AudioFxPreset) {
        selectedPreset = preset
        engine?.applyPreset(preset)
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
        if (masterEnabled) engine?.setEnabled(true)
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
                            "DJ AUDIO STUDIO",
                            color = DjText,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.1.sp
                        )
                        Text(
                            if (engine == null) "Hardware DSP unavailable"
                            else "QPLAY MASTER MIXER  ·  SESSION " + audioSessionId,
                            color = DjMuted,
                            style = MaterialTheme.typography.labelSmall,
                            letterSpacing = 0.7.sp
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (masterEnabled) Color(0xFF174D43) else DjPanelRaised
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(8.dp).clip(CircleShape)
                                    .background(if (masterEnabled) DjGreen else DjMuted)
                            )
                            Text(
                                if (masterEnabled) "ON AIR" else "BYPASS",
                                color = if (masterEnabled) DjGreen else DjMuted,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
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
                                "EQUALIZER RESPONSE",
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
                        DjEqResponseGraph(
                            bands = bands,
                            levels = bandLevels,
                            enabled = masterEnabled
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("32 Hz", color = DjMuted, style = MaterialTheme.typography.labelSmall)
                            Text("MID", color = DjMuted, style = MaterialTheme.typography.labelSmall)
                            Text("16 kHz", color = DjMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = DjPanelRaised,
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF354252))
                ) {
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
                            enabled = masterEnabled && engine?.hasBassBoost == true,
                            onValueChange = {
                                bassStrength = it
                                preferences.edit().putInt(settingsKey + ".bass", it.toInt()).apply()
                                engine?.setBassStrength(it.toInt())
                            }
                        )
                        DjRotaryControl(
                            title = "3D SPACE",
                            value = spaceStrength,
                            valueLabel = spaceStrength.toInt().toString() + "%",
                            accent = DjGold,
                            enabled = masterEnabled && engine?.hasVirtualizer == true,
                            onValueChange = {
                                spaceStrength = it
                                preferences.edit().putInt(settingsKey + ".surround", it.toInt()).apply()
                                engine?.setVirtualizerStrength(it.toInt())
                            }
                        )
                    }
                }
                if (engine?.hasBassBoost != true || engine?.hasVirtualizer != true) {
                    Text(
                        "Some hardware effects are not supported by this phone. Unsupported controls remain disabled.",
                        color = DjMuted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "MASTER EFFECTS",
                            color = DjText,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp
                        )
                        Text(
                            if (engine == null) "No controllable effects exposed by this device"
                            else "Apply hardware EQ and spatial processors to playback",
                            color = DjMuted,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    Switch(
                        checked = masterEnabled,
                        onCheckedChange = {
                            masterEnabled = it
                            preferences.edit().putBoolean(settingsKey + ".enabled", it).apply()
                            engine?.setEnabled(it)
                        },
                        enabled = engine != null && (
                            engine.hasEqualizer || engine.hasBassBoost || engine.hasVirtualizer
                            || engine.hasLimiter
                        )
                    )
                }

                Text(
                    "DJ PRESETS",
                    color = DjText,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall,
                    letterSpacing = 0.9.sp
                )
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    AudioFxPreset.values().toList().chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            pair.forEach { preset ->
                                FilterChip(
                                    selected = selectedPreset == preset,
                                    onClick = { applyPreset(preset) },
                                    enabled = engine != null,
                                    label = {
                                        Text(
                                            preset.displayName,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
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
                                    "Vertical hardware-band faders",
                                    color = DjMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Text(
                                bands.size.toString() + " BANDS",
                                color = DjBlue,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (bands.isEmpty()) {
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
                                if (engine?.hasLimiter == true) "Peak control · Android DynamicsProcessing"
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
                            enabled = masterEnabled && engine?.hasLimiter == true
                        )
                    }
                }
                Text(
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
                onClick = {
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

            drawCircle(Color(0xFF0B1118), radius = radius * 1.18f, center = center)
            drawCircle(Color(0xFF344252), radius = radius * 1.05f, center = center, style = Stroke(3.dp.toPx()))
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
                    listOf(Color(0xFF566575), Color(0xFF202B38), Color(0xFF0C121B))
                ),
                radius = radius * 0.76f,
                center = center
            )
            drawCircle(
                color = Color(0xFF8C9AAA).copy(alpha = 0.55f),
                radius = radius * 0.76f,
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
                color = if (enabled) DjBlue else DjMuted,
                topLeft = Offset(centerX - 12.dp.toPx(), thumbY - 7.dp.toPx()),
                size = androidx.compose.ui.geometry.Size(24.dp.toPx(), 14.dp.toPx()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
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
        points.forEach { point ->
            drawLine(
                color = Color(0xFF1C9B86),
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
