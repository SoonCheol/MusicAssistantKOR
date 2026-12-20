package io.music_assistant.client.ui.compose.home.players

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import io.music_assistant.client.imageloader.rememberArtworkRequest
import io.music_assistant.client.ui.compose.common.painters.rememberPlaceholderPainter

/**
 * Visual-only KOR artwork replacement. Deliberately scoped to the artwork box:
 * the outer player pager (other output devices), vertical queue gestures,
 * transport controls and lyrics interaction remain unchanged.
 */
@Composable
internal fun TurntableArtwork(
    imageUrl: String?,
    title: String?,
    icon: ImageVector,
    playing: Boolean,
    trackKey: Pair<String?, String?>,
    color: Color,
    iconColor: Color,
) {
    // 12 RPM (one revolution every 5 seconds), shared by vinyl and album image.
    var rotationDegrees by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        if (playing) {
            var previousFrameNanos = 0L
            while (true) {
                withFrameNanos { frameNanos ->
                    if (previousFrameNanos != 0L) {
                        val elapsedSeconds = ((frameNanos - previousFrameNanos) / 1_000_000_000f)
                            .coerceIn(0f, 0.05f)
                        // 12 RPM = 72 degrees per second.
                        rotationDegrees = (rotationDegrees + elapsedSeconds * 72f) % 360f
                    }
                    previousFrameNanos = frameNanos
                }
            }
        }
    }
    // On an actively playing track change, lift the arm briefly before lowering it
    // onto the new cover. Paused or stopped tracks keep the arm parked.
    var armEngaged by remember { androidx.compose.runtime.mutableStateOf(playing) }
    LaunchedEffect(trackKey, playing) {
        if (!playing) {
            armEngaged = false
        } else {
            armEngaged = false
            delay(450)
            armEngaged = true
        }
    }
    val armProgress by animateFloatAsState(
        targetValue = if (armEngaged) 1f else 0f,
        animationSpec = tween(durationMillis = 300),
        label = "tonearm",
    )
    // Artwork is display-only; track swipes are recognized exclusively below transport.
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize(0.98f)
                .graphicsLayer {
                    rotationZ = rotationDegrees
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.minDimension * 0.49f
                val vinylRadius = radius * 0.94f
                drawCircle(Color(0xFFB4A99C).copy(alpha = 0.30f), radius = radius)
                drawCircle(
                    brush = Brush.verticalGradient(
                        0f to Color(0xFF050505),
                        0.32f to Color(0xFF0A0A0B),
                        0.47f to Color(0xFF242527),
                        0.52f to Color(0xFF353638),
                        0.57f to Color(0xFF202123),
                        0.72f to Color(0xFF080809),
                        1f to Color(0xFF030303),
                        startY = center.y - vinylRadius,
                        endY = center.y + vinylRadius,
                    ),
                    radius = vinylRadius,
                )
                for (n in 0..15) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.025f),
                        radius = vinylRadius * (0.68f + n * 0.020f),
                        style = Stroke(width = vinylRadius * 0.002f),
                    )
                }
            }
            val placeholder = rememberPlaceholderPainter(
                backgroundColor = color,
                iconColor = iconColor,
                icon = icon,
            )
            Box(
                modifier = Modifier.fillMaxSize(0.61f).clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (imageUrl != null) {
                    AsyncImage(
                        model = rememberArtworkRequest(imageUrl),
                        contentDescription = title,
                        placeholder = placeholder,
                        error = placeholder,
                        fallback = placeholder,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Image(
                        painter = placeholder,
                        contentDescription = title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            // The tonearm is independent of the rotating vinyl.
            val scale = size.minDimension
            val pivot = Offset(size.width * 0.88f, size.height * 0.055f)
            val restingBend = Offset(size.width * 0.96f, size.height * 0.30f)
            val playingBend = Offset(size.width * 0.88f, size.height * 0.27f)
            val restingTip = Offset(size.width * 0.93f, size.height * 0.42f)
            val playingTip = Offset(size.width * 0.795f, size.height * 0.37f)
            fun between(a: Offset, b: Offset) = Offset(
                a.x + (b.x - a.x) * armProgress,
                a.y + (b.y - a.y) * armProgress,
            )
            val bend = between(restingBend, playingBend)
            val tip = between(restingTip, playingTip)
            val armPath = Path().apply {
                moveTo(pivot.x, pivot.y)
                lineTo(bend.x, bend.y)
                cubicTo(
                    bend.x + scale * (1f - armProgress) * 0.01f,
                    bend.y + scale * 0.045f,
                    tip.x + scale * (0.015f + armProgress * 0.025f),
                    tip.y - scale * 0.035f,
                    tip.x,
                    tip.y,
                )
            }
            drawCircle(Color(0xFFC2C2C0), radius = scale * 0.037f, center = pivot)
            drawCircle(Color(0xFFD8D8D6), radius = scale * 0.032f, center = pivot)
            drawCircle(Color(0xFFE9E9E7), radius = scale * 0.020f, center = pivot)
            drawPath(
                armPath,
                color = Color(0xFFAEAEAC),
                style = Stroke(width = scale * 0.024f, cap = StrokeCap.Round),
            )
            drawPath(
                armPath,
                color = Color(0xFFE5E5E3),
                style = Stroke(width = scale * 0.018f, cap = StrokeCap.Round),
            )
            drawPath(
                armPath,
                color = Color.White.copy(alpha = 0.35f),
                style = Stroke(width = scale * 0.007f, cap = StrokeCap.Round),
            )
            rotate(degrees = 22f + armProgress * 24f, pivot = tip) {
                val headWidth = scale * 0.042f
                val headHeight = scale * 0.076f
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color(0xFFB8B8B6), Color(0xFFF0F0EE), Color(0xFFCCCCCA)),
                        startX = tip.x - headWidth / 2f,
                        endX = tip.x + headWidth / 2f,
                    ),
                    topLeft = Offset(tip.x - headWidth / 2f, tip.y - headHeight / 2f),
                    size = Size(headWidth, headHeight),
                    cornerRadius = CornerRadius(scale * 0.008f),
                )
            }
        }
    }
}
