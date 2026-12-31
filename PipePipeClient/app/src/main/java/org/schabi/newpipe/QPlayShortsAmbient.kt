package org.schabi.newpipe

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * Premium-but-cute empty-space scene for Shorts.
 *
 * The video always keeps its correct aspect ratio (never stretched or
 * cropped), so a 9:16 clip on a taller phone — or a square/landscape
 * clip — leaves empty space above/below. That space is never black:
 * a soft blue-sky-to-pond gradient with drifting clouds, a sleepy
 * round bird napping on a cloud with floating "Z"s, gentle waves,
 * cute fish with bubbles, and a slow turtle; the video's thumbnail
 * blurred at low alpha over the sky so the scene borrows its colours;
 * and a darkened top/bottom gradient so overlay text stays readable.
 *
 * Uniqueness: placement/speeds/colours come from a stable hash of the
 * video id/url, so every Short gets its own scene and the same Short
 * always looks the same.
 *
 * Performance (this used to run at visibly low FPS): the animated
 * phase is a [State] that is read ONLY inside the [Canvas] draw
 * lambda, never during composition. A frame therefore invalidates
 * just the draw phase — no recomposition, no new brushes/modifiers,
 * and the static blurred-thumbnail layer is not recreated. Brushes
 * and paths are remembered, colours/specs are precomputed constants
 * (no per-frame list/Path/Color.copy allocation), and the scene is
 * deliberately lean (~half the former shapes: 3 clouds, 6 sparkles,
 * 2 wave bands, 2 fish) to cut alpha overdraw over the video. The
 * animation only runs while [animate] is true (settled/current page);
 * off-screen pages draw one static frame.
 */
@Composable
internal fun QPlayShortsAmbientBackground(
    seedKey: String,
    thumbnailUrl: String?,
    imageLoader: ImageLoader,
    animate: Boolean,
    modifier: Modifier = Modifier
) {
    val seed = remember(seedKey) { qplayAmbientSeed(seedKey) }
    // State, NOT a delegated value: reading it here would recompose
    // this whole background (brushes, blurred image, modifiers) on
    // every animation frame. It is read in the Canvas draw lambda.
    val phaseState = qplayAmbientPhaseState(animate, seed.phase)
    val paths = remember { List(4) { Path() } }
    val skyBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color(0xFF1D5FA8), Color(0xFF3E9BE0), Color(0xFF8FD3F4),
                Color(0xFFCDEFFB), Color(0xFF7FC8E8), Color(0xFF2F7FB8)
            )
        )
    }
    val edgeBrush = remember {
        Brush.verticalGradient(
            listOf(
                Color(0x66061A33), Color.Transparent,
                Color.Transparent, Color(0x80061A33)
            )
        )
    }

    Box(modifier.background(skyBrush)) {
        if (!thumbnailUrl.isNullOrBlank()) {
            // Static layer: composed once, never per frame. Modest
            // blur radius/alpha — a full-screen 48dp blur is one of
            // the most expensive things on this screen.
            AsyncImage(
                model = thumbnailUrl,
                imageLoader = imageLoader,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = 0.22f
                        // Overscan so blur edges never show the page edge.
                        scaleX = 1.25f
                        scaleY = 1.25f
                    }
                    .blur(28.dp),
                contentScale = ContentScale.Crop
            )
        }

        Canvas(Modifier.fillMaxSize()) {
            // Draw-phase read: only this Canvas redraws per frame.
            drawCuteSkyScene(seed, phaseState.value, paths)
        }

        Box(Modifier.fillMaxSize().background(edgeBrush))
    }
}

private class QPlayAmbientSeed(
    val phase: Float,
    val unit: FloatArray,
    val fishColors: List<Color>,
    val birdColor: Color
)

private fun qplayAmbientSeed(key: String): QPlayAmbientSeed {
    var hash = 0x811C9DC5.toInt()
    for (ch in key) {
        hash = hash xor ch.code
        hash *= 0x01000193
    }
    fun unit(salt: Int): Float {
        var x = hash xor (salt * 0x9E3779B9.toInt())
        x = x xor (x ushr 13)
        x *= 0x5BD1E995
        x = x xor (x ushr 15)
        return (abs(x % 10_000)) / 10_000f
    }
    val fishPalette = listOf(
        Color(0xFFFF9F68), Color(0xFFFF7BAC), Color(0xFFFFD166),
        Color(0xFF6EE7C8), Color(0xFFB39DDB)
    )
    val birdPalette = listOf(
        Color(0xFF7ED0C5), Color(0xFF8ECDF0), Color(0xFFFFC4D6),
        Color(0xFFFFE29A)
    )
    val start = (unit(20) * fishPalette.size).toInt().coerceIn(0, fishPalette.lastIndex)
    return QPlayAmbientSeed(
        phase = unit(6) * (2f * PI).toFloat(),
        unit = FloatArray(24) { unit(it + 1) },
        fishColors = List(2) { fishPalette[(start + it * 2) % fishPalette.size] },
        birdColor = birdPalette[(unit(21) * birdPalette.size).toInt()
            .coerceIn(0, birdPalette.lastIndex)]
    )
}

/**
 * Infinite phase as un-read [State], composed only while the page is
 * settled/current; otherwise a constant state for one static frame.
 */
@Composable
private fun qplayAmbientPhaseState(animate: Boolean, staticPhase: Float): State<Float> {
    return if (animate) {
        val transition = rememberInfiniteTransition(label = "shortsAmbient")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 14_000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "shortsAmbientPhase"
        )
    } else {
        remember(staticPhase) { mutableStateOf(staticPhase) }
    }
}

private fun wrap01(value: Float): Float = value - floor(value)

// Precomputed once: no per-frame spec lists or Color.copy() calls.
private val CloudShade = Color(0xB8BFE3F5)
private val CloudWhite = Color(0xE0FFFFFF)
private val SunGlow = Color(0x66FFE89A)
private val SunCore = Color(0xE6FFF8DC)
private val Ink = Color(0xFF23405A)
private val Cheek = Color(0xBFFFA8C5)
private val Belly = Color(0xF2FFFBF0)
private val Beak = Color(0xFFFFB25E)
private val WaveBack = Color(0x732B8CBE)
private val WaveFront = Color(0xA61F6FA8)
private val BubbleWhite = Color(0x73FFFFFF)
private val FishShine = Color(0x59FFFFFF)
private val FishStripe = Color(0x8CFFFFFF)
private val TurtleSkin = Color(0xFF7FC98F)
private val TurtleHead = Color(0xFF9BD8A6)
private val TurtleShell = Color(0xFF4CAF7D)
private val TurtleSpot = Color(0xD98FD0A8)
private val TurtleRim = Color(0xFF66BB8A)

// (baseX, yFraction, driftSpeed) per cloud.
private val CloudSpecs = listOf(
    Triple(0.05f, 0.30f, 0.055f),
    Triple(0.62f, 0.13f, 0.075f),
    Triple(0.30f, 0.23f, 0.045f)
)

// (dx, dy, radius) shell spots, in turtle-width units.
private val TurtleSpots = listOf(
    Triple(-0.24f, -0.62f, 0.11f),
    Triple(0.05f, -0.78f, 0.13f),
    Triple(0.28f, -0.48f, 0.09f)
)

/** The whole cute scene. [phase] is 0..2π over a slow 14s loop. */
private fun DrawScope.drawCuteSkyScene(
    seed: QPlayAmbientSeed,
    phase: Float,
    paths: List<Path>
) {
    val w = size.width
    val h = size.height
    if (w <= 0f || h <= 0f) return
    val t = phase / (2f * PI).toFloat() // 0..1 per loop
    val u = seed.unit

    // Soft sun, top corner opposite the bird (2 circles, was 3).
    val birdOnLeft = u[0] < 0.5f
    val sunCenter = Offset(w * if (birdOnLeft) 0.84f else 0.16f, h * 0.07f)
    drawCircle(SunGlow, w * 0.16f, sunCenter)
    drawCircle(SunCore, w * 0.065f, sunCenter)

    // Twinkling sparkles (6, was 10).
    for (i in 0 until 6) {
        val sx = w * (0.06f + 0.88f * u[(i * 2 + 1) % u.size])
        val sy = h * (0.03f + 0.30f * u[(i * 2 + 2) % u.size])
        val twinkle = 0.35f + 0.65f * abs(sin(phase * 0.7f + i * 1.7f))
        val r = w * 0.008f * twinkle + 1f
        val sparkle = Color.White.copy(alpha = 0.55f * twinkle)
        drawLine(sparkle, Offset(sx - r, sy), Offset(sx + r, sy),
            strokeWidth = r * 0.55f, cap = StrokeCap.Round)
        drawLine(sparkle, Offset(sx, sy - r), Offset(sx, sy + r),
            strokeWidth = r * 0.55f, cap = StrokeCap.Round)
    }

    // Drifting clouds (3, was 5; spec list is a constant).
    CloudSpecs.forEachIndexed { index, (baseX, yFraction, speed) ->
        val cx = (wrap01(baseX + u[index + 3] * 0.2f + t * speed) * 1.35f - 0.175f) * w
        val cy = h * yFraction + sin(phase * 0.5f + index * 2.1f) * h * 0.004f
        drawCloud(cx, cy, w * (0.30f + 0.10f * u[index + 8]))
    }

    // Sleepy bird napping on its own cloud.
    val birdX = w * if (birdOnLeft) 0.24f else 0.76f
    val birdCloudY = h * (0.145f + 0.03f * u[13])
    val bob = sin(phase * 0.8f) * h * 0.0035f
    drawCloud(birdX, birdCloudY + bob, w * 0.42f)
    drawSleepyBird(
        center = Offset(birdX, birdCloudY - w * 0.055f + bob),
        radius = w * 0.085f,
        bodyColor = seed.birdColor,
        phase = phase,
        zPath = paths[0],
        beakPath = paths[3]
    )

    // Layered pond waves (2 bands, was 3; 16 steps, was 28).
    drawWaveBand(paths[1], baseY = h * 0.885f, amp = h * 0.014f,
        phase = phase * 0.6f + 1.8f, color = WaveBack)
    drawWaveBand(paths[1], baseY = h * 0.95f, amp = h * 0.012f,
        phase = phase * 0.6f + 3.6f, color = WaveFront)

    // Cute fish (2, was 3), two bubbles each (was three).
    val bubbleStroke = Stroke(width = w * 0.0022f)
    for (i in 0 until 2) {
        val direction = if (i % 2 == 0) 1f else -1f
        val speed = 0.30f + 0.10f * u[14 + i]
        val travel = wrap01(u[17 + i] + t * speed) * 1.30f - 0.15f
        val fishX = w * if (direction > 0f) travel else 1f - travel
        val fishY = h * (0.885f + 0.04f * i) +
            sin(phase * 1.3f + i * 2.4f) * h * 0.006f
        drawFish(
            center = Offset(fishX, fishY),
            length = w * (0.15f - i * 0.018f),
            direction = direction,
            color = seed.fishColors[i],
            phase = phase + i * 2.0f,
            tailPath = paths[2]
        )
        for (b in 0 until 2) {
            val bubbleT = wrap01(t * 0.9f + b * 0.5f + u[20 + i] * 0.3f)
            drawCircle(
                BubbleWhite,
                radius = w * (0.006f + 0.005f * bubbleT),
                center = Offset(
                    fishX + direction * w * 0.075f +
                        sin(phase * 2f + b * 2.2f) * w * 0.006f,
                    fishY - bubbleT * h * 0.055f
                ),
                style = bubbleStroke
            )
        }
    }

    // Slow turtle paddling near the bottom.
    drawTurtle(
        center = Offset(
            w * (0.5f + sin(phase * 0.35f + u[22] * 6.28f) * 0.30f),
            h * 0.935f + sin(phase * 0.9f) * h * 0.004f
        ),
        width = w * 0.24f,
        phase = phase
    )
}

private fun DrawScope.drawCloud(cx: Float, cy: Float, width: Float) {
    // Shaded underside, then fluffy white puffs (fixed-alpha colours).
    drawOval(
        CloudShade,
        topLeft = Offset(cx - width * 0.46f, cy - width * 0.10f),
        size = Size(width * 0.92f, width * 0.30f)
    )
    drawCircle(CloudWhite, width * 0.20f, Offset(cx - width * 0.26f, cy - width * 0.06f))
    drawCircle(CloudWhite, width * 0.27f, Offset(cx, cy - width * 0.14f))
    drawCircle(CloudWhite, width * 0.21f, Offset(cx + width * 0.27f, cy - width * 0.05f))
    drawOval(
        CloudWhite,
        topLeft = Offset(cx - width * 0.44f, cy - width * 0.13f),
        size = Size(width * 0.88f, width * 0.26f)
    )
}

private fun DrawScope.drawSleepyBird(
    center: Offset,
    radius: Float,
    bodyColor: Color,
    phase: Float,
    zPath: Path,
    beakPath: Path
) {
    // Tail feathers, round body, cream belly.
    drawOval(
        bodyColor,
        topLeft = Offset(center.x - radius * 1.25f, center.y - radius * 0.15f),
        size = Size(radius * 0.85f, radius * 0.42f)
    )
    drawCircle(bodyColor, radius, center)
    drawOval(
        Belly,
        topLeft = Offset(center.x - radius * 0.42f, center.y + radius * 0.05f),
        size = Size(radius * 0.95f, radius * 0.80f)
    )
    // Wing, gently rising/falling with sleepy breaths.
    val wingLift = sin(phase * 0.8f) * radius * 0.05f
    drawOval(
        bodyColor,
        topLeft = Offset(center.x - radius * 0.55f, center.y - radius * 0.25f + wingLift),
        size = Size(radius * 0.85f, radius * 0.55f)
    )
    // Head tuft.
    drawLine(Ink, Offset(center.x + radius * 0.25f, center.y - radius * 0.92f),
        Offset(center.x + radius * 0.12f, center.y - radius * 1.22f),
        strokeWidth = radius * 0.09f, cap = StrokeCap.Round)
    drawLine(Ink, Offset(center.x + radius * 0.42f, center.y - radius * 0.88f),
        Offset(center.x + radius * 0.45f, center.y - radius * 1.20f),
        strokeWidth = radius * 0.09f, cap = StrokeCap.Round)
    // Closed sleepy eye (happy arc) + pink cheek + tiny beak
    // (beak reuses a remembered Path; it used to allocate per frame).
    drawArc(
        color = Ink,
        startAngle = 15f,
        sweepAngle = 130f,
        useCenter = false,
        topLeft = Offset(center.x + radius * 0.18f, center.y - radius * 0.42f),
        size = Size(radius * 0.42f, radius * 0.34f),
        style = Stroke(width = radius * 0.09f, cap = StrokeCap.Round)
    )
    drawCircle(Cheek, radius * 0.17f,
        Offset(center.x + radius * 0.52f, center.y + radius * 0.08f))
    beakPath.reset()
    beakPath.moveTo(center.x + radius * 0.82f, center.y - radius * 0.12f)
    beakPath.lineTo(center.x + radius * 1.18f, center.y + radius * 0.02f)
    beakPath.lineTo(center.x + radius * 0.80f, center.y + radius * 0.16f)
    beakPath.close()
    drawPath(beakPath, Beak)
    // Floating "Z"s drifting up and fading (2, was 3).
    for (i in 0 until 2) {
        val zt = wrap01(phase / (2f * PI).toFloat() * 0.8f + i * 0.5f)
        val zx = center.x + radius * (0.9f + zt * 0.9f)
        val zy = center.y - radius * (0.9f + zt * 1.5f)
        val zs = radius * (0.22f + zt * 0.30f)
        zPath.reset()
        zPath.moveTo(zx - zs * 0.5f, zy - zs * 0.5f)
        zPath.lineTo(zx + zs * 0.5f, zy - zs * 0.5f)
        zPath.lineTo(zx - zs * 0.5f, zy + zs * 0.5f)
        zPath.lineTo(zx + zs * 0.5f, zy + zs * 0.5f)
        drawPath(
            zPath,
            Color.White.copy(alpha = 0.85f * (1f - zt)),
            style = Stroke(width = zs * 0.22f, cap = StrokeCap.Round)
        )
    }
}

private fun DrawScope.drawWaveBand(
    path: Path,
    baseY: Float,
    amp: Float,
    phase: Float,
    color: Color
) {
    val w = size.width
    val h = size.height
    path.reset()
    path.moveTo(0f, h)
    val steps = 16
    for (s in 0..steps) {
        val x = w * s / steps
        val y = baseY + sin(phase + s.toFloat() / steps * 2f * PI.toFloat() * 1.6f) * amp
        path.lineTo(x, y)
    }
    path.lineTo(w, h)
    path.close()
    drawPath(path, color)
}

private fun DrawScope.drawFish(
    center: Offset,
    length: Float,
    direction: Float,
    color: Color,
    phase: Float,
    tailPath: Path
) {
    val height = length * 0.52f
    val wag = sin(phase * 3.2f) * length * 0.10f
    // Tail fin (wagging).
    val tailBaseX = center.x - direction * length * 0.38f
    tailPath.reset()
    tailPath.moveTo(tailBaseX, center.y)
    tailPath.lineTo(tailBaseX - direction * length * 0.34f, center.y - height * 0.52f + wag)
    tailPath.lineTo(tailBaseX - direction * length * 0.26f, center.y + wag * 0.4f)
    tailPath.lineTo(tailBaseX - direction * length * 0.34f, center.y + height * 0.52f + wag)
    tailPath.close()
    drawPath(tailPath, color)
    // Body, belly shine, stripe.
    drawOval(
        color,
        topLeft = Offset(center.x - length * 0.5f, center.y - height * 0.5f),
        size = Size(length, height)
    )
    drawOval(
        FishShine,
        topLeft = Offset(center.x - length * 0.30f, center.y + height * 0.08f),
        size = Size(length * 0.58f, height * 0.34f)
    )
    drawArc(
        color = FishStripe,
        startAngle = if (direction > 0f) -55f else 125f,
        sweepAngle = 110f,
        useCenter = false,
        topLeft = Offset(center.x - length * 0.18f, center.y - height * 0.42f),
        size = Size(length * 0.36f, height * 0.84f),
        style = Stroke(width = length * 0.07f, cap = StrokeCap.Round)
    )
    // Eye + cheek.
    val eyeX = center.x + direction * length * 0.28f
    drawCircle(Color.White, length * 0.085f, Offset(eyeX, center.y - height * 0.10f))
    drawCircle(Ink, length * 0.045f,
        Offset(eyeX + direction * length * 0.02f, center.y - height * 0.10f))
    drawCircle(Cheek, length * 0.07f,
        Offset(center.x + direction * length * 0.38f, center.y + height * 0.14f))
}

private fun DrawScope.drawTurtle(center: Offset, width: Float, phase: Float) {
    val shellHeight = width * 0.52f
    val paddle = sin(phase * 1.6f) * width * 0.035f
    // Flippers paddling slowly.
    drawOval(
        TurtleSkin,
        topLeft = Offset(center.x - width * 0.52f, center.y + shellHeight * 0.18f + paddle),
        size = Size(width * 0.30f, width * 0.16f)
    )
    drawOval(
        TurtleSkin,
        topLeft = Offset(center.x + width * 0.20f, center.y + shellHeight * 0.18f - paddle),
        size = Size(width * 0.30f, width * 0.16f)
    )
    // Head with happy closed eye + cheek.
    val headCenter = Offset(center.x + width * 0.52f, center.y - shellHeight * 0.18f)
    drawCircle(TurtleHead, width * 0.16f, headCenter)
    drawArc(
        color = Ink,
        startAngle = 15f,
        sweepAngle = 130f,
        useCenter = false,
        topLeft = Offset(headCenter.x - width * 0.02f, headCenter.y - width * 0.07f),
        size = Size(width * 0.11f, width * 0.09f),
        style = Stroke(width = width * 0.022f, cap = StrokeCap.Round)
    )
    drawCircle(Cheek, width * 0.045f,
        Offset(headCenter.x + width * 0.07f, headCenter.y + width * 0.05f))
    // Domed shell with spots, then rim.
    drawArc(
        color = TurtleShell,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(center.x - width * 0.5f, center.y - shellHeight),
        size = Size(width, shellHeight * 2f)
    )
    TurtleSpots.forEach { (dx, dy, r) ->
        drawCircle(TurtleSpot, width * r,
            Offset(center.x + width * dx, center.y + shellHeight * dy))
    }
    drawOval(
        TurtleRim,
        topLeft = Offset(center.x - width * 0.52f, center.y - shellHeight * 0.14f),
        size = Size(width * 1.04f, shellHeight * 0.28f)
    )
}
