@file:OptIn(ExperimentalLayoutApi::class)

package com.moderncast.remote

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private fun clock(ms: Int): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** Stops taps reaching whatever is underneath a page drawn on top. */
fun Modifier.solidToTouch(): Modifier = pointerInput(Unit) { detectTapGestures {} }

@Composable
fun App(service: CastService?, cast: CastState, actions: Actions, allowed: Int) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("s", Context.MODE_PRIVATE) }
    var changed by remember { mutableIntStateOf(0) }
    // Phones with large display settings get the same layout as a 400dp wide phone
    val density = LocalDensity.current
    val width = LocalConfiguration.current.screenWidthDp
    val fitted = Density(density.density * minOf(1f, width / 400f), minOf(density.fontScale, 1.15f))

    CompositionLocalProvider(LocalDensity provides fitted) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Orchid, surface = Color(0xFF2C0A5C))) {
            CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Body), LocalContentColor provides Color.White) {
                Box(Modifier.fillMaxSize().background(Night)) {
                    val controller = service?.controller
                    var setup by remember { mutableStateOf(prefs.getString("ip", "").isNullOrEmpty()) }
                    var queue by remember { mutableStateOf(false) }
                    var panel by remember { mutableStateOf(false) }
                    var menu by remember { mutableStateOf(false) }
                    var browse by remember { mutableStateOf<String?>(null) }
                    val values = remember(changed) { HashMap(prefs.all) }
                    val save: (String, Any) -> Unit = { key, value ->
                        prefs.edit().apply { if (value is Int) putInt(key, value) else putString(key, value.toString()) }.apply()
                        changed++
                        controller?.settingsChanged()
                    }
                    LaunchedEffect(controller) { if (controller != null && !setup) controller.connect() }
                    val tvName = values["tvname"] as? String ?: "My TV"
                    val online = controller != null && !setup && cast.connected

                    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                        // The same top bar everywhere, connecting included
                        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(36.dp).clip(RoundedCornerShape(28)).background(Glow)) {
                                Image(painterResource(R.drawable.ic_fg), null, Modifier.fillMaxSize())
                            }
                            Text("Modern Cast", Modifier.padding(start = 12.dp).weight(1f), fontFamily = Display,
                                fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            if (online) Pill("●  $tvName") { menu = true }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            if (controller == null) CircularProgressIndicator(Modifier.align(Alignment.Center))
                            else if (!online) Connect(cast, controller, tvName) { ip, code, name ->
                                prefs.edit().putString("ip", ip).putString("pin", code).putString("tvname", name).apply()
                                changed++
                                setup = false
                                controller.connect()
                            }
                            else AnimatedContent(queue, label = "tab") { showQueue ->
                                if (showQueue) Queue(cast, controller)
                                else Home(service!!, cast, actions) { browse = it }
                            }
                        }
                        if (online && controller != null) {
                            BackHandler(queue) { queue = false }
                            val item = cast.queue.getOrNull(cast.index)
                            if (item != null && !cast.mirroring) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp)
                                .water(RoundedCornerShape(26.dp)) { panel = true }.background(Mist)
                                .padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(item.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Orb(if (playing(cast, item)) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", 40.dp, true) {
                                    toggle(controller, cast, item)
                                }
                            }
                            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                                Orb(Icons.Rounded.Home, "Home", bright = !queue) { queue = false }
                                Orb(Icons.Rounded.Tune, "Controls", 70.dp, true) { panel = true }
                                Orb(Icons.Rounded.QueueMusic, "Queue", bright = queue) { queue = true }
                            }
                        }
                    }

                    val kind = browse
                    if (kind != null && controller != null && online) {
                        BackHandler { browse = null }
                        Library(kind, allowed, controller, actions) { browse = null }
                    }

                    AnimatedVisibility(panel && online, enter = slideInVertically { it }, exit = slideOutVertically { it }) {
                        BackHandler { panel = false }
                        if (controller != null && service != null) Panel(service, cast, controller, actions, values, save) { panel = false }
                    }

                    if (menu && controller != null) Menu(tvName, { menu = false }, {
                        menu = false
                        setup = true
                    }, {
                        menu = false
                        controller.command("/quit")
                        // give the TV time to hear it before the phone app stops
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ actions.quit() }, 800)
                    })

                    if (cast.crash.isNotEmpty() && controller != null) AlertDialog(
                        onDismissRequest = { controller.command("/clearcrash") },
                        confirmButton = { TextButton({ controller.command("/clearcrash") }) { Text("OK") } },
                        title = { Text("The TV app restarted") },
                        text = { Text("Something went wrong on the TV last time. You can carry on casting.") })
                }
            }
        }
    }
}

private fun playing(cast: CastState, item: Item) =
    if (item.type == "photo") !cast.slidesPaused else cast.state == "playing"

private fun toggle(controller: CastController, cast: CastState, item: Item) {
    when {
        item.type == "photo" -> controller.toggleSlides()
        cast.state == "playing" -> controller.command("/pause")
        cast.state == "paused" -> controller.command("/resume")
        else -> controller.play(cast.index)
    }
}

@Composable
private fun Menu(tv: String, close: () -> Unit, change: () -> Unit, quit: () -> Unit) {
    var privacy by remember { mutableStateOf(false) }
    BackHandler { close() }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { close() } }.safeDrawingPadding().padding(16.dp), Alignment.TopEnd) {
        Column(Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(28.dp)).background(Night).background(Mist).solidToTouch()
            .padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!privacy) {
                Text(tv, fontFamily = Display, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Pill("Change TV", onClick = change)
                Pill("Privacy") { privacy = true }
                Pill("Close TV and phone app", onClick = quit)
            } else {
                Text("Modern Cast does not collect or send personal data to anyone. Files go only to the TV you connect to, " +
                    "over your local network. The TV address, code and settings stay on your devices. No ads, accounts or analytics.")
                Pill("Done") { privacy = false }
            }
        }
    }
}

@Composable
private fun Connect(cast: CastState, controller: CastController, lastName: String, onConnect: (String, String, String) -> Unit) {
    var ip by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(lastName) }
    var code by remember { mutableStateOf("") }
    var entering by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            controller.find()
            delay(3000)
        }
    }
    LaunchedEffect(cast.message) { if (cast.message.contains("code", ignoreCase = true)) code = "" }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (!entering) {
            val wave = rememberInfiniteTransition(label = "radar").animateFloat(0f, 1f,
                infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "wave")
            Box(Modifier.size(300.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2
                    for (i in 0..2) {
                        val t = (wave.value + i / 3f) % 1f
                        drawCircle(Orchid.copy(alpha = (1 - t) * .6f), r * t, style = Stroke(4f))
                    }
                }
                Box(Modifier.size(72.dp).clip(CircleShape).background(Glow), Alignment.Center) {
                    Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(34.dp))
                }
                val places = listOf(Alignment.TopCenter, Alignment.BottomEnd, Alignment.CenterStart, Alignment.BottomStart)
                cast.tvs.entries.take(4).forEachIndexed { i, tv ->
                    Box(Modifier.align(places[i])) { Pill("📺  ${tv.value}", ip == tv.key) { ip = tv.key; name = tv.value } }
                }
            }
            Text(if (cast.tvs.isEmpty()) "Open Modern Cast on your TV" else "Tap your TV", color = Soft)
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth().water { if (ip.isNotEmpty()) entering = true }.background(if (ip.isEmpty()) Mist else Glow)
                .padding(18.dp), Alignment.Center) {
                Text(if (ip.isEmpty()) "Searching..." else "Connect TV", fontFamily = Display, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            Pill("Enter the TV address") { manual = true }
        } else {
            BackHandler { entering = false }
            Text("Enter the code", fontFamily = Display, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("Shown on $name", color = Soft)
            Row(Modifier.padding(vertical = 20.dp).clip(RoundedCornerShape(50)).background(Mist).border(2.dp, Glow, RoundedCornerShape(50))
                .padding(horizontal = 20.dp, vertical = 14.dp)) {
                for (i in 0 until 6) {
                    Text(code.getOrNull(i)?.toString() ?: "·", Modifier.width(34.dp), textAlign = TextAlign.Center,
                        fontFamily = Display, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    if (i == 2) Spacer(Modifier.width(14.dp))
                }
            }
            listOf("123", "456", "789", " 0<").forEach { row ->
                Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    row.forEach { key ->
                        if (key == ' ') Spacer(Modifier.size(68.dp))
                        else Box(Modifier.size(68.dp).water(CircleShape) {
                            if (key == '<') code = code.dropLast(1)
                            else if (code.length < 6) {
                                code += key
                                if (code.length == 6) onConnect(ip, code, name)
                            }
                        }.background(Mist), Alignment.Center) {
                            if (key == '<') Icon(Icons.Rounded.Backspace, "Delete")
                            else Text(key.toString(), fontFamily = Display, fontSize = 22.sp)
                        }
                    }
                }
            }
        }
        if (cast.message != "Not connected") Text(cast.message, Modifier.padding(top = 14.dp), color = Soft, textAlign = TextAlign.Center)
    }
    if (manual) {
        var typed by remember { mutableStateOf(ip) }
        AlertDialog({ manual = false }, {
            TextButton({ if (typed.isNotBlank()) { ip = typed.trim(); name = "My TV"; manual = false; entering = true } }) { Text("Next") }
        }, title = { Text("TV address") }, text = {
            OutlinedTextField(typed, { typed = it }, singleLine = true, placeholder = { Text("192.168.1.5") })
        })
    }
}

/** A band with one slanted edge, so the home screen reads as ribbons rather than boxes. */
private val RisingBand = GenericShape { size, _ ->
    moveTo(0f, size.height * .22f); lineTo(size.width, 0f); lineTo(size.width, size.height * .78f); lineTo(0f, size.height); close()
}

@Composable
private fun Home(service: CastService, cast: CastState, actions: Actions, browse: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        if (cast.message != "Connected") Text(cast.message, Modifier.padding(horizontal = 20.dp), color = Color(0xFFFF9BB8))
        // Live screen casting comes first and stands apart from the files
        val wave = rememberInfiniteTransition(label = "live").animateFloat(0f, 1f,
            infiniteRepeatable(tween(if (cast.mirroring) 1400 else 3200, easing = LinearEasing)), label = "wave")
        Box(Modifier.size(248.dp), Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                drawCircle(Brush.radialGradient(listOf(Violet.copy(alpha = .7f), Color.Transparent), radius = r), r)
                for (i in 0..1) {
                    val t = (wave.value + i / 2f) % 1f
                    drawCircle(Orchid.copy(alpha = (1 - t) * .7f), r * (.62f + .38f * t), style = Stroke(5f))
                }
            }
            Column(Modifier.size(154.dp).water(CircleShape) {
                if (cast.mirroring) service.stopMirror() else actions.mirror()
            }.background(Glow), Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(if (cast.mirroring) Icons.Rounded.Stop else Icons.Rounded.ScreenShare, null, Modifier.size(46.dp))
                Text(if (cast.mirroring) "Stop" else "Go live", Modifier.padding(top = 6.dp), fontFamily = Display,
                    fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(if (cast.mirroring) "Your screen is on the TV" else "Cast your whole screen, live", color = Soft)
        Spacer(Modifier.height(10.dp))
        listOf(Triple("Videos", "Plays on through the folder", "video"), Triple("Photos", "Slideshow with transitions", "photo"),
            Triple("Music", "Folders or your own picks", "audio")).forEachIndexed { i, (title, line, type) ->
            Row(Modifier.fillMaxWidth().height(108.dp).water(RisingBand) { browse(type) }
                .background(Brush.horizontalGradient(if (i % 2 == 0) listOf(Violet.copy(alpha = .75f), Orchid.copy(alpha = .15f))
                    else listOf(Orchid.copy(alpha = .15f), Violet.copy(alpha = .75f))))
                .padding(horizontal = 26.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontFamily = Display, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(line, color = Soft, fontSize = 13.sp)
                }
                Icon(when (type) { "video" -> Icons.Rounded.Movie; "photo" -> Icons.Rounded.Image; else -> Icons.Rounded.MusicNote },
                    null, Modifier.size(38.dp))
            }
        }
    }
}

@Composable
private fun Queue(cast: CastState, controller: CastController) {
    if (cast.queue.isEmpty()) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Your queue is empty", color = Soft) }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Shuffle next") { controller.shuffle() }
                Pill("Stop and clear") { controller.clearQueue() }
            }
        }
        itemsIndexed(cast.queue) { i, entry ->
            Row(Modifier.fillMaxWidth().water(RoundedCornerShape(22.dp)) { controller.play(i) }
                .background(if (i == cast.index) Glow else Mist).padding(start = 18.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(entry.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Orb(Icons.Rounded.KeyboardArrowUp, "Move up", 36.dp) { controller.moveUp(i) }
                Spacer(Modifier.width(6.dp))
                Orb(Icons.Rounded.Close, "Remove", 36.dp) { controller.remove(i) }
            }
        }
    }
}

@Composable
private fun Scrub(position: Int, duration: Int, seek: (Int) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val total by rememberUpdatedState(duration)
    val go by rememberUpdatedState(seek)
    val done = drag ?: if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Canvas(Modifier.fillMaxWidth().height(34.dp)
        .pointerInput(Unit) { detectTapGestures { go((it.x / size.width * total).toInt()) } }
        .pointerInput(Unit) {
            detectHorizontalDragGestures(onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f) },
                onDragEnd = { drag?.let { d -> go((d * total).toInt()) }; drag = null }, onDragCancel = { drag = null }) { change, _ ->
                drag = (change.position.x / size.width).coerceIn(0f, 1f)
            }
        }) {
        val h = 8.dp.toPx()
        val top = (size.height - h) / 2
        drawRoundRect(Color.White.copy(alpha = .2f), Offset(0f, top), Size(size.width, h), CornerRadius(h))
        drawRoundRect(Glow, Offset(0f, top), Size(size.width * done, h), CornerRadius(h))
        drawCircle(Color.White, h * 1.2f, Offset((size.width * done).coerceIn(h, size.width - h), size.height / 2))
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(clock(drag?.let { (it * duration).toInt() } ?: position), color = Soft, fontSize = 13.sp)
        Text(clock(duration), color = Soft, fontSize = 13.sp)
    }
}

/** A tap moves to the next choice. */
@Composable
private fun <T : Any> Cycle(label: String, key: String, values: Map<String, *>, default: T, options: List<Pair<T, String>>,
                            save: (String, Any) -> Unit) {
    val at = options.indexOfFirst { it.first == (values[key] ?: default) }.coerceAtLeast(0)
    Pill("$label: ${options[at].second}") { save(key, options[(at + 1) % options.size].first) }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Text(title, Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 10.dp), color = Soft, fontSize = 13.sp)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

/** The one control centre: playback, turning the picture, and every setting. */
@Composable
private fun Panel(service: CastService, cast: CastState, controller: CastController, actions: Actions,
                  values: Map<String, *>, save: (String, Any) -> Unit, close: () -> Unit) {
    val item = cast.queue.getOrNull(cast.index)
    val skip = values["skip"] as? Int ?: 10
    val turn = values["urot"] as? Int ?: 0
    Column(Modifier.fillMaxSize().background(Night).solidToTouch().safeDrawingPadding()
        .verticalScroll(rememberScrollState()).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Controls", Modifier.weight(1f), fontFamily = Display, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Orb(Icons.Rounded.KeyboardArrowDown, "Close", 44.dp, onClick = close)
        }
        if (cast.mirroring) {
            Text("Your screen is live on the TV", Modifier.padding(vertical = 18.dp))
            Pill("Stop casting", true) { service.stopMirror() }
        } else if (item != null) {
            Text(item.name, Modifier.padding(top = 16.dp), fontSize = 18.sp, maxLines = 2, textAlign = TextAlign.Center)
            Text(if (cast.message == "Connected") "${cast.index + 1} of ${cast.queue.size}" else cast.message, color = Soft, fontSize = 13.sp)
            if (item.type != "photo") Scrub(cast.position, cast.duration) { controller.command("/seek", "&ms=$it") }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
                Orb(Icons.Rounded.SkipPrevious, "Previous", 50.dp) { controller.play(cast.index - 1) }
                if (item.type != "photo") Pill("−${skip}s") { controller.command("/skip", "&ms=${-skip * 1000}") }
                Orb(if (playing(cast, item)) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", 78.dp, true) {
                    toggle(controller, cast, item)
                }
                if (item.type != "photo") Pill("+${skip}s") { controller.command("/skip", "&ms=${skip * 1000}") }
                Orb(Icons.Rounded.SkipNext, "Next", 50.dp) { controller.play(cast.index + 1) }
            }
        }
        Section("Turn the picture (videos and photos)") {
            Orb(Icons.Rounded.RotateLeft, "Rotate left") { save("urot", (turn + 270) % 360) }
            Orb(Icons.Rounded.RotateRight, "Rotate right") { save("urot", (turn + 90) % 360) }
            Orb(Icons.Rounded.Flip, "Mirror left to right", bright = values["flipx"] == 1) { save("flipx", if (values["flipx"] == 1) 0 else 1) }
            Orb(Icons.Rounded.SwapVert, "Flip upside down", bright = values["flipy"] == 1) { save("flipy", if (values["flipy"] == 1) 0 else 1) }
            Pill("Reset") { save("urot", 0); save("flipx", 0); save("flipy", 0) }
        }
        Section("Sound") {
            Pill("Quieter") { controller.command("/volume", "&d=-1") }
            Pill("Louder") { controller.command("/volume", "&d=1") }
            Pill("Mute") { controller.command("/volume", "&d=0") }
            cast.tracks.forEachIndexed { n, (index, language) ->
                if (cast.tracks.size > 1) Pill("Audio ${n + 1} ($language)") { controller.command("/track", "&i=$index") }
            }
        }
        Section("Playing") {
            Cycle("Screen", "scale", values, "fit", listOf("fit" to "Fit", "fill" to "Fill", "stretch" to "Stretch"), save)
            Cycle("Jump", "skip", values, 10, listOf(5, 10, 15, 30, 60).map { it to "$it s" }, save)
            Cycle("Speed", "speed", values, 100, listOf(50 to "0.5x", 75 to "0.75x", 100 to "1x", 125 to "1.25x", 150 to "1.5x", 200 to "2x"), save)
            Cycle("Play next", "autoplay", values, 1, listOf(1 to "On", 0 to "Off"), save)
            Cycle("Repeat", "repeat", values, 0, listOf(0 to "Off", 1 to "This one", 2 to "All"), save)
            Cycle("Resume videos", "resume", values, 1, listOf(1 to "On", 0 to "Off"), save)
            val times = listOf(0, 15, 30, 60, 90)
            Pill(if (cast.sleepMinutes == 0) "Sleep: Off" else "Sleep: ${cast.sleepMinutes} min") {
                val current = times.firstOrNull { cast.sleepMinutes <= it } ?: 90
                controller.sleep(times[(times.indexOf(current) + 1) % times.size])
            }
        }
        Section("Photos") {
            Cycle("Slideshow", "slide", values, 5, listOf(0 to "Off", 3 to "3 s", 5 to "5 s", 10 to "10 s", 20 to "20 s", 30 to "30 s", 60 to "1 min"), save)
            Cycle("Transition", "trans", values, "fade", listOf("fade" to "Fade", "slide" to "Slide", "zoom" to "Zoom", "rise" to "Rise", "none" to "None"), save)
        }
        Section("Subtitles") {
            Pill("Choose file") { actions.pickSubtitle() }
            Cycle("Size", "subsize", values, 30, listOf(22 to "Small", 30 to "Medium", 40 to "Large", 52 to "Huge"), save)
            Cycle("Colour", "subyellow", values, 0, listOf(0 to "White", 1 to "Yellow"), save)
            Cycle("Timing", "subdelay", values, 0, listOf(0, 500, 1000, 2000, -2000, -1000, -500).map { it to "${it / 1000f} s" }, save)
        }
        Section("Screen and TV") {
            Cycle("Live quality", "quality", values, 1, listOf(0 to "Smooth", 1 to "Balanced", 2 to "Sharp"), save)
            Cycle("Title on TV", "title", values, 1, listOf(1 to "Show", 0 to "Hide"), save)
        }
        Spacer(Modifier.height(30.dp))
    }
}
