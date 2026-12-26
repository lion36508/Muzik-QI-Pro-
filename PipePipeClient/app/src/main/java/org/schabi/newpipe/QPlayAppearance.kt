package org.schabi.newpipe

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/**
 * Appearance preferences for the Compose shell.
 *
 * The stored values live in the default SharedPreferences under [KEY], the
 * same store the rest of the shell already uses. "white" is the user-facing
 * name for the light theme; the older stored value "light" is accepted as
 * an alias so existing installs keep their choice.
 */
internal object QPlayThemeMode {
    const val KEY = "muzik_theme_mode"
    const val DARK = "dark"
    const val WHITE = "white"
    const val SYSTEM = "system"

    /** Maps any stored value (including legacy "light") to a known mode. */
    fun normalize(value: String?): String = when (value) {
        DARK -> DARK
        WHITE, "light" -> WHITE
        else -> SYSTEM
    }
}

/**
 * Very subtle green / red / blue "water" wash drawn behind the content.
 *
 * Deliberately patla (thin): three soft classical wave strokes, a faint
 * diagonal tint, and scattered frosted-glass patches (iOS-type glass:
 * tinted rounded panes with a hairline edge) in blue / red / green, all at
 * low alpha (about 0.04-0.08, lighter on white than on dark) so the
 * familiar layout stays clean and premium, never heavy. White mode is
 * therefore not plain full-white: the white base shows through with glass
 * tints in between. No opaque base is painted, so the theme background
 * shows through and the effect works in both Dark and White modes.
 */
internal fun Modifier.qplayWaterWash(dark: Boolean): Modifier = drawWithCache {
    // Alpha stays in the 0.04-0.08 band; white mode gets the lighter end.
    val greenAlpha = if (dark) 0.07f else 0.045f
    val redAlpha = if (dark) 0.06f else 0.04f
    val blueAlpha = if (dark) 0.08f else 0.05f

    val tint = Brush.linearGradient(
        listOf(
            Color(0xFF2FBF71).copy(alpha = greenAlpha * 0.55f),
            Color.Transparent,
            Color(0xFFE5484D).copy(alpha = redAlpha * 0.45f),
            Color.Transparent,
            Color(0xFF3A86FF).copy(alpha = blueAlpha * 0.55f)
        )
    )

    fun wave(y1: Float, y2: Float, y3: Float, y4: Float): Path = Path().apply {
        moveTo(-size.width * 0.12f, size.height * y1)
        cubicTo(
            size.width * 0.18f, size.height * y2,
            size.width * 0.30f, size.height * y2,
            size.width * 0.52f, size.height * y3
        )
        cubicTo(
            size.width * 0.74f, size.height * y4,
            size.width * 0.88f, size.height * y3,
            size.width * 1.12f, size.height * y4
        )
    }

    val greenWave = wave(0.24f, 0.36f, 0.22f, 0.15f)
    val redWave = wave(0.58f, 0.46f, 0.62f, 0.52f)
    val blueWave = wave(0.86f, 0.74f, 0.88f, 0.78f)

    val greenBrush = Brush.linearGradient(
        listOf(
            Color(0xFF2FBF71).copy(alpha = greenAlpha),
            Color(0xFF7FE0AE).copy(alpha = greenAlpha * 0.6f)
        )
    )
    val redBrush = Brush.linearGradient(
        listOf(
            Color(0xFFE5484D).copy(alpha = redAlpha),
            Color(0xFFFF9AA5).copy(alpha = redAlpha * 0.6f)
        )
    )
    val blueBrush = Brush.linearGradient(
        listOf(
            Color(0xFF3A86FF).copy(alpha = blueAlpha),
            Color(0xFF8FC1FF).copy(alpha = blueAlpha * 0.6f)
        )
    )

    // Frosted-glass patches scattered through the background (beech-beech
    // mein): position/size as fractions of the surface, one tint each.
    // Fill alpha matches the wave band; the hairline edge is a touch
    // stronger so the pane reads as glass, still at most 0.08.
    class GlassPatch(
        val left: Float, val top: Float, val width: Float, val height: Float,
        val color: Color, val fillAlpha: Float
    )

    val glassPatches = listOf(
        GlassPatch(0.58f, 0.04f, 0.52f, 0.16f, Color(0xFF3A86FF), blueAlpha),
        GlassPatch(-0.14f, 0.30f, 0.46f, 0.15f, Color(0xFF2FBF71), greenAlpha),
        GlassPatch(0.66f, 0.47f, 0.48f, 0.15f, Color(0xFFE5484D), redAlpha),
        GlassPatch(-0.10f, 0.68f, 0.50f, 0.16f, Color(0xFF3A86FF), blueAlpha * 0.85f),
        GlassPatch(0.55f, 0.86f, 0.55f, 0.16f, Color(0xFF2FBF71), greenAlpha * 0.85f)
    )
    val glassRadius = CornerRadius(28.dp.toPx(), 28.dp.toPx())
    val glassEdgeWidth = 1.dp.toPx()

    onDrawBehind {
        drawRect(tint)
        drawPath(greenWave, greenBrush, style = Stroke(width = 26.dp.toPx(), cap = StrokeCap.Round))
        drawPath(redWave, redBrush, style = Stroke(width = 22.dp.toPx(), cap = StrokeCap.Round))
        drawPath(blueWave, blueBrush, style = Stroke(width = 24.dp.toPx(), cap = StrokeCap.Round))
        glassPatches.forEach { patch ->
            val topLeft = Offset(size.width * patch.left, size.height * patch.top)
            val patchSize = Size(size.width * patch.width, size.height * patch.height)
            // Frosted fill: tint fading diagonally, like light through glass.
            drawRoundRect(
                brush = Brush.linearGradient(
                    listOf(
                        patch.color.copy(alpha = patch.fillAlpha),
                        patch.color.copy(alpha = patch.fillAlpha * 0.45f)
                    ),
                    start = topLeft,
                    end = Offset(topLeft.x + patchSize.width, topLeft.y + patchSize.height)
                ),
                topLeft = topLeft,
                size = patchSize,
                cornerRadius = glassRadius
            )
            // Hairline glass edge.
            drawRoundRect(
                color = patch.color.copy(alpha = (patch.fillAlpha * 1.6f).coerceAtMost(0.08f)),
                topLeft = topLeft,
                size = patchSize,
                cornerRadius = glassRadius,
                style = Stroke(width = glassEdgeWidth)
            )
        }
    }
}
