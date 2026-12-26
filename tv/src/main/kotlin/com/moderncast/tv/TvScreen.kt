package com.moderncast.tv

import android.view.LayoutInflater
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

private val Display = FontFamily(Font(R.font.display_medium, FontWeight.Medium), Font(R.font.display_bold, FontWeight.Bold))
private val Body = FontFamily(Font(R.font.text_regular), Font(R.font.text_semibold, FontWeight.SemiBold))
private val Soft = Color(0xFFCDB9F5)
private val Violet = Color(0xFF8E45FF)
private val Orchid = Color(0xFFD65BFF)
private val Ink = Color(0xFF12032A)
private val Night = Brush.linearGradient(listOf(Color(0xFF0D0221), Color(0xFF260852), Color(0xFF47127A)))
private val Glow = Brush.linearGradient(listOf(Violet, Orchid))

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

private fun time(at: Long = System.currentTimeMillis()): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))

@Composable
fun TvScreen(tv: TvController, problem: String, address: () -> String) {
    // Every TV gets the same 960dp wide layout
    val density = LocalDensity.current
    val width = LocalConfiguration.current.screenWidthDp
    val fitted = Density(density.density * width / 960f, 1f)

    CompositionLocalProvider(LocalDensity provides fitted, LocalTextStyle provides TextStyle(fontFamily = Body),
        LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
            val video = tv.type == "video" && (tv.state == "loading" || tv.state == "playing" || tv.state == "paused")
            if (video) Video(tv)

            // The phone's screen always fits whole
            if (tv.state == "mirror") AndroidView({ context ->
                SurfaceView(context).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(h: SurfaceHolder) { tv.mirrorSurface = h.surface }
                        override fun surfaceChanged(h: SurfaceHolder, format: Int, w: Int, height: Int) {}
                        override fun surfaceDestroyed(h: SurfaceHolder) { tv.mirrorSurface = null }
                    })
                }
            }, Modifier.aspectRatio(tv.mirrorRatio))

            if (tv.type == "photo") Photos(tv)
            if (tv.type == "audio" && (tv.state == "playing" || tv.state == "paused")) Music(tv)

            val waiting = tv.state == "idle" || tv.state == "ended" || tv.state == "error"
            AnimatedVisibility(waiting, enter = fadeIn(tween(500)), exit = fadeOut(tween(300))) {
                Home(tv.home, tv.pin, problem.ifEmpty { tv.error }, address)
            }

            if (tv.loading) Splash()
            else if (tv.buffering) CircularProgressIndicator(Modifier.size(56.dp), color = Orchid)

            if (tv.error.isNotEmpty() && !waiting) Text(tv.error, Modifier.align(Alignment.TopCenter).padding(32.dp)
                .background(Ink.copy(alpha = .92f), RoundedCornerShape(50)).padding(horizontal = 22.dp, vertical = 12.dp))

            if (tv.subtitle.isNotEmpty()) Text(tv.subtitle,
                Modifier.align(Alignment.BottomCenter).padding(horizontal = 48.dp)
                    .padding(bottom = if (tv.controlsVisible && video) 156.dp else 40.dp)
                    .background(Color.Black.copy(alpha = .45f), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp),
                color = if (tv.subYellow) Color.Yellow else Color.White, fontSize = tv.subSize.sp,
                lineHeight = (tv.subSize * 1.25f).sp, textAlign = TextAlign.Center)

            AnimatedVisibility(tv.titleVisible && !tv.controlsVisible, Modifier.align(Alignment.TopStart), fadeIn(), fadeOut()) {
                Text(tv.name, Modifier.padding(40.dp), fontFamily = Display, fontSize = 18.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1)
            }

            AnimatedVisibility(tv.controlsVisible && video, Modifier.align(Alignment.BottomCenter),
                slideInVertically { it } + fadeIn(), slideOutVertically { it } + fadeOut()) {
                Controls(tv)
            }
        }
    }
}

/** A plain surface normally; a texture only while rotated or flipped, because that can be turned. */
@Composable
private fun Video(tv: TvController) {
    val turned = tv.turn != 0 || tv.flipX || tv.flipY
    Turned(tv.turn, tv.flipX, tv.flipY) {
        key(turned) {
            AndroidView({ context ->
                val view = if (turned) LayoutInflater.from(context).inflate(R.layout.player_texture, null) as PlayerView
                    else PlayerView(context)
                view.apply {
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
        }
    }
}

@Composable
private fun Turned(degrees: Int, flipX: Boolean, flipY: Boolean, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
        val sideways = degrees % 180 != 0
        Box(Modifier.requiredSize(if (sideways) maxHeight else maxWidth, if (sideways) maxWidth else maxHeight)
            .graphicsLayer(rotationZ = degrees.toFloat(), scaleX = if (flipX) -1f else 1f, scaleY = if (flipY) -1f else 1f)) {
            content()
        }
    }
}

@Composable
private fun Photos(tv: TvController) {
    AnimatedContent(tv.photo, Modifier.fillMaxSize(), transitionSpec = {
        when (tv.transition) {
            "slide" -> slideInHorizontally(tween(600)) { it } togetherWith slideOutHorizontally(tween(600)) { -it }
            "rise" -> slideInVertically(tween(600)) { it } togetherWith slideOutVertically(tween(600)) { -it }
            "zoom" -> (fadeIn(tween(700)) + scaleIn(tween(700), initialScale = .8f)) togetherWith
                (fadeOut(tween(500)) + scaleOut(tween(500), targetScale = 1.15f))
            "none" -> EnterTransition.None togetherWith ExitTransition.None
            else -> fadeIn(tween(800)) togetherWith fadeOut(tween(800))
        }
    }, label = "photo") { shot ->
        if (shot != null) Turned((shot.rotation + tv.turn) % 360, tv.flipX, tv.flipY) {
            Image(shot.bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = when (tv.scale) {
                "fill" -> ContentScale.Crop
                "stretch" -> ContentScale.FillBounds
                else -> ContentScale.Fit
            })
        }
    }
}

@Composable
private fun Progress(tv: TvController, modifier: Modifier) {
    Canvas(modifier.height(8.dp)) {
        val done = if (tv.duration > 0) (tv.position.toFloat() / tv.duration).coerceIn(0f, 1f) else 0f
        val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(Color.White.copy(alpha = .22f), cornerRadius = round)
        drawRoundRect(Glow, size = Size(size.width * done, size.height), cornerRadius = round)
        drawCircle(Color.White, size.height, Offset(size.width * done, size.height / 2))
    }
}

@Composable
private fun Controls(tv: TvController) {
    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = .96f))))
        .padding(start = 48.dp, end = 48.dp, top = 56.dp, bottom = 30.dp)) {
        Text(tv.name, fontFamily = Display, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 4.dp, bottom = 16.dp)) {
            val left = (tv.duration - tv.position).coerceAtLeast(0)
            Text("${clock(left)} left  ·  ends at ${time(System.currentTimeMillis() + left)}", Modifier.weight(1f),
                color = Soft, fontSize = 15.sp)
            if (tv.next.isNotEmpty()) Text("Next: ${tv.next}", Modifier.widthIn(max = 420.dp), color = Soft, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            // The icon is what OK does next: play when paused, pause when playing
            Box(Modifier.size(52.dp).background(Glow, CircleShape), Alignment.Center) {
                Icon(if (tv.state == "paused") Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null, Modifier.size(30.dp))
            }
            Text(clock(tv.position), Modifier.padding(start = 18.dp, end = 14.dp), fontSize = 17.sp)
            Progress(tv, Modifier.weight(1f))
            Text(clock(tv.duration), Modifier.padding(start = 14.dp), fontSize = 17.sp)
        }
    }
}

@Composable
private fun Logo(modifier: Modifier) {
    Box(modifier.background(Glow, RoundedCornerShape(26))) {
        Image(painterResource(R.drawable.ic_fg), null, Modifier.fillMaxSize())
    }
}

@Composable
private fun Splash() {
    val pulse by rememberInfiniteTransition(label = "splash").animateFloat(.35f, 1f,
        infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "alpha")
    Box(Modifier.fillMaxSize().background(Night), Alignment.Center) { Logo(Modifier.size(104.dp).alpha(pulse)) }
}

/** Rings and moons around a centre. Only the drawing is redone each frame, which is cheap on a small TV. */
@Composable
private fun Orbit(modifier: Modifier, moving: Boolean, centre: @Composable () -> Unit) {
    val spin = rememberInfiniteTransition(label = "orbit").animateFloat(0f, 360f,
        infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "angle")
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val max = this.size.minDimension / 2
            val angle = if (moving) spin.value else 0f
            drawCircle(Brush.radialGradient(listOf(Violet.copy(alpha = .55f), Color.Transparent), radius = max), max)
            for (i in 0..2) {
                val r = max * (.52f + i * .22f)
                drawCircle(Brush.sweepGradient(listOf(Color.Transparent, Orchid.copy(alpha = .7f), Color.Transparent)), r,
                    style = Stroke(2.5f))
                val a = Math.toRadians((angle * (3 - i) + i * 130).toDouble())
                drawCircle(Glow, 9f - i * 2, Offset(center.x + r * Math.cos(a).toFloat(), center.y + r * Math.sin(a).toFloat()))
            }
        }
        centre()
    }
}

@Composable
private fun Music(tv: TvController) {
    Row(Modifier.fillMaxSize().background(Night).padding(horizontal = 56.dp, vertical = 44.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Orbit(Modifier.size(360.dp), tv.state == "playing") {
            Box(Modifier.size(176.dp).background(Glow, CircleShape), Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, Modifier.size(84.dp))
            }
        }
        Column(Modifier.weight(1f).padding(start = 44.dp)) {
            Text(if (tv.state == "paused") "Paused" else "Now playing", color = Soft, fontSize = 17.sp)
            Text(tv.name, Modifier.padding(top = 8.dp, bottom = 28.dp), fontFamily = Display, fontSize = 30.sp,
                lineHeight = 40.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Progress(tv, Modifier.fillMaxWidth())
            Row(Modifier.padding(top = 12.dp).fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(clock(tv.position), color = Soft)
                Text(clock(tv.duration), color = Soft)
            }
            if (tv.next.isNotEmpty()) Text("Up next  ${tv.next}", Modifier.padding(top = 30.dp), color = Soft,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Home(mode: String, pin: String, error: String, address: () -> String) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var ip by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            ip = address()
            delay(5000)
        }
    }
    val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
    val greeting = when { hour < 12 -> "Good morning"; hour < 17 -> "Good afternoon"; else -> "Good evening" }

    Column(Modifier.fillMaxSize().background(Night).padding(horizontal = 52.dp, vertical = 32.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Logo(Modifier.size(42.dp))
            Text("Modern Cast", Modifier.padding(start = 14.dp).weight(1f), fontFamily = Display, fontSize = 18.sp,
                fontWeight = FontWeight.Bold)
            Column(horizontalAlignment = Alignment.End) {
                Text(time(now), fontFamily = Display, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                Text(DateFormat.getDateInstance(DateFormat.FULL).format(Date(now)), color = Soft, fontSize = 13.sp)
            }
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            AnimatedContent(mode, Modifier.weight(1f), label = "home") { current ->
                Column {
                    Text(greeting, color = Soft, fontSize = 18.sp)
                    Text(when (current) { "ended" -> "That was good.\nWhat is next?"; "linked" -> "Your phone\nis connected"
                        else -> "Ready for\nthe big screen" },
                        Modifier.padding(top = 6.dp, bottom = 24.dp), fontFamily = Display, fontSize = 36.sp,
                        lineHeight = 46.sp, fontWeight = FontWeight.Bold)
                    if (current == "ready") {
                        Text("Your code", Modifier.padding(bottom = 10.dp), color = Soft, fontSize = 15.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            pin.forEachIndexed { i, digit ->
                                Box(Modifier.size(54.dp, 70.dp).clip(RoundedCornerShape(27.dp))
                                    .background(Brush.verticalGradient(listOf(Violet, Color(0xFF3B0F73)))), Alignment.Center) {
                                    Text(digit.toString(), fontFamily = Display, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(if (i == 2) 22.dp else 8.dp))
                            }
                        }
                    } else Text("Pick a video, photo or song, or cast your screen", color = Soft, fontSize = 17.sp)
                }
            }
            Orbit(Modifier.size(330.dp), true) { Logo(Modifier.size(112.dp)) }
        }
        if (error.isNotEmpty()) Text(error, Modifier.padding(bottom = 10.dp), color = Color(0xFFFF9BB8), fontSize = 15.sp)
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Violet.copy(alpha = .35f), Color.Transparent)),
            RoundedCornerShape(50)).padding(horizontal = 24.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
            listOf("1  Join the same Wi-Fi or hotspot", "2  Open Modern Cast on your phone", "3  Enter the code").forEach {
                Text(it, fontSize = 14.sp)
            }
            Spacer(Modifier.weight(1f))
            Text("${android.os.Build.MODEL}  ${ip}", color = Soft, fontSize = 14.sp, maxLines = 1)
        }
    }
}
