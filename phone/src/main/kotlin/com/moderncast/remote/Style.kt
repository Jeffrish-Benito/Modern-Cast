package com.moderncast.remote

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick as semanticClick
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

val Display = FontFamily(Font(R.font.display_medium, FontWeight.Medium), Font(R.font.display_bold, FontWeight.Bold))
val Body = FontFamily(Font(R.font.text_regular), Font(R.font.text_semibold, FontWeight.SemiBold))
val Soft = Color(0xFFCDB9F5)
val Violet = Color(0xFF8E45FF)
val Orchid = Color(0xFFD65BFF)
val Night = Brush.linearGradient(listOf(Color(0xFF16052F), Color(0xFF2C0A5C), Color(0xFF4A137C)))
val Glow = Brush.linearGradient(listOf(Violet, Orchid))
val Mist = Brush.linearGradient(listOf(Color(0x4DA66BFF), Color(0x1FD65BFF)))

/** Every button: a ripple of water from the finger, and never a selection box. */
fun Modifier.water(shape: Shape = RoundedCornerShape(50), onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val click by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLong)
    val wave = remember { Animatable(1f) }
    var at by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val holds = onLong != null
    this.clip(shape)
        .drawWithContent {
            drawContent()
            val t = wave.value
            if (t < 1f) {
                val reach = size.maxDimension * t + 8f
                drawCircle(Color.White.copy(alpha = (1 - t) * .18f), reach, at)
                drawCircle(Color.White.copy(alpha = (1 - t) * .55f), reach, at, style = Stroke(3f))
                drawCircle(Color.White.copy(alpha = (1 - t) * .35f), reach * .6f, at, style = Stroke(2f))
            }
        }
        .pointerInput(holds) {
            val buzz: (Offset) -> Unit = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                long?.invoke()
            }
            val held: ((Offset) -> Unit)? = if (holds) buzz else null
            detectTapGestures(
                onPress = { point ->
                    at = point
                    scope.launch { wave.snapTo(0f); wave.animateTo(1f, tween(600)) }
                },
                onLongPress = held,
                onTap = { click() })
        }
        .semantics { semanticClick(action = { click(); true }) }
}

/** A round icon button. */
@Composable
fun Orb(icon: ImageVector, label: String, size: Dp = 52.dp, bright: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(size).water(CircleShape, onClick = onClick).background(if (bright) Glow else Mist), Alignment.Center) {
        Icon(icon, label, Modifier.size(size * .48f), tint = Color.White)
    }
}

/** A small rounded button with words. */
@Composable
fun Pill(text: String, bright: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.water(onClick = onClick).background(if (bright) Glow else Mist).padding(horizontal = 16.dp, vertical = 11.dp)) {
        Text(text, fontSize = 14.sp, fontFamily = Body, color = Color.White, maxLines = 1)
    }
}
