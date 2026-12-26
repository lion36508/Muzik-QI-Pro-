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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Premium empty-space background for Shorts.
 *
 * When a Short's aspect ratio leaves letterbox/pillarbox bars (e.g. a
 * landscape clip inside the vertical pager), the bars must never be plain
 * black. Instead the whole page sits on this ambient layer:
 *
 *  1. the video's own thumbnail, cropped, scaled up and blurred, dimmed —
 *     so the colours around the video come from the video itself;
 *  2. thin blue / green / red "waterflow" glass ribbons flowing slowly
 *     over it (classical iOS-type glass: tinted strokes + frosted panes
 *     with hairline edges), no letters or text anywhere;
 *  3. a soft vignette so title/actions stay readable.
 *
 * Uniqueness: ribbon phases, amplitudes, pane positions and the hue lean
 * are derived from a stable hash of the video id/url, so every Short gets
 * its own colour flow while the same Short always looks the same.
 *
 * Performance: one Canvas, five reused [Path] objects, no per-frame
 * allocation beyond brush creation in draw; the blur is a single
 * graphicsLayer effect (GPU). Animation only runs while [animate] is true
 * (the settled/current page) — off-screen pages draw one static frame.
 * On Android < 12 [Modifier.blur] is a no-op, so the thumbnail is also
 * scaled up and heavily dimmed to stay soft there.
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

    // Only the settled/current page (animate = true) runs the infinite
    // transition at all. Previously every composed page created one and
    // recomposed per frame even though its phase was then discarded.
    // Off-screen / mid-swipe pages keep a fixed phase: one static frame,
    // zero animation cost, no competing redraws next to the playing page.
    val phase = if (animate) qplayAmbientAnimatedPhase() else seed.phase

    val paths = remember { List(5) { Path() } }

    Box(modifier.background(Color(0xFF070B12))) {
        if (!thumbnailUrl.isNullOrBlank()) {
            AsyncImage(
                model = thumbnailUrl,
                imageLoader = imageLoader,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // Overscan so blur edges never show the page edge.
                        scaleX = 1.25f
                        scaleY = 1.25f
                    }
                    .blur(48.dp),
                contentScale = ContentScale.Crop
            )
        }
        // Dim the ambient thumbnail so the video and text stay in front.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xB3060A12),
                        Color(0x8C060A12),
                        Color(0xC4060A12)
                    )
                )
            )
        )

        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Diagonal colour wash, hue-leaned per video.
            drawRect(
                Brush.linearGradient(
                    listOf(
                        seed.blue.copy(alpha = 0.20f),
                        Color.Transparent,
                        seed.green.copy(alpha = 0.13f),
                        Color.Transparent,
                        seed.red.copy(alpha = 0.16f)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(w, h)
                )
            )

            // Thin flowing glass ribbons: blue, green, red, then two finer
            // echoes. Each ribbon is a sine wave sampled into a reused path;
            // phase drifts slowly so the flow feels like water, not a loop
            // of moving stripes.
            val ribbons = listOf(
                Triple(seed.blue, 0.16f, 30.dp.toPx()),
                Triple(seed.green, 0.38f, 24.dp.toPx()),
                Triple(seed.red, 0.60f, 27.dp.toPx()),
                Triple(seed.blue, 0.80f, 18.dp.toPx()),
                Triple(seed.green, 0.93f, 15.dp.toPx())
            )
            ribbons.forEachIndexed { index, (color, baseY, strokeWidth) ->
                val path = paths[index]
                path.reset()
                val amp = h * (0.028f + 0.012f * seed.amp[index])
                val drift = phase * (0.55f + 0.13f * index) + seed.phase * (index + 1)
                val steps = 24
                for (s in 0..steps) {
                    val x = w * s / steps
                    val t = s.toFloat() / steps
                    val y = h * baseY +
                        sin(drift + t * (2.1f + 0.35f * index) * PI.toFloat()) * amp +
                        sin(drift * 0.6f + t * 5.2f) * amp * 0.35f
                    if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                // Wide soft under-glow, then the thin bright glass core.
                drawPath(
                    path,
                    Brush.horizontalGradient(
                        listOf(
                            color.copy(alpha = 0.05f),
                            color.copy(alpha = 0.16f),
                            color.copy(alpha = 0.05f)
                        )
                    ),
                    style = Stroke(width = strokeWidth * 2.6f, cap = StrokeCap.Round)
                )
                drawPath(
                    path,
                    Brush.horizontalGradient(
                        listOf(
                            color.copy(alpha = 0.10f),
                            color.copy(alpha = 0.42f),
                            Color.White.copy(alpha = 0.20f),
                            color.copy(alpha = 0.10f)
                        )
                    ),
                    style = Stroke(width = strokeWidth * 0.42f, cap = StrokeCap.Round)
                )
            }

            // Frosted-glass panes (iOS-type): tinted rounded panes with a
            // hairline edge, positions nudged per video by the seed.
            val panes = listOf(
                Triple(seed.blue, 0.56f, 0.03f),
                Triple(seed.green, -0.16f, 0.30f),
                Triple(seed.red, 0.64f, 0.52f),
                Triple(seed.blue, -0.12f, 0.72f)
            )
            val radius = CornerRadius(30.dp.toPx(), 30.dp.toPx())
            panes.forEachIndexed { index, (color, left, top) ->
                val nudge = (seed.amp[index] - 0.5f) * 0.08f
                val topLeft = Offset(w * (left + nudge), h * (top + nudge * 0.5f))
                val paneSize = Size(w * 0.54f, h * 0.15f)
                drawRoundRect(
                    brush = Brush.linearGradient(
                        listOf(color.copy(alpha = 0.10f), color.copy(alpha = 0.03f)),
                        start = topLeft,
                        end = Offset(topLeft.x + paneSize.width, topLeft.y + paneSize.height)
                    ),
                    topLeft = topLeft,
                    size = paneSize,
                    cornerRadius = radius
                )
                drawRoundRect(
                    color = color.copy(alpha = 0.16f),
                    topLeft = topLeft,
                    size = paneSize,
                    cornerRadius = radius,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            // Vignette: keeps top title and bottom actions readable over
            // bright thumbnails without flattening the colour flow.
            drawRect(
                Brush.verticalGradient(
                    listOf(
                        Color(0x66000000),
                        Color.Transparent,
                        Color.Transparent,
                        Color(0x8C000000)
                    )
                )
            )
        }
    }
}

private class QPlayAmbientSeed(
    val blue: Color,
    val green: Color,
    val red: Color,
    val phase: Float,
    val amp: FloatArray
)

/**
 * Stable per-video palette: the thin blue/green/red family is fixed (brand
 * waterflow), but each colour leans a little toward its neighbour and the
 * wave geometry changes, so no two Shorts share the exact same background.
 */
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
    fun lean(from: Color, to: Color, t: Float): Color = Color(
        red = from.red + (to.red - from.red) * t,
        green = from.green + (to.green - from.green) * t,
        blue = from.blue + (to.blue - from.blue) * t
    )
    val blueBase = Color(0xFF3A86FF)
    val greenBase = Color(0xFF2FBF71)
    val redBase = Color(0xFFE5484D)
    val cyan = Color(0xFF22D3EE)
    val violet = Color(0xFF8B5CF6)
    val amber = Color(0xFFF59E0B)
    return QPlayAmbientSeed(
        blue = lean(blueBase, if (unit(1) > 0.5f) cyan else violet, unit(2) * 0.45f),
        green = lean(greenBase, cyan, unit(3) * 0.40f),
        red = lean(redBase, if (unit(4) > 0.5f) amber else violet, unit(5) * 0.40f),
        phase = unit(6) * (2f * PI).toFloat(),
        amp = FloatArray(5) { unit(10 + it) }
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
