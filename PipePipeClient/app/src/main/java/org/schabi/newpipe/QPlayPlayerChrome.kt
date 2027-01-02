package org.schabi.newpipe

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Ultra-premium player chrome shared by the online and local players, so both
 * feel like one product. Familiar layout (centre transport, bottom scrubber),
 * original QPlay glass styling — not a copy of any other player.
 *
 * Performance rules: animations run on graphicsLayer (alpha/scale, GPU
 * composited, no layout pass), the scrubber is a single Canvas, no blur
 * (RenderEffect blur is janky on cheap phones; glass = translucent gradient +
 * hairline edge), and no per-frame allocations in draw.
 */

internal val QPlayGlassBrush = Brush.linearGradient(
    listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f))
)

internal fun Modifier.qplayGlassPill(): Modifier = this
    .clip(RoundedCornerShape(999.dp))
    .background(Color(0x8C0B1018))
    .background(QPlayGlassBrush)
    .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(999.dp))

internal fun Modifier.qplayGlassCard(): Modifier = this
    .clip(RoundedCornerShape(22.dp))
    .background(Color(0x8C0B1018))
    .background(QPlayGlassBrush)
    .border(0.75.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(22.dp))

/** Controls fade + gently rise on show, sink on auto-hide. */
@Composable
internal fun QPlayChromeVisibility(
    visible: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 6 },
        exit = fadeOut(tween(300)) + slideOutVertically(tween(300)) { it / 6 }
    ) { content() }
}

/** Buffering = spinner only, in a glass disc. No text, no percentage. */
@Composable
internal fun QPlayBufferingSpinner(modifier: Modifier = Modifier) {
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.85f),
        exit = fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.85f),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier.size(62.dp).qplayGlassPill(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(30.dp),
                color = Color.White,
                strokeWidth = 2.5.dp
            )
        }
    }
}

/** Centre transport: −10 · glass play/pause (spring press) · +10. */
@Composable
internal fun QPlayTransportRow(
    isPlaying: Boolean,
    onRewind: () -> Unit,
    onPlayPause: () -> Unit,
    onFastForward: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier = modifier.qplayGlassPill()
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        IconButton(
            onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onRewind() },
            modifier = Modifier.size(52.dp)
                .semantics(mergeDescendants = true) { contentDescription = "Back 10 seconds" }
        ) {
            Text("−10", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
        QPlayPlayPauseButton(isPlaying = isPlaying) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onPlayPause()
        }
        IconButton(
            onClick = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove); onFastForward() },
            modifier = Modifier.size(52.dp)
                .semantics(mergeDescendants = true) { contentDescription = "Forward 10 seconds" }
        ) {
            Text("+10", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        }
    }
}

@Composable
internal fun QPlayPlayPauseButton(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 420f),
        label = "playPress"
    )
    Box(
        modifier = modifier.size(66.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.30f), Color.White.copy(alpha = 0.12f))
                )
            )
            .border(0.75.dp, Color.White.copy(alpha = 0.35f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        IconButton(onClick = onClick, interactionSource = interaction, modifier = Modifier.size(66.dp)) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

/**
 * Premium scrubber: thin track that thickens while scrubbing, buffered range,
 * glowing thumb, and a floating time bubble above the thumb while dragging.
 * Haptic tick every 10 seconds of scrub travel. Single Canvas, GPU-drawn.
 */
@Composable
internal fun QPlayScrubBar(
    progress: Float,
    buffered: Float = 0f,
    durationMs: Long = 0L,
    enabled: Boolean = true,
    onScrub: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableStateOf(0f) }
    val haptics = LocalHapticFeedback.current
    val shown = if (scrubbing) scrubValue else progress.coerceIn(0f, 1f)
    val thickness by animateFloatAsState(
        targetValue = if (scrubbing) 7f else 3.5f,
        animationSpec = tween(160), label = "scrubThickness"
    )
    val thumbRadius by animateFloatAsState(
        targetValue = if (scrubbing) 9f else 6f,
        animationSpec = tween(160), label = "scrubThumb"
    )
    Box(modifier = modifier.fillMaxWidth().height(52.dp)) {
        AnimatedVisibility(
            visible = scrubbing && durationMs > 0L,
            enter = fadeIn(tween(140)) + scaleIn(tween(140), initialScale = 0.9f),
            exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.9f),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Text(
                text = qplayFormatTime((shown * durationMs).toLong()),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .qplayGlassPill()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(52.dp)
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val v = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        onScrub(v); onScrubFinished(v)
                    }
                }
                .pointerInput(enabled, durationMs) {
                    if (!enabled) return@pointerInput
                    var lastTickSecond = -1L
                    detectDragGestures(
                        onDragStart = { offset ->
                            scrubbing = true
                            scrubValue = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onScrub(scrubValue)
                        },
                        onDragEnd = {
                            scrubbing = false
                            onScrubFinished(scrubValue)
                        },
                        onDragCancel = { scrubbing = false }
                    ) { change, _ ->
                        change.consume()
                        scrubValue = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        if (durationMs > 0L) {
                            val second = (scrubValue * durationMs / 10_000f).toLong()
                            if (second != lastTickSecond) {
                                lastTickSecond = second
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        onScrub(scrubValue)
                    }
                }
        ) {
            val inset = 8.dp.toPx()
            val y = size.height - 12.dp.toPx()
            val end = (size.width - inset).coerceAtLeast(inset)
            val x = inset + (end - inset) * shown
            val bufferedX = inset + (end - inset) * buffered.coerceIn(0f, 1f)
            // Track, buffered range, played range, thumb with soft glow.
            drawLine(Color.White.copy(alpha = 0.22f), Offset(inset, y), Offset(end, y),
                thickness.dp.toPx(), cap = StrokeCap.Round)
            if (bufferedX > inset) {
                drawLine(Color.White.copy(alpha = 0.38f), Offset(inset, y), Offset(bufferedX, y),
                    thickness.dp.toPx(), cap = StrokeCap.Round)
            }
            drawLine(Color.White, Offset(inset, y), Offset(x, y),
                thickness.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color.White.copy(alpha = 0.18f), thumbRadius.dp.toPx() * 2.1f, Offset(x, y))
            drawCircle(Color.White, thumbRadius.dp.toPx(), Offset(x, y))
        }
    }
}

/** Tabular time labels so digits never jitter while playing. */
@Composable
internal fun QPlayTimeRow(
    positionMs: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
    lightOnDark: Boolean = true
) {
    val color = if (lightOnDark) Color.White.copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(qplayFormatTime(positionMs), color = color, fontSize = 12.sp,
            fontWeight = FontWeight.Medium)
        Text(
            if (durationMs > positionMs) "−" + qplayFormatTime(durationMs - positionMs)
            else qplayFormatTime(durationMs),
            color = color, fontSize = 12.sp, fontWeight = FontWeight.Medium
        )
    }
}

internal fun qplayFormatTime(milliseconds: Long): String {
    if (milliseconds <= 0L) return "0:00"
    val totalSeconds = (milliseconds / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) "%d:%02d:%02d".format(Locale.ROOT, hours, minutes, seconds)
    else "%d:%02d".format(Locale.ROOT, minutes, seconds)
}

/** Small glass chip for speed / resize / CC / lock style toggles. */
@Composable
internal fun QPlayGlassChip(
    label: String,
    active: Boolean = true,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = modifier.qplayGlassPill()
            .then(
                if (contentDescription != null) {
                    Modifier.semantics(mergeDescendants = true) { this.contentDescription = contentDescription; role = Role.Button }
                } else Modifier
            )
            .pointerInput(label) {
                detectTapGestures {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            }
            // Taller padding keeps the tap target close to 48dp.
            .padding(horizontal = 16.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            color = if (active) Color.White else Color.White.copy(alpha = 0.45f),
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )
    }
}

internal fun Float.qplaySpeedLabel(): String {
    val rounded = (this * 100).roundToInt() / 100f
    return if (rounded % 1f == 0f) "${rounded.toInt()}×" else "${rounded}×"
}
