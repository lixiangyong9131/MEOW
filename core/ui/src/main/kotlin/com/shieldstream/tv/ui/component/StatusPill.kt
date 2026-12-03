package com.shieldstream.tv.ui.component

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shieldstream.tv.ui.theme.AppColors
import com.shieldstream.tv.ui.theme.AppShapes

/**
 * Small translucent label drawn over artwork, e.g. "New episode". The accent dot marks news; pass
 * `dot = false` for neutral labels such as remaining time. The shape is drawn directly instead of
 * clipped because some TV render paths drop clips on scaled layers.
 */
@Composable
fun StatusPill(
    text: String,
    modifier: Modifier = Modifier,
    dot: Boolean = true,
    icon: ImageVector? = null,
) {
    Row(
        modifier = modifier
            .background(AppColors.PillScrim, AppShapes.Pill)
            .padding(start = if (dot || icon != null) 7.dp else 8.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            if (text.isNotEmpty()) Spacer(Modifier.width(4.dp))
        } else if (dot) {
            Box(Modifier.size(6.dp).background(AppColors.Highlight, CircleShape))
            Spacer(Modifier.width(5.dp))
        }
        if (text.isNotEmpty()) {
            Text(
                text = text,
                color = Color.White,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * Plan A mobile cache corner badge:
 * - Cached (`isCaching == false`): dark capsule with white border, [AppIcons.CloudDone] + optional count.
 * - Caching (`isCaching == true`): dark capsule with animated downward arrow inside the cloud + optional %
 *   and a 2.dp progress bar along the bottom.
 */
@Composable
fun CacheStatusPill(
    text: String,
    modifier: Modifier = Modifier,
    isCaching: Boolean = false,
    progress: Float? = null,
) {
    val bgAlpha = if (isCaching) 0.75f else 0.70f
    val borderAlpha = if (isCaching) 0.20f else 0.15f
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .width(IntrinsicSize.Max)
            .background(Color.Black.copy(alpha = bgAlpha), AppShapes.Pill)
            .border(1.dp, Color.White.copy(alpha = borderAlpha), AppShapes.Pill)
            .padding(
                start = 6.dp,
                end = if (text.isNotEmpty()) 7.dp else 6.dp,
                top = 3.dp,
                bottom = if (isCaching && progress != null) 2.dp else 3.dp,
            ),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (isCaching) {
                AnimatedCachingCloudIcon(modifier = Modifier.size(13.dp))
            } else {
                CloudDoneCheckIcon(modifier = Modifier.size(13.dp))
            }
            if (text.isNotEmpty()) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = text,
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (isCaching && progress != null) {
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.20f)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.coerceIn(0.05f, 1f))
                        .background(AppColors.Accent, RoundedCornerShape(50)),
                )
            }
        }
    }
}

private val CloudSilhouettePath: Path by lazy {
    Path().apply {
        moveTo(19.35f, 10.04f)
        cubicTo(18.67f, 6.59f, 15.64f, 4f, 12f, 4f)
        cubicTo(9.11f, 4f, 6.6f, 5.64f, 5.35f, 8.04f)
        cubicTo(2.34f, 8.36f, 0f, 10.91f, 0f, 14f)
        cubicTo(0f, 17.31f, 2.69f, 20f, 6f, 20f)
        lineTo(19f, 20f)
        cubicTo(21.76f, 20f, 24f, 17.76f, 24f, 15f)
        cubicTo(24f, 12.36f, 21.95f, 10.22f, 19.35f, 10.04f)
        close()
    }
}

private val CloudDoneMarkPath: Path by lazy {
    Path().apply {
        moveTo(7.4f, 13.0f)
        lineTo(10.6f, 16.2f)
        lineTo(16.8f, 9.8f)
    }
}

@Composable
fun CloudDoneCheckIcon(
    modifier: Modifier = Modifier,
    cloudColor: Color = Color.White.copy(alpha = 0.94f),
    checkColor: Color = AppColors.Accent,
) {
    Canvas(modifier) {
        val sx = size.width / 24f
        val sy = size.height / 24f
        scale(sx, sy, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(CloudSilhouettePath, color = cloudColor)
            drawPath(
                path = CloudDoneMarkPath,
                color = checkColor,
                style = Stroke(width = 2.7f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
fun AnimatedCachingCloudIcon(
    modifier: Modifier = Modifier,
    cloudColor: Color = Color.White.copy(alpha = 0.94f),
    arrowColor: Color? = null,
) {
    val transition = rememberInfiniteTransition(label = "cachingCloud")
    val phaseState = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1150, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "arrowPhase",
    )
    val arrowPath = remember {
        Path().apply {
            moveTo(16.8f, 12.8f)
            lineTo(12f, 17.8f)
            lineTo(7.2f, 12.8f)
            lineTo(10.1f, 12.8f)
            lineTo(10.1f, 8.6f)
            lineTo(13.9f, 8.6f)
            lineTo(13.9f, 12.8f)
            close()
        }
    }
    val accent = arrowColor ?: AppColors.Accent
    // Seamless conveyor inside the cloud silhouette: as one arrow exits past the bottom edge
    // (y >= 20), the next enters from the top edge (y <= 4) with identical cycle endpoints.
    val cycleSpan = 22.8f
    Canvas(modifier) {
        val phase = phaseState.value
        val offset1 = -11.4f + phase * cycleSpan
        val offset2 = offset1 - cycleSpan
        val sx = size.width / 24f
        val sy = size.height / 24f
        scale(sx, sy, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(CloudSilhouettePath, color = cloudColor)
            clipPath(CloudSilhouettePath) {
                translate(top = offset1) {
                    drawPath(arrowPath, color = accent)
                }
                translate(top = offset2) {
                    drawPath(arrowPath, color = accent)
                }
            }
        }
    }
}
