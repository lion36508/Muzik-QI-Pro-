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
import androidx.compose.runtime.getValue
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
 *
 *  1. Base layer: a soft blue-sky-to-pond gradient scene drawn in one
 *     Compose [Canvas] (no image assets): drifting cartoon clouds, a
 *     sleepy round bird napping on a cloud with floating "Z"s, gentle
 *     waves, cute fish swimming with bubbles, and a slow turtle.
 *  2. The video's own thumbnail, blurred and kept at low alpha over
 *     the sky, so the scene picks up the video's colours.
 *  3. A darkened gradient at the top/bottom edges so the title, badge
 *     and action rail stay readable and the video edge melts into the
 *     scene instead of ending at a hard bar.
 *
 * Uniqueness: cloud/fish placement, creature side, speeds and colour
 * leans come from a stable hash of the video id/url, so every Short
 * gets its own little scene while the same Short always looks the same.
 *
 * Performance: one Canvas, a handful of reused [Path] objects, only
 * circles/ovals/lines — no per-frame allocation beyond brushes. The
 * animation is slow (14s loop) and only runs while [animate] is true
 * (the settled/current page); off-screen pages draw one static frame,
 * so playback is never competing with neighbouring pages.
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

    // Only the settled/current page runs the infinite transition.
    val phase = if (animate) qplayAmbientAnimatedPhase() else seed.phase
    val paths = remember { List(4) { Path() } }

    Box(
        modifier.background(
            Brush.verticalGradient(
                listOf(
                    Color(0xFF1D5FA8),
                    Color(0xFF3E9BE0),
                    Color(0xFF8FD3F4),
                    Color(0xFFCDEFFB),
                    Color(0xFF7FC8E8),
                    Color(0xFF2F7FB8)
                )
            )
        )
    ) {
        if (!thumbnailUrl.isNullOrBlank()) {
            // Blurred thumbnail tint: the scene borrows the video's
            // colours without hiding the sky/creatures.
            AsyncImage(
                model = thumbnailUrl,
                imageLoader = imageLoader,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = 0.30f
                        // Overscan so blur edges never show the page edge.
                        scaleX = 1.25f
                        scaleY = 1.25f
                    }
                    .blur(48.dp),
                contentScale = ContentScale.Crop
            )
            // Sky wash over the tint so it blends into the scene.
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0x592E7CD6),
                            Color(0x1F8FD3F4),
                            Color(0x1F8FD3F4),
                            Color(0x592F7FB8)
                        )
                    )
                )
            )
        }

        Canvas(Modifier.fillMaxSize()) {
            drawCuteSkyScene(seed, phase, paths)
        }

        // Darken top/bottom edges: overlay text stays readable and the
        // video's edge fades into the scene.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        Color(0x66061A33),
                        Color.Transparent,
                        Color.Transparent,
                        Color(0x80061A33)
                    )
                )
            )
        )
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
        fishColors = List(3) { fishPalette[(start + it * 2) % fishPalette.size] },
        birdColor = birdPalette[(unit(21) * birdPalette.size).toInt()
            .coerceIn(0, birdPalette.lastIndex)]
    )
}

/** Infinite phase, composed only while the page is settled/current. */
@Composable
private fun qplayAmbientAnimatedPhase(): Float {
    val transition = rememberInfiniteTransition(label = "shortsAmbient")
    val animatedPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shortsAmbientPhase"
    )
    return animatedPhase
}

private fun wrap01(value: Float): Float = value - floor(value)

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

    // Soft sun glow, top corner opposite the bird.
    val birdOnLeft = u[0] < 0.5f
    val sunCenter = Offset(w * if (birdOnLeft) 0.84f else 0.16f, h * 0.07f)
    drawCircle(Color(0xFFFFF3B0).copy(alpha = 0.35f), w * 0.20f, sunCenter)
    drawCircle(Color(0xFFFFE89A).copy(alpha = 0.55f), w * 0.11f, sunCenter)
    drawCircle(Color(0xFFFFF8DC).copy(alpha = 0.9f), w * 0.065f, sunCenter)

    // Twinkling sparkles in the sky.
    for (i in 0 until 10) {
        val sx = w * (0.06f + 0.88f * u[(i * 2 + 1) % u.size])
        val sy = h * (0.03f + 0.30f * u[(i * 2 + 2) % u.size])
        val twinkle = 0.35f + 0.65f * abs(sin(phase * 0.7f + i * 1.7f))
        val r = w * 0.008f * twinkle + 1f
        val sparkle = Color.White.copy(alpha = 0.55f * twinkle)
        drawLine(sparkle, Offset(sx - r, sy), Offset(sx + r, sy), strokeWidth = r * 0.55f, cap = StrokeCap.Round)
        drawLine(sparkle, Offset(sx, sy - r), Offset(sx, sy + r), strokeWidth = r * 0.55f, cap = StrokeCap.Round)
    }

    // Drifting clouds (slow wrap-around drift, varied size/height).
    val cloudSpecs = listOf(
        Triple(0.05f, 0.30f, 0.055f),
        Triple(0.62f, 0.13f, 0.075f),
        Triple(0.30f, 0.22f, 0.045f),
        Triple(0.85f, 0.27f, 0.060f),
        Triple(0.12f, 0.36f, 0.040f)
    )
    cloudSpecs.forEachIndexed { index, (baseX, yFraction, speed) ->
        val cx = (wrap01(baseX + u[index + 3] * 0.2f + t * speed) * 1.35f - 0.175f) * w
        val cy = h * yFraction + sin(phase * 0.5f + index * 2.1f) * h * 0.004f
        val cloudWidth = w * (0.30f + 0.10f * u[index + 8])
        drawCloud(cx, cy, cloudWidth, alpha = 0.82f - index * 0.07f)
    }

    // Sleepy bird napping on its own cloud.
    val birdX = w * if (birdOnLeft) 0.24f else 0.76f
    val birdCloudY = h * (0.145f + 0.03f * u[13])
    val bob = sin(phase * 0.8f) * h * 0.0035f
    drawCloud(birdX, birdCloudY + bob, w * 0.42f, alpha = 0.95f)
    drawSleepyBird(
        center = Offset(birdX, birdCloudY - w * 0.055f + bob),
        radius = w * 0.085f,
        bodyColor = seed.birdColor,
        phase = phase,
        zPath = paths[0]
    )

    // Layered pond waves along the bottom.
    drawWaveBand(paths[1], baseY = h * 0.845f, amp = h * 0.012f, phase = phase * 0.6f,
        color = Color(0xFF3FA7D6).copy(alpha = 0.45f))
    drawWaveBand(paths[1], baseY = h * 0.895f, amp = h * 0.014f, phase = phase * 0.6f + 1.8f,
        color = Color(0xFF2B8CBE).copy(alpha = 0.55f))
    drawWaveBand(paths[1], baseY = h * 0.95f, amp = h * 0.012f, phase = phase * 0.6f + 3.6f,
        color = Color(0xFF1F6FA8).copy(alpha = 0.65f))

    // Cute fish swimming through the pond, bubbles trailing up.
    for (i in 0 until 3) {
        val direction = if (i % 2 == 0) 1f else -1f
        val speed = 0.30f + 0.10f * u[14 + i]
        val travel = wrap01(u[17 + i] + t * speed) * 1.30f - 0.15f
        val fishX = w * if (direction > 0f) travel else 1f - travel
        val fishY = h * (0.875f + 0.035f * i) +
            sin(phase * 1.3f + i * 2.4f) * h * 0.006f
        drawFish(
            center = Offset(fishX, fishY),
            length = w * (0.15f - i * 0.018f),
            direction = direction,
            color = seed.fishColors[i],
            phase = phase + i * 2.0f,
            tailPath = paths[2]
        )
        for (b in 0 until 3) {
            val bubbleT = wrap01(t * 0.9f + b * 0.33f + u[20 + i] * 0.3f)
            val bx = fishX + direction * w * 0.075f +
                sin(phase * 2f + b * 2.2f) * w * 0.006f
            val by = fishY - bubbleT * h * 0.055f
            drawCircle(
                Color.White.copy(alpha = 0.45f * (1f - bubbleT)),
                radius = w * (0.006f + 0.005f * bubbleT),
                center = Offset(bx, by),
                style = Stroke(width = w * 0.0022f)
            )
        }
    }

    // Slow turtle paddling near the bottom corner.
    val turtleX = w * (0.5f + sin(phase * 0.35f + u[22] * 6.28f) * 0.30f)
    val turtleY = h * 0.935f + sin(phase * 0.9f) * h * 0.004f
    drawTurtle(
        center = Offset(turtleX, turtleY),
        width = w * 0.24f,
        phase = phase
    )
}

private fun DrawScope.drawCloud(cx: Float, cy: Float, width: Float, alpha: Float) {
    val shade = Color(0xFFBFE3F5).copy(alpha = alpha * 0.85f)
    val white = Color.White.copy(alpha = alpha)
    // Soft shaded underside, then fluffy white puffs.
    drawOval(
        shade,
        topLeft = Offset(cx - width * 0.46f, cy - width * 0.10f),
        size = Size(width * 0.92f, width * 0.30f)
    )
    drawCircle(white, width * 0.20f, Offset(cx - width * 0.26f, cy - width * 0.06f))
    drawCircle(white, width * 0.27f, Offset(cx, cy - width * 0.14f))
    drawCircle(white, width * 0.21f, Offset(cx + width * 0.27f, cy - width * 0.05f))
    drawOval(
        white,
        topLeft = Offset(cx - width * 0.44f, cy - width * 0.13f),
        size = Size(width * 0.88f, width * 0.26f)
    )
}

private fun DrawScope.drawSleepyBird(
    center: Offset,
    radius: Float,
    bodyColor: Color,
    phase: Float,
    zPath: Path
) {
    val outline = Color(0xFF2A5A7B).copy(alpha = 0.35f)
    // Tail feathers.
    drawOval(
        bodyColor.copy(alpha = 0.85f),
        topLeft = Offset(center.x - radius * 1.25f, center.y - radius * 0.15f),
        size = Size(radius * 0.85f, radius * 0.42f)
    )
    // Round body + cream belly.
    drawCircle(bodyColor, radius, center)
    drawCircle(bodyColor, radius, center, style = Stroke(width = radius * 0.06f))
    drawOval(
        Color(0xFFFFFBF0).copy(alpha = 0.95f),
        topLeft = Offset(center.x - radius * 0.42f, center.y + radius * 0.05f),
        size = Size(radius * 0.95f, radius * 0.80f)
    )
    // Wing, gently rising/falling with sleepy breaths.
    val wingLift = sin(phase * 0.8f) * radius * 0.05f
    drawOval(
        bodyColor.copy(alpha = 0.75f),
        topLeft = Offset(center.x - radius * 0.55f, center.y - radius * 0.25f + wingLift),
        size = Size(radius * 0.85f, radius * 0.55f)
    )
    // Head tuft.
    drawLine(outline, Offset(center.x + radius * 0.25f, center.y - radius * 0.92f),
        Offset(center.x + radius * 0.12f, center.y - radius * 1.22f),
        strokeWidth = radius * 0.09f, cap = StrokeCap.Round)
    drawLine(outline, Offset(center.x + radius * 0.42f, center.y - radius * 0.88f),
        Offset(center.x + radius * 0.45f, center.y - radius * 1.20f),
        strokeWidth = radius * 0.09f, cap = StrokeCap.Round)
    // Closed sleepy eye (happy arc) + pink cheek + tiny beak.
    drawArc(
        color = Color(0xFF23405A),
        startAngle = 15f,
        sweepAngle = 130f,
        useCenter = false,
        topLeft = Offset(center.x + radius * 0.18f, center.y - radius * 0.42f),
        size = Size(radius * 0.42f, radius * 0.34f),
        style = Stroke(width = radius * 0.09f, cap = StrokeCap.Round)
    )
    drawCircle(
        Color(0xFFFFA8C5).copy(alpha = 0.75f),
        radius * 0.17f,
        Offset(center.x + radius * 0.52f, center.y + radius * 0.08f)
    )
    val beak = Path().apply {
        moveTo(center.x + radius * 0.82f, center.y - radius * 0.12f)
        lineTo(center.x + radius * 1.18f, center.y + radius * 0.02f)
        lineTo(center.x + radius * 0.80f, center.y + radius * 0.16f)
        close()
    }
    drawPath(beak, Color(0xFFFFB25E))
    // Floating "Z"s drifting up and fading, on a slow loop.
    for (i in 0 until 3) {
        val zt = wrap01(phase / (2f * PI).toFloat() * 0.8f + i * 0.33f)
        val zx = center.x + radius * (0.9f + zt * 0.9f)
        val zy = center.y - radius * (0.9f + zt * 1.5f)
        val zs = radius * (0.22f + zt * 0.30f)
        val zColor = Color.White.copy(alpha = 0.85f * (1f - zt))
        zPath.reset()
        zPath.moveTo(zx - zs * 0.5f, zy - zs * 0.5f)
        zPath.lineTo(zx + zs * 0.5f, zy - zs * 0.5f)
        zPath.lineTo(zx - zs * 0.5f, zy + zs * 0.5f)
        zPath.lineTo(zx + zs * 0.5f, zy + zs * 0.5f)
        drawPath(zPath, zColor, style = Stroke(width = zs * 0.22f, cap = StrokeCap.Round))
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
    val steps = 28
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
    drawPath(tailPath, color.copy(alpha = 0.80f))
    // Body.
    drawOval(
        color,
        topLeft = Offset(center.x - length * 0.5f, center.y - height * 0.5f),
        size = Size(length, height)
    )
    // Belly shine + stripe.
    drawOval(
        Color.White.copy(alpha = 0.35f),
        topLeft = Offset(center.x - length * 0.30f, center.y + height * 0.08f),
        size = Size(length * 0.58f, height * 0.34f)
    )
    drawArc(
        color = Color.White.copy(alpha = 0.55f),
        startAngle = if (direction > 0f) -55f else 125f,
        sweepAngle = 110f,
        useCenter = false,
        topLeft = Offset(center.x - length * 0.18f, center.y - height * 0.42f),
        size = Size(length * 0.36f, height * 0.84f),
        style = Stroke(width = length * 0.07f, cap = StrokeCap.Round)
    )
    // Eye + cheek + smile.
    val eyeX = center.x + direction * length * 0.28f
    drawCircle(Color.White, length * 0.085f, Offset(eyeX, center.y - height * 0.10f))
    drawCircle(Color(0xFF23405A), length * 0.045f,
        Offset(eyeX + direction * length * 0.02f, center.y - height * 0.10f))
    drawCircle(Color(0xFFFFA8C5).copy(alpha = 0.70f), length * 0.07f,
        Offset(center.x + direction * length * 0.38f, center.y + height * 0.14f))
}

private fun DrawScope.drawTurtle(center: Offset, width: Float, phase: Float) {
    val shellHeight = width * 0.52f
    val paddle = sin(phase * 1.6f) * width * 0.035f
    // Flippers paddling slowly.
    drawOval(
        Color(0xFF7FC98F),
        topLeft = Offset(center.x - width * 0.52f, center.y + shellHeight * 0.18f + paddle),
        size = Size(width * 0.30f, width * 0.16f)
    )
    drawOval(
        Color(0xFF7FC98F),
        topLeft = Offset(center.x + width * 0.20f, center.y + shellHeight * 0.18f - paddle),
        size = Size(width * 0.30f, width * 0.16f)
    )
    // Head with happy closed eye + cheek.
    val headCenter = Offset(center.x + width * 0.52f, center.y - shellHeight * 0.18f)
    drawCircle(Color(0xFF9BD8A6), width * 0.16f, headCenter)
    drawArc(
        color = Color(0xFF23405A),
        startAngle = 15f,
        sweepAngle = 130f,
        useCenter = false,
        topLeft = Offset(headCenter.x - width * 0.02f, headCenter.y - width * 0.07f),
        size = Size(width * 0.11f, width * 0.09f),
        style = Stroke(width = width * 0.022f, cap = StrokeCap.Round)
    )
    drawCircle(Color(0xFFFFA8C5).copy(alpha = 0.75f), width * 0.045f,
        Offset(headCenter.x + width * 0.07f, headCenter.y + width * 0.05f))
    // Domed shell with spots.
    drawArc(
        color = Color(0xFF4CAF7D),
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(center.x - width * 0.5f, center.y - shellHeight),
        size = Size(width, shellHeight * 2f)
    )
    drawArc(
        color = Color(0xFF2E7D5B).copy(alpha = 0.55f),
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(center.x - width * 0.5f, center.y - shellHeight),
        size = Size(width, shellHeight * 2f),
        style = Stroke(width = width * 0.03f)
    )
    val spots = listOf(
        Triple(-0.24f, -0.62f, 0.11f),
        Triple(0.05f, -0.78f, 0.13f),
        Triple(0.28f, -0.48f, 0.09f),
        Triple(-0.05f, -0.35f, 0.08f)
    )
    spots.forEach { (dx, dy, r) ->
        drawCircle(
            Color(0xFF8FD0A8).copy(alpha = 0.85f),
            width * r,
            Offset(center.x + width * dx, center.y + shellHeight * dy)
        )
    }
    // Shell rim.
    drawOval(
        Color(0xFF66BB8A),
        topLeft = Offset(center.x - width * 0.52f, center.y - shellHeight * 0.14f),
        size = Size(width * 1.04f, shellHeight * 0.28f)
    )
}
