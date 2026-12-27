package com.ian.gemmaassistant

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

val Violet = Color(0xFF7C3AED)
val Pink = Color(0xFFD9579F)
val Indigo = Color(0xFF4F46E5)
val Ink = Color(0xFF17121F)
val Muted = Color(0xFF746D80)
val Lilac = Color(0xFFF0EAFB)
val Backdrop = Brush.verticalGradient(listOf(Color(0xFFF7F5FA), Color(0xFFF1EBFC), Color(0xFFE2D2F9)))

val Colors = lightColorScheme(
    primary = Violet, onPrimary = Color.White,
    primaryContainer = Color(0xFFE6DAFC), onPrimaryContainer = Ink,
    secondaryContainer = Color(0xFFE6DAFC), onSecondaryContainer = Ink,
    background = Color(0xFFF7F5FA), onBackground = Ink,
    surface = Color.White, onSurface = Ink, onSurfaceVariant = Muted,
    surfaceContainer = Color.White, surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Lilac
)

// tombol mengecil saat ditekan
@Composable
fun Modifier.bounce(enabled: Boolean = true, shape: Shape, color: Color, onClick: () -> Unit): Modifier {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .9f else 1f, spring(dampingRatio = .5f), label = "tekan")
    return graphicsLayer { scaleX = scale; scaleY = scale }.clip(shape).background(color)
        .clickable(touch, LocalIndication.current, enabled = enabled, onClick = onClick)
}

@Composable
fun Orb(modifier: Modifier, active: Boolean = false) {
    var angle = 0f
    if (active) {
        val a by rememberInfiniteTransition(label = "orb").animateFloat(0f, 360f,
            infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "putar")
        angle = a
    }
    Canvas(modifier) {
        drawCircle(Brush.linearGradient(listOf(Color(0xFF5B16D6), Pink, Color(0xFFEBC4E4))))
        listOf(0f, 60f, 125f).forEach { base ->
            rotate(base + angle) {
                drawOval(Brush.linearGradient(listOf(Color(0x885B16D6), Color(0x22FFFFFF))),
                    Offset(size.width * .14f, 0f), Size(size.width * .72f, size.height))
            }
        }
    }
}

@Composable
fun RoundButton(onClick: () -> Unit, enabled: Boolean = true, dark: Boolean = false, content: @Composable () -> Unit) {
    Box(Modifier.size(44.dp).bounce(enabled, CircleShape, if (dark) Ink else Color.White, onClick), contentAlignment = Alignment.Center) {
        CompositionLocalProvider(LocalContentColor provides if (dark) Color.White else Ink, content)
    }
}

@Composable
fun ActionCard(icon: String, title: String, text: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.bounce(true, RoundedCornerShape(22.dp), Color.White, onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = .14f)), contentAlignment = Alignment.Center) { Text(icon) }
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(text, style = MaterialTheme.typography.bodySmall, color = Muted, minLines = 2)
    }
}
