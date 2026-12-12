package com.gpsphotostamp.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.ui.theme.EmeraldOk
import com.gpsphotostamp.app.ui.theme.SkyAccent
import com.gpsphotostamp.app.ui.theme.TextPrimary
import com.gpsphotostamp.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin

private val SplashCursiveFont = FontFamily(Font(R.font.pacifico_regular))

/**
 * Animated GPS-Camera launch splash screen featuring expanding radar pulses,
 * a rotating precision compass ring, bouncing golden-amber GPS pin emblem,
 * stylish cursive English title, and smooth fade/zoom exit. Tap anywhere to skip.
 */
@Composable
fun SplashOverlay(
    versionName: String,
    appTitle: String = "GPS Photo Stamp",
    onFinished: () -> Unit
) {
    val emblemScale = remember { Animatable(0.55f) }
    val emblemAlpha = remember { Animatable(0f) }
    val titleAlpha = remember { Animatable(0f) }
    val titleOffsetY = remember { Animatable(28f) }
    val progressAnim = remember { Animatable(0f) }
    val exitAlpha = remember { Animatable(1f) }
    val exitScale = remember { Animatable(1f) }

    val infinite = rememberInfiniteTransition(label = "splash_radar")
    val radarPhase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar_phase"
    )
    val compassRotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "compass_rot"
    )

    LaunchedEffect(Unit) {
        launch {
            emblemAlpha.animateTo(1f, tween(320))
        }
        launch {
            emblemScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessLow
                )
            )
        }
        launch {
            delay(180L)
            launch { titleAlpha.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
            launch { titleOffsetY.animateTo(0f, tween(460, easing = FastOutSlowInEasing)) }
        }
        launch {
            delay(120L)
            progressAnim.animateTo(1f, tween(1300, easing = FastOutSlowInEasing))
        }

        delay(1520L)
        launch { exitScale.animateTo(1.06f, tween(340, easing = FastOutSlowInEasing)) }
        exitAlpha.animateTo(0f, tween(340, easing = FastOutSlowInEasing))
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = exitAlpha.value
                scaleX = exitScale.value
                scaleY = exitScale.value
            }
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF132542),
                        Color(0xFF0B1320),
                        Color(0xFF060B14)
                    )
                )
            )
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() }
            ) {
                onFinished()
            }
    ) {
        // Subtle lat/lng topographic grid + corner camera viewfinder brackets
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gridStep = 72.dp.toPx()
            val gridColor = Color(0x1438BDF8)
            var x = (size.width % gridStep) / 2f
            while (x < size.width) {
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += gridStep
            }
            var y = (size.height % gridStep) / 2f
            while (y < size.height) {
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += gridStep
            }

            // Camera viewfinder corner brackets
            val pad = 28.dp.toPx()
            val arm = 26.dp.toPx()
            val bracketColor = Color(0x4538BDF8)
            val stroke = 2.dp.toPx()
            // Top-left
            drawLine(bracketColor, Offset(pad, pad), Offset(pad + arm, pad), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(pad, pad), Offset(pad, pad + arm), stroke, StrokeCap.Round)
            // Top-right
            drawLine(bracketColor, Offset(size.width - pad, pad), Offset(size.width - pad - arm, pad), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(size.width - pad, pad), Offset(size.width - pad, pad + arm), stroke, StrokeCap.Round)
            // Bottom-left
            drawLine(bracketColor, Offset(pad, size.height - pad), Offset(pad + arm, size.height - pad), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(pad, size.height - pad), Offset(pad, size.height - pad - arm), stroke, StrokeCap.Round)
            // Bottom-right
            drawLine(bracketColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad - arm, size.height - pad), stroke, StrokeCap.Round)
            drawLine(bracketColor, Offset(size.width - pad, size.height - pad), Offset(size.width - pad, size.height - pad - arm), stroke, StrokeCap.Round)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Spacer(modifier = Modifier.weight(1f))

            // Animated GPS Radar + Compass + Pin Emblem
            Box(
                modifier = Modifier
                    .size(210.dp)
                    .graphicsLayer {
                        scaleX = emblemScale.value
                        scaleY = emblemScale.value
                        alpha = emblemAlpha.value
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val maxR = size.minDimension / 2f

                    // 3 staggered expanding GPS radar pulse rings
                    for (i in 0..2) {
                        val p = (radarPhase + i / 3f) % 1f
                        val radius = maxR * (0.36f + p * 0.64f)
                        val ringAlpha = (1f - p) * 0.42f
                        drawCircle(
                            color = if (i == 1) Color(0xFFFBBF24).copy(alpha = ringAlpha)
                            else SkyAccent.copy(alpha = ringAlpha),
                            radius = radius,
                            center = Offset(cx, cy),
                            style = Stroke(width = 2.2.dp.toPx())
                        )
                    }

                    // Rotating precision compass ticks ring
                    val compassR = maxR * 0.56f
                    rotate(degrees = compassRotation, pivot = Offset(cx, cy)) {
                        drawCircle(
                            color = Color(0x3838BDF8),
                            radius = compassR,
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                        for (deg in 0 until 360 step 15) {
                            val rad = Math.toRadians(deg.toDouble())
                            val isCardinal = deg % 90 == 0
                            val tickLen = if (isCardinal) 10.dp.toPx() else 4.5.dp.toPx()
                            val inner = compassR - tickLen
                            val sx = cx + (inner * cos(rad)).toFloat()
                            val sy = cy + (inner * sin(rad)).toFloat()
                            val ex = cx + (compassR * cos(rad)).toFloat()
                            val ey = cy + (compassR * sin(rad)).toFloat()
                            drawLine(
                                color = if (isCardinal) Color(0xFFFBBF24) else Color(0x8838BDF8),
                                start = Offset(sx, sy),
                                end = Offset(ex, ey),
                                strokeWidth = if (isCardinal) 2.2.dp.toPx() else 1.2.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }

                    // Glowing glass center medallion
                    val badgeR = maxR * 0.39f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0xFF1E3A5F), Color(0xFF0E1B30)),
                            center = Offset(cx, cy),
                            radius = badgeR
                        ),
                        radius = badgeR,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color(0xAA38BDF8),
                        radius = badgeR,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.dp.toPx())
                    )

                    // Golden halo glow beneath pin tip
                    val haloY = cy + badgeR * 0.42f
                    drawCircle(
                        color = Color(0x55FBBF24),
                        radius = badgeR * 0.24f,
                        center = Offset(cx, haloY)
                    )
                    drawCircle(
                        color = Color(0xCCF59E0B),
                        radius = badgeR * 0.24f,
                        center = Offset(cx, haloY),
                        style = Stroke(width = 1.8.dp.toPx())
                    )

                    // Signature teardrop GPS pin with camera-lens amber core
                    val pinR = badgeR * 0.34f
                    val tipY = haloY + badgeR * 0.04f
                    val headCy = tipY - pinR * 1.65f
                    val pinPath = Path().apply {
                        moveTo(cx, tipY)
                        cubicTo(
                            cx - pinR * 1.18f, tipY - pinR * 0.85f,
                            cx - pinR * 1.12f, headCy - pinR * 0.95f,
                            cx, headCy - pinR * 0.95f
                        )
                        cubicTo(
                            cx + pinR * 1.12f, headCy - pinR * 0.95f,
                            cx + pinR * 1.18f, tipY - pinR * 0.85f,
                            cx, tipY
                        )
                        close()
                    }
                    drawPath(pinPath, Color(0xFF0B1320))
                    drawPath(pinPath, Color(0xFFFBBF24), style = Stroke(width = 2.2.dp.toPx()))
                    drawCircle(
                        color = Color(0xFFFBBF24),
                        radius = pinR * 0.44f,
                        center = Offset(cx, headCy)
                    )
                    drawCircle(
                        color = Color(0xFF0B1320),
                        radius = pinR * 0.19f,
                        center = Offset(cx, headCy)
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Staggered Stylish Cursive English Title & Feature Pill Reveal
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    alpha = titleAlpha.value
                    translationY = titleOffsetY.value
                }
            ) {
                Text(
                    text = appTitle,
                    style = TextStyle(
                        fontFamily = SplashCursiveFont,
                        fontSize = 36.sp,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xFFF8FAFC),
                                Color(0xFF7DD3FC),
                                Color(0xFFFBBF24)
                            )
                        ),
                        shadow = Shadow(
                            color = Color(0x6638BDF8),
                            offset = Offset(0f, 4f),
                            blurRadius = 16f
                        )
                    )
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Geo-Tagged Moments • Precision Maps",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.6.sp
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0x2238BDF8))
                        .border(1.dp, Color(0x5538BDF8), RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(EmeraldOk)
                    )
                    Text(
                        text = "LIVE GPS  •  MAP  •  EXIF",
                        color = SkyAccent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            // Bottom animated progress bar + version label
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.alpha(titleAlpha.value)
            ) {
                Canvas(
                    modifier = Modifier
                        .width(150.dp)
                        .height(4.dp)
                ) {
                    drawRoundRect(
                        color = Color(0x3394A3B8),
                        cornerRadius = CornerRadius(4f, 4f),
                        size = size
                    )
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(SkyAccent, Color(0xFFFBBF24), EmeraldOk)
                        ),
                        cornerRadius = CornerRadius(4f, 4f),
                        size = Size(size.width * progressAnim.value, size.height)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "v$versionName",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}
