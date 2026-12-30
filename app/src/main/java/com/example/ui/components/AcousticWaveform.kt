package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

@Composable
fun AcousticWaveformBar(
    rmsLevel: Float,
    isListening: Boolean,
    isProcessing: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 28
) {
    val activeColor = when {
        isListening -> MaterialTheme.colorScheme.tertiary
        isProcessing -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }
    val idleColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)

    val infinite = rememberInfiniteTransition(label = "waveform_phase")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isListening) 900 else 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "phase"
    )

    val animatedLevel by animateFloatAsState(
        targetValue = if (isListening) max(rmsLevel, 0.24f) else if (isProcessing) 0.35f else 0.08f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "rms_level"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
    ) {
        val slotW = size.width / barCount
        val barW = (slotW * 0.48f).coerceAtLeast(3.dp.toPx())
        val radius = barW / 2f
        val centerY = size.height / 2f

        for (i in 0 until barCount) {
            val normPos = abs(i - (barCount - 1) / 2f) / ((barCount - 1) / 2f)
            val envelope = 1f - (normPos * 0.68f)
            val wave = if (isListening || isProcessing) {
                val h1 = (sin(phase + i * 0.55f) * 0.5f + 0.5f)
                val h2 = (sin(phase * 1.6f - i * 0.32f) * 0.5f + 0.5f)
                (0.12f + animatedLevel * envelope * (0.4f + 0.6f * (0.65f * h1 + 0.35f * h2)))
                    .coerceIn(0.10f, 0.96f)
            } else {
                val subtle = (sin(phase * 0.5f + i * 0.4f) * 0.5f + 0.5f)
                0.09f + envelope * (0.07f + 0.05f * subtle)
            }

            val barH = (size.height * wave).coerceAtLeast(barW * 1.1f)
            val left = i * slotW + (slotW - barW) / 2f
            val top = centerY - barH / 2f
            val drawColor = if (isListening || isProcessing) {
                activeColor.copy(alpha = (0.55f + 0.45f * envelope).coerceIn(0.45f, 1f))
            } else {
                idleColor
            }
            drawRoundRect(
                color = drawColor,
                topLeft = Offset(left, top),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(radius, radius)
            )
        }
    }
}

@Composable
fun DictationOrbButton(
    isListening: Boolean,
    isInitializing: Boolean,
    isProcessing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor by animateColorAsState(
        targetValue = when {
            isListening -> MaterialTheme.colorScheme.tertiary
            isInitializing || isProcessing -> MaterialTheme.colorScheme.secondary
            else -> MaterialTheme.colorScheme.primary
        },
        label = "orb_bg"
    )
    val fgColor = when {
        isListening -> Color.White
        isInitializing || isProcessing -> MaterialTheme.colorScheme.onSecondary
        else -> MaterialTheme.colorScheme.onPrimary
    }

    val infinite = rememberInfiniteTransition(label = "orb_pulse")
    val pulseScale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.16f else 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isListening) 720 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(88.dp)
    ) {
        if (isListening || isProcessing) {
            Box(
                modifier = Modifier
                    .size(82.dp)
                    .scale(pulseScale)
                    .clip(CircleShape)
                    .background(bgColor.copy(alpha = 0.24f))
            )
        }
        Surface(
            shape = CircleShape,
            color = bgColor,
            shadowElevation = if (isListening) 10.dp else 4.dp,
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .testTag("dictation_orb_button")
                .clickable(onClick = onClick)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = when {
                        isListening -> Icons.Filled.Stop
                        isInitializing || isProcessing -> Icons.Filled.GraphicEq
                        else -> Icons.Filled.Mic
                    },
                    contentDescription = stringResource(R.string.cd_dictate_button),
                    tint = fgColor,
                    modifier = Modifier.size(30.dp)
                )
            }
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    accentColor: Color,
    containerColor: Color = accentColor.copy(alpha = 0.14f),
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
                maxLines = 1
            )
        }
    }
}
