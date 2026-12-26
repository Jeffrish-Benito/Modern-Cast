package com.moderncast.tv

import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

private val Muted = Color(0xFFB4B6C8)

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun TvScreen(tv: TvController, problem: String) {
    // Every TV gets the same 960dp wide layout
    val density = LocalDensity.current
    val width = LocalConfiguration.current.screenWidthDp
    val fitted = Density(density.density * width / 960f, 1f)
    val accent = runCatching { Color(android.graphics.Color.parseColor(tv.accent)) }.getOrDefault(Color(0xFF8B7CFF))

    CompositionLocalProvider(LocalDensity provides fitted) {
        MaterialTheme(colorScheme = darkColorScheme(primary = accent)) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                    val video = tv.type == "video" && (tv.state == "loading" || tv.state == "playing" || tv.state == "paused")
                    if (video) AndroidView({ context ->
                        PlayerView(context).apply {
                            useController = false
                            isFocusable = false
                            layoutParams = ViewGroup.LayoutParams(-1, -1)
                            player = tv.player
                        }
                    }, Modifier.fillMaxSize(), onRelease = { it.player = null }, update = {
                        it.resizeMode = when (tv.scale) {
                            "fill" -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            "stretch" -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        }
                    })

                    // The phone's screen always fits whole, whatever the video setting is
                    if (tv.state == "mirror") AndroidView({ context ->
                        SurfaceView(context).apply {
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(h: SurfaceHolder) { tv.mirrorSurface = h.surface }
                                override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, height: Int) {}
                                override fun surfaceDestroyed(h: SurfaceHolder) { tv.mirrorSurface = null }
                            })
                        }
                    }, Modifier.aspectRatio(tv.mirrorRatio))

                    tv.photo?.let { Photo(it, tv.rotation, tv.scale) }
                    if (tv.type == "audio" && (tv.state == "playing" || tv.state == "paused")) Music(tv.name, accent, tv.state == "playing")

                    val waiting = tv.state == "idle" || tv.state == "ended" || tv.state == "error"
                    AnimatedVisibility(waiting, enter = fadeIn(), exit = fadeOut()) {
                        Home(tv.home, tv.pin, problem.ifEmpty { tv.error }, accent)
                    }

                    if (tv.loading) Splash()
                    else if (tv.buffering) CircularProgressIndicator(Modifier.size(56.dp), color = accent)
                    // problems that happen while something is playing
                    if (tv.error.isNotEmpty() && !waiting) Text(tv.error, Modifier.align(Alignment.TopCenter).padding(32.dp)
                        .background(Color(0xE6121725), RoundedCornerShape(16.dp)).padding(horizontal = 20.dp, vertical = 12.dp))

                    if (tv.subtitle.isNotEmpty()) Text(tv.subtitle,
                        Modifier.align(Alignment.BottomCenter).padding(horizontal = 48.dp)
                            .padding(bottom = if (tv.controlsVisible) 128.dp else 40.dp)
                            .background(Color.Black.copy(alpha = .45f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp),
                        color = if (tv.subYellow) Color.Yellow else Color.White, fontSize = tv.subSize.sp,
                        lineHeight = (tv.subSize * 1.25f).sp, textAlign = TextAlign.Center)

                    AnimatedVisibility(tv.titleVisible, Modifier.align(Alignment.TopStart), fadeIn(), fadeOut()) {
                        Text(tv.name, Modifier.padding(40.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    }

                    AnimatedVisibility(tv.controlsVisible, Modifier.align(Alignment.BottomCenter),
                        slideInVertically { it } + fadeIn(), slideOutVertically { it } + fadeOut()) {
                        Row(Modifier.padding(horizontal = 48.dp, vertical = 30.dp).shadow(16.dp, RoundedCornerShape(24.dp))
                            .background(Color(0xE6121725), RoundedCornerShape(24.dp)).padding(horizontal = 24.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            // The icon is what OK does next: play when paused, pause when playing
                            Icon(if (tv.state == "paused") Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, Modifier.size(34.dp))
                            LinearProgressIndicator({ if (tv.duration > 0) tv.position.toFloat() / tv.duration else 0f },
                                Modifier.weight(1f).padding(horizontal = 20.dp).height(8.dp), color = accent)
                            Text("${clock(tv.position)} / ${clock(tv.duration)}", fontSize = 18.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Photo(bitmap: android.graphics.Bitmap, rotation: Int, scale: String) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        val turned = rotation % 180 != 0
        Image(bitmap.asImageBitmap(), null,
            Modifier.requiredSize(if (turned) maxHeight else maxWidth, if (turned) maxWidth else maxHeight).rotate(rotation.toFloat()),
            contentScale = when (scale) { "fill" -> ContentScale.Crop; "stretch" -> ContentScale.FillBounds; else -> ContentScale.Fit })
    }
}

@Composable
private fun breathe(duration: Int = 1400): Float {
    val value by rememberInfiniteTransition(label = "breathe").animateFloat(0f, 1f,
        infiniteRepeatable(tween(duration), RepeatMode.Reverse), label = "value")
    return value
}

@Composable
private fun Logo(modifier: Modifier) {
    Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF9B8CFF), Color(0xFF4B36C4))), RoundedCornerShape(22))) {
        Image(painterResource(R.drawable.ic_fg), null, Modifier.fillMaxSize())
    }
}

@Composable
private fun Splash() {
    Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
        Logo(Modifier.size(96.dp).alpha(.35f + .65f * breathe(900)))
    }
}

@Composable
private fun Music(name: String, accent: Color, playing: Boolean) {
    Column(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(accent.copy(alpha = .5f), Color(0xFF101118)))),
        Arrangement.Center, Alignment.CenterHorizontally) {
        val pulse = if (playing) breathe() else 0f
        Box(Modifier.size((210 + 14 * pulse).dp).shadow(24.dp, CircleShape)
            .background(Brush.linearGradient(listOf(accent, accent.copy(alpha = .5f))), CircleShape), Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(96.dp))
        }
        Text(name, Modifier.padding(horizontal = 80.dp, vertical = 32.dp), fontSize = 28.sp,
            fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center)
    }
}

/** An animated cinema: a screen with a play button and a floating popcorn-bright row of lights. */
@Composable
private fun Scene(accent: Color, modifier: Modifier) {
    val t = breathe(2600)
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = .35f + .15f * t), Color.Transparent)), w * .55f)
            drawRoundRect(Color(0xFF2A2842), Offset(w * .08f, h * .14f), Size(w * .84f, h * .58f), CornerRadius(36f))
            drawRoundRect(Brush.linearGradient(listOf(accent, Color(0xFF171533))), Offset(w * .11f, h * .18f),
                Size(w * .78f, h * .50f), CornerRadius(24f))
            drawRoundRect(Color(0xFF4A4866), Offset(w * .38f, h * .76f), Size(w * .24f, h * .03f), CornerRadius(12f))
            for (i in 0..6) drawCircle(accent.copy(alpha = if (i % 2 == 0) .3f + .7f * t else 1f - .7f * t), 7f,
                Offset(w * (.2f + i * .1f), h * .88f))
        }
        Icon(Icons.Rounded.PlayCircle, null, Modifier.offset(y = (-18 + 8 * t).dp).size(96.dp))
    }
}

@Composable
private fun Home(mode: String, pin: String, error: String, accent: Color) {
    val glow = breathe(3200)
    Column(Modifier.fillMaxSize().background(Color(0xFF101118))
        .background(Brush.radialGradient(listOf(accent.copy(alpha = .18f + .12f * glow), Color.Transparent), Offset.Zero, 1600f))
        .padding(horizontal = 56.dp, vertical = 34.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(Modifier.size(40.dp))
            Text("Modern Cast", Modifier.padding(start = 14.dp).weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            var now by remember { mutableStateOf("") }
            LaunchedEffect(Unit) {
                while (true) {
                    now = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date())
                    kotlinx.coroutines.delay(10000)
                }
            }
            Text(now, fontSize = 22.sp, color = Muted)
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(mode, Modifier.weight(1.15f), label = "home") { current ->
                Column {
                    Text(when (current) { "ended" -> "That's a wrap"; "linked" -> "You're connected"; else -> "Movie night\nstarts here" },
                        fontSize = 42.sp, lineHeight = 46.sp, fontWeight = FontWeight.Bold)
                    Text(when (current) { "ended" -> "Pick what's next on your phone"; "linked" -> "Choose a movie, photo or song on your phone"
                        else -> "Open Modern Cast on your phone and type" },
                        Modifier.padding(top = 12.dp, bottom = 22.dp), color = Muted, fontSize = 18.sp)
                    if (current == "ready") Row(Modifier.shadow(12.dp, RoundedCornerShape(48.dp))
                        .background(Color(0xFF1C1C2C), RoundedCornerShape(48.dp)).border(2.dp, accent, RoundedCornerShape(48.dp))
                        .padding(horizontal = 28.dp, vertical = 14.dp)) {
                        Text(pin.take(3) + "  " + pin.drop(3), fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = 8.sp)
                    }
                }
            }
            Scene(accent, Modifier.weight(1f).height(320.dp))
        }
        Text(error, color = Color(0xFFF87171), fontSize = 15.sp)
    }
}
