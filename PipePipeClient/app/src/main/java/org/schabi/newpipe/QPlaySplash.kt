package org.schabi.newpipe

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * Premium animated splash overlay.
 *
 * Shown over the already-composing app for a short fixed beat, then fades
 * out. It never delays startup work: the real UI (SecurityGate / home)
 * composes underneath from the first frame, so networking and consent
 * checks run while the animation plays. Total visible time is capped
 * (~1.1s including fade) even on a slow first frame.
 */
@Composable
internal fun QPlaySplashOverlay(dark: Boolean, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(true) }
    val fade = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        delay(780)
        fade.animateTo(0f, tween(durationMillis = 320, easing = FastOutSlowInEasing))
        visible = false
    }

    Box(Modifier.fillMaxSize()) {
        content()
        if (visible) {
            QPlaySplashContent(
                dark = dark,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = fade.value }
            )
        }
    }
}

@Composable
private fun QPlaySplashContent(dark: Boolean, modifier: Modifier = Modifier) {
    val cyan = Color(0xFF22D3EE)
    val violet = Color(0xFFA78BFA)
    val base = if (dark) Color(0xFF0B0F14) else Color(0xFFF7FAFE)

    // Logo entrance: spring scale + fade, one shot.
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 120f))
    }

    // Continuous motion while visible: rotating ring arc + spectrum bars.
    val transition = rememberInfiniteTransition(label = "qplay-splash")
    val ringAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
        label = "ring"
    )
    val wave by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Restart),
        label = "wave"
    )

    Box(
        modifier = modifier
            .background(base)
            .qplayWaterWash(dark),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                // Rotating cyan-violet ring around the logo.
                Canvas(
                    Modifier
                        .size(168.dp)
                        .graphicsLayer { alpha = enter.value.coerceIn(0f, 1f) }
                ) {
                    val stroke = 3.dp.toPx()
                    val inset = stroke / 2f
                    drawArc(
                        brush = Brush.sweepGradient(listOf(cyan, violet, cyan)),
                        startAngle = ringAngle,
                        sweepAngle = 270f,
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    drawCircle(
                        color = (if (dark) Color.White else Color(0xFF17202D))
                            .copy(alpha = 0.08f),
                        radius = size.minDimension / 2f - stroke,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
                Image(
                    painter = painterResource(R.drawable.qplay_logo),
                    contentDescription = "QPlay",
                    modifier = Modifier
                        .size(124.dp)
                        .graphicsLayer {
                            val s = 0.72f + 0.28f * enter.value
                            scaleX = s
                            scaleY = s
                            alpha = enter.value.coerceIn(0f, 1f)
                        }
                        .clip(RoundedCornerShape(30.dp))
                )
            }

            Spacer(Modifier.height(26.dp))

            Text(
                text = "QPlay",
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.graphicsLayer {
                    alpha = enter.value.coerceIn(0f, 1f)
                    translationY = (1f - enter.value.coerceIn(0f, 1f)) * 18f
                }
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "WATCH  ·  LISTEN  ·  PLAY",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 3.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.graphicsLayer {
                    alpha = enter.value.coerceIn(0f, 1f)
                }
            )

            Spacer(Modifier.height(34.dp))

            // Animated spectrum bars (lighting style), cyan -> violet.
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.height(34.dp)
            ) {
                repeat(9) { i ->
                    val phase = wave + i * 0.55f
                    val h = 8f + 22f * (0.5f + 0.5f * sin(phase))
                    Canvas(Modifier.width(5.dp).height(34.dp)) {
                        val barH = h.dp.toPx()
                        drawRoundRect(
                            brush = Brush.verticalGradient(listOf(cyan, violet)),
                            topLeft = Offset(0f, (size.height - barH) / 2f),
                            size = Size(size.width, barH),
                            cornerRadius = CornerRadius(size.width / 2f, size.width / 2f)
                        )
                    }
                }
            }
        }
    }
}
