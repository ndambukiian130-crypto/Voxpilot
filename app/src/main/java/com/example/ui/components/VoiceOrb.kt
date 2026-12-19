package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.AmberGuide
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.ElectricTealGlow
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.ObsidianBg
import kotlin.math.PI
import kotlin.math.sin

enum class OrbVisualMode {
    IDLE,
    LISTENING,
    PLANNING,
}

@Composable
fun VoiceOrb(
    mode: OrbVisualMode,
    rmsLevel: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "orb_transition")

    val breath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb_breath",
    )

    val sweepAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "orb_sweep",
    )

    val smoothRms by animateFloatAsState(
        targetValue = rmsLevel.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = 380f, dampingRatio = 0.65f),
        label = "orb_rms",
    )

    val accentColor by animateColorAsState(
        targetValue = when (mode) {
            OrbVisualMode.IDLE -> ElectricTeal
            OrbVisualMode.LISTENING -> ElectricTealGlow
            OrbVisualMode.PLANNING -> AmberGuide
        },
        animationSpec = tween(260),
        label = "orb_accent",
    )

    val coreColor by animateColorAsState(
        targetValue = when (mode) {
            OrbVisualMode.IDLE -> MaterialTheme.colorScheme.primaryContainer
            OrbVisualMode.LISTENING -> ElectricTeal
            OrbVisualMode.PLANNING -> Color(0xFF2B210E)
        },
        animationSpec = tween(260),
        label = "orb_core",
    )

    val desc = when (mode) {
        OrbVisualMode.LISTENING -> stringResource(R.string.voice_stop_desc)
        else -> stringResource(R.string.voice_mic_desc)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(216.dp)
            .semantics { contentDescription = desc },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = size.minDimension
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseCoreRadius = minDim * 0.25f

            // Ambient radial glow behind the hardware orb
            val glowFactor = when (mode) {
                OrbVisualMode.IDLE -> 0.40f + breath * 0.08f
                OrbVisualMode.LISTENING -> 0.46f + smoothRms * 0.14f
                OrbVisualMode.PLANNING -> 0.44f + breath * 0.08f
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (mode == OrbVisualMode.LISTENING) 0.34f else 0.20f),
                        accentColor.copy(alpha = 0.05f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = minDim * glowFactor,
                ),
                radius = minDim * glowFactor,
                center = center,
            )

            // Outer concentric acoustic rings
            val ringCount = 3
            for (i in 1..ringCount) {
                val expansion = when (mode) {
                    OrbVisualMode.LISTENING -> smoothRms * (14f * i) + sin((breath + i * 0.33f) * PI).toFloat() * 5f
                    OrbVisualMode.PLANNING -> breath * (8f * i)
                    OrbVisualMode.IDLE -> breath * (5f * i)
                }
                val r = baseCoreRadius + (minDim * 0.08f * i) + expansion
                val alpha = (0.34f - i * 0.09f).coerceAtLeast(0.06f)
                drawCircle(
                    color = accentColor.copy(alpha = alpha),
                    radius = r,
                    center = center,
                    style = Stroke(width = if (mode == OrbVisualMode.LISTENING) 2.5f else 1.5f),
                )
            }

            // Planning spinner arc
            if (mode == OrbVisualMode.PLANNING) {
                val arcRadius = baseCoreRadius + minDim * 0.06f
                drawArc(
                    color = AmberGuide,
                    startAngle = sweepAngle,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(center.x - arcRadius, center.y - arcRadius),
                    size = Size(arcRadius * 2f, arcRadius * 2f),
                    style = Stroke(width = 6f, cap = StrokeCap.Round),
                )
            }

            // Inner metallic bezel ring
            drawCircle(
                color = if (mode == OrbVisualMode.IDLE) GraphiteElevated else accentColor.copy(alpha = 0.5f),
                radius = baseCoreRadius + 8f,
                center = center,
                style = Stroke(width = 2.5f),
            )

            // Core circular button face
            drawCircle(
                brush = Brush.linearGradient(
                    colors = if (mode == OrbVisualMode.LISTENING) {
                        listOf(ElectricTealGlow, ElectricTeal)
                    } else {
                        listOf(coreColor.copy(alpha = 0.95f), ObsidianBg.copy(alpha = 0.9f))
                    },
                    start = Offset(center.x - baseCoreRadius, center.y - baseCoreRadius),
                    end = Offset(center.x + baseCoreRadius, center.y + baseCoreRadius),
                ),
                radius = baseCoreRadius + if (mode == OrbVisualMode.LISTENING) smoothRms * 10f else 0f,
                center = center,
            )
        }

        // Tactile circular touch target inside orb
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(112.dp)
                .clip(CircleShape)
                .testTag("voice_orb_button")
                .clickable(
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true, color = accentColor),
                    onClick = onClick,
                ),
        ) {
            val icon = when (mode) {
                OrbVisualMode.IDLE -> Icons.Rounded.Mic
                OrbVisualMode.LISTENING -> Icons.Rounded.Stop
                OrbVisualMode.PLANNING -> Icons.Rounded.AutoAwesome
            }
            val iconTint = when (mode) {
                OrbVisualMode.LISTENING -> ObsidianBg
                OrbVisualMode.PLANNING -> AmberGuide
                OrbVisualMode.IDLE -> ElectricTeal
            }
            Icon(
                imageVector = icon,
                contentDescription = desc,
                tint = iconTint,
                modifier = Modifier.size(42.dp),
            )
        }
    }
}
