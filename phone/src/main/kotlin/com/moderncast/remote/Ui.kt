@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest

private val Background = Color(0xFF101118)
private val Card = Color(0xFF1C1C2C)
private val Muted = Color(0xFFB4B6C8)
private val Accents = listOf("#8B7CFF", "#3FB6E8", "#34D399", "#F472B6", "#F59E0B")

private fun parse(hex: String) = Color(android.graphics.Color.parseColor(hex))

@Composable
fun App(service: CastService?, cast: CastState, actions: Actions, allowed: Int) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("s", Context.MODE_PRIVATE) }
    var changed by remember { mutableIntStateOf(0) }
    val accent = remember(changed) { parse(prefs.getString("accent2", Accents[0]) ?: Accents[0]) }
    // Old phones with large display settings get the same layout as a 400dp wide phone
    val density = LocalDensity.current
    val width = LocalConfiguration.current.screenWidthDp
    val fitted = Density(density.density * minOf(1f, width / 400f), minOf(density.fontScale, 1.15f))

    CompositionLocalProvider(LocalDensity provides fitted) {
        MaterialTheme(colorScheme = darkColorScheme(primary = accent, onPrimary = Color.White, background = Background,
            surface = Card, surfaceContainerLow = Card, secondaryContainer = accent.copy(alpha = .35f))) {
            Surface(Modifier.fillMaxSize(), color = Background) {
                Box(Modifier.fillMaxSize()
                    .background(Brush.radialGradient(listOf(accent.copy(alpha = .22f), Color.Transparent), Offset(0f, 0f), 1400f))
                    .safeDrawingPadding()) {
                    val controller = service?.controller
                    var setup by remember { mutableStateOf(prefs.getString("ip", "").isNullOrEmpty()) }
                    var settings by remember { mutableStateOf(false) }
                    var player by remember { mutableStateOf(false) }
                    var browse by remember { mutableStateOf<String?>(null) }
                    val save: (String, Any) -> Unit = { key, value ->
                        prefs.edit().apply { if (value is Int) putInt(key, value) else putString(key, value.toString()) }.apply()
                        changed++
                        controller?.settingsChanged()
                    }
                    LaunchedEffect(controller) { if (controller != null && !setup) controller.connect() }

                    if (controller == null) {
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    } else if (setup || !cast.connected) {
                        Connect(cast, controller, prefs.getString("tvname", "My TV") ?: "My TV") { ip, code, name ->
                            prefs.edit().putString("ip", ip).putString("pin", code).putString("tvname", name).apply()
                            setup = false
                            controller.connect()
                        }
                    } else {
                        BackHandler(player) { player = false }
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.weight(1f)) {
                                AnimatedContent(player, label = "page") { playing ->
                                    if (playing) Player(service!!, cast, controller, actions, remember(changed) { HashMap(prefs.all) }, save)
                                    else Home(service!!, cast, actions, prefs.getString("tvname", "My TV") ?: "My TV", { browse = it }) { player = true }
                                }
                            }
                            val playing = cast.queue.getOrNull(cast.index)
                            if (!player && playing != null && (cast.state == "playing" || cast.state == "paused")) {
                                LinearProgressIndicator({ if (cast.duration > 0) cast.position.toFloat() / cast.duration else 0f },
                                    Modifier.fillMaxWidth())
                                ListItem({ Text(playing.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    Modifier.clickable { player = true }, trailingContent = {
                                        IconButton({ controller.command(if (cast.state == "playing") "/pause" else "/resume") }) {
                                            Icon(if (cast.state == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause")
                                        }
                                    })
                            }
                            NavigationBar(containerColor = Card.copy(alpha = .92f)) {
                                NavigationBarItem(!player, { player = false }, { Icon(Icons.Rounded.Home, null) }, label = { Text("Home") })
                                NavigationBarItem(player, { player = true }, {
                                    Box(Modifier.size(52.dp).shadow(8.dp, CircleShape).background(accent, CircleShape), Alignment.Center) {
                                        Icon(Icons.Rounded.Cast, "Player", tint = Color.White)
                                    }
                                })
                                NavigationBarItem(false, { settings = true }, { Icon(Icons.Rounded.Settings, null) }, label = { Text("Settings") })
                            }
                        }
                        LaunchedEffect(cast.index) { if (cast.index >= 0) player = true }
                    }

                    val kind = browse
                    if (kind != null && controller != null && cast.connected) {
                        BackHandler { browse = null }
                        Library(kind, allowed, controller, actions) { browse = null }
                    }

                    AnimatedVisibility(settings, enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
                        BackHandler { settings = false }
                        val values = remember(changed) { HashMap(prefs.all) }
                        Settings(values, accent, save, { settings = false }, {
                            settings = false
                            setup = true
                        }, {
                            controller?.command("/quit")
                            // give the TV time to hear it before the phone app stops
                            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ actions.quit() }, 800)
                        })
                    }

                    if (cast.crash.isNotEmpty()) AlertDialog(onDismissRequest = { controller?.command("/clearcrash") },
                        confirmButton = { TextButton({ controller?.command("/clearcrash") }) { Text("OK") } },
                        title = { Text("The TV app restarted") },
                        text = { Text("Something went wrong on the TV last time. You can carry on casting.") })
                }
            }
        }
    }
}

@Composable
private fun Title(text: String, sub: String? = null) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        if (sub != null) Text(sub, color = Muted)
    }
}

@Composable
private fun Connect(cast: CastState, controller: CastController, lastName: String, onConnect: (String, String, String) -> Unit) {
    var ip by remember { mutableStateOf("") }
    var name by remember { mutableStateOf(lastName) }
    var code by remember { mutableStateOf("") }
    var entering by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    // a refused code is cleared so the next one can be typed straight away
    LaunchedEffect(cast.message) { if (cast.message.contains("code", ignoreCase = true)) code = "" }
    LaunchedEffect(Unit) {
        while (true) {
            controller.find()
            kotlinx.coroutines.delay(3000)
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Modern Cast", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(20.dp))
        if (!entering) {
            val sweep by rememberInfiniteTransition(label = "radar").animateFloat(0f, 1f,
                infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "pulse")
            Box(Modifier.size(280.dp), Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2
                    for (i in 1..3) drawCircle(accent.copy(alpha = .18f), r * i / 3, style = Stroke(2f))
                    drawCircle(accent.copy(alpha = (1 - sweep) * .35f), r * sweep)
                }
                Icon(Icons.Rounded.PhoneAndroid, null, Modifier.size(40.dp), tint = Color.White)
                val places = listOf(Alignment.TopCenter, Alignment.BottomEnd, Alignment.CenterStart, Alignment.BottomStart)
                cast.tvs.entries.take(4).forEachIndexed { i, tv ->
                    FilterChip(ip == tv.key, { ip = tv.key; name = tv.value }, { Text(tv.value, maxLines = 1) },
                        Modifier.align(places[i]), leadingIcon = { Icon(Icons.Rounded.Tv, null, Modifier.size(18.dp)) })
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(if (cast.tvs.isEmpty()) "Open Modern Cast on your TV" else "Tap your TV", color = Muted)
            Spacer(Modifier.height(16.dp))
            Button({ entering = true }, Modifier.fillMaxWidth().height(56.dp), enabled = ip.isNotEmpty()) {
                Text(if (ip.isEmpty()) "Searching..." else "Connect TV", fontSize = 17.sp)
            }
            TextButton({ manual = true }) { Text("Enter the TV address") }
        } else {
            BackHandler { entering = false }
            Title("Enter the code", "Shown on $name")
            Row(Modifier.shadow(10.dp, RoundedCornerShape(40.dp)).background(Card, RoundedCornerShape(40.dp))
                .border(2.dp, accent, RoundedCornerShape(40.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                for (i in 0 until 6) {
                    Text(code.getOrNull(i)?.toString() ?: "·", Modifier.width(34.dp), textAlign = TextAlign.Center,
                        fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    if (i == 2) Spacer(Modifier.width(14.dp))
                }
            }
            Spacer(Modifier.height(20.dp))
            listOf("123", "456", "789", " 0<").forEach { row ->
                Row {
                    row.forEach { key ->
                        TextButton({
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (key == '<') code = code.dropLast(1)
                            else if (code.length < 6) {
                                code += key
                                if (code.length == 6) onConnect(ip, code, name)
                            }
                        }, Modifier.size(84.dp, 64.dp), enabled = key != ' ') {
                            if (key == '<') Icon(Icons.Rounded.Backspace, "Delete")
                            else Text(key.toString(), fontSize = 26.sp, color = Color.White)
                        }
                    }
                }
            }
        }
        if (cast.message != "Not connected") Text(cast.message, color = Muted, textAlign = TextAlign.Center)
    }
    if (manual) {
        var typed by remember { mutableStateOf(ip) }
        AlertDialog({ manual = false }, {
            TextButton({ ip = typed.trim(); name = "My TV"; manual = false; entering = true }, enabled = typed.isNotBlank()) { Text("Next") }
        }, title = { Text("TV address") }, text = {
            OutlinedTextField(typed, { typed = it }, singleLine = true, placeholder = { Text("192.168.1.5") })
        })
    }
}

@Composable
private fun Home(service: CastService, cast: CastState, actions: Actions, tv: String, browse: (String) -> Unit,
                 openPlayer: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).verticalScroll(rememberScrollState())) {
        Title("Modern Cast", "Connected to $tv")
        if (cast.message != "Connected") Text(cast.message, color = MaterialTheme.colorScheme.error)
        val tiles = listOf(Triple("Videos", Icons.Rounded.Movie, "video"), Triple("Photos", Icons.Rounded.Image, "photo"),
            Triple("Music", Icons.Rounded.MusicNote, "audio"),
            Triple(if (cast.mirroring) "Stop sharing" else "Mirror screen", Icons.Rounded.ScreenShare, "mirror"))
        tiles.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                pair.forEach { (label, icon, type) ->
                    ElevatedCard({
                        if (type != "mirror") browse(type)
                        else if (cast.mirroring) service.stopMirror()
                        else actions.mirror()
                    }, Modifier.weight(1f).height(148.dp), shape = RoundedCornerShape(28.dp),
                        elevation = CardDefaults.elevatedCardElevation(8.dp)) {
                        Column(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = .35f), Color.Transparent))).padding(18.dp),
                            verticalArrangement = Arrangement.SpaceBetween) {
                            Icon(icon, null, Modifier.size(40.dp), tint = Color.White)
                            Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        val item = cast.queue.getOrNull(cast.index)
        if (item != null) ElevatedCard(openPlayer, Modifier.fillMaxWidth().padding(vertical = 16.dp), shape = RoundedCornerShape(24.dp)) {
            ListItem({ Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = { Text("Now on your TV") }, leadingContent = { Icon(Icons.Rounded.PlayCircle, null) })
        }
    }
}

private fun clock(ms: Int): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun Player(service: CastService, cast: CastState, controller: CastController, actions: Actions,
                   settings: Map<String, *>, save: (String, Any) -> Unit) {
    val item = cast.queue.getOrNull(cast.index)
    val skip = settings["skip"] as? Int ?: 10
    var drag by remember { mutableStateOf<Float?>(null) }
    var list by remember { mutableStateOf(false) }
    var audio by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (cast.mirroring) {
            Spacer(Modifier.height(80.dp))
            Icon(Icons.Rounded.ScreenShare, null, Modifier.size(96.dp))
            Title("Your screen is on the TV")
            Button({ service.stopMirror() }) { Text("Stop sharing") }
            return@Column
        }
        if (item == null) {
            Spacer(Modifier.height(80.dp))
            Icon(Icons.Rounded.Cast, null, Modifier.size(96.dp), tint = Muted)
            Title("Nothing playing", "Pick something on Home")
            return@Column
        }
        var moved = 0f
        Box(Modifier.fillMaxWidth().aspectRatio(if (item.type == "audio") 1f else 1.4f)
            .shadow(16.dp, RoundedCornerShape(32.dp)).clip(RoundedCornerShape(32.dp)).background(Card)
            .pointerInput(cast.index, skip) {
                detectTapGestures(onDoubleTap = { at ->
                    if (item.type != "photo") controller.command("/skip", "&ms=${(if (at.x < size.width / 2) -skip else skip) * 1000}")
                })
            }
            .pointerInput(cast.index) {
                detectHorizontalDragGestures(onDragStart = { moved = 0f }, onDragEnd = {
                    if (moved > 120) controller.play(cast.index - 1) else if (moved < -120) controller.play(cast.index + 1)
                }) { _, amount -> moved += amount }
            }, Alignment.Center) {
            Icon(if (item.type == "audio") Icons.Rounded.MusicNote else Icons.Rounded.Movie, null, Modifier.size(80.dp), tint = Muted)
            if (item.type != "audio") {
                val context = LocalContext.current
                val request = remember(item.token) {
                    ImageRequest.Builder(context).data(item.uri).apply {
                        if (item.type == "video") decoderFactory(VideoFrameDecoder.Factory())
                    }.crossfade(true).build()
                }
                AsyncImage(request, item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(item.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center)
        Text(if (cast.message == "Connected") "${cast.index + 1} of ${cast.queue.size}" else cast.message, color = Muted)
        if (item.type != "photo") {
            Slider(drag ?: cast.position.toFloat(), { drag = it }, valueRange = 0f..maxOf(1, cast.duration).toFloat(),
                onValueChangeFinished = { drag?.let { controller.command("/seek", "&ms=${it.toInt()}") }; drag = null })
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(clock(drag?.toInt() ?: cast.position), color = Muted)
                Text(clock(cast.duration), color = Muted)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            IconButton({ controller.play(cast.index - 1) }, enabled = cast.index > 0) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(34.dp)) }
            if (item.type != "photo") {
                TextButton({ controller.command("/skip", "&ms=${-skip * 1000}") }) { Text("−${skip}s", fontSize = 16.sp) }
                FilledIconButton({
                    if (cast.state == "playing") controller.command("/pause")
                    else if (cast.state == "paused") controller.command("/resume")
                    else controller.play(cast.index)
                }, Modifier.size(76.dp)) {
                    Icon(if (cast.state == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow, "Play or pause", Modifier.size(42.dp))
                }
                TextButton({ controller.command("/skip", "&ms=${skip * 1000}") }) { Text("+${skip}s", fontSize = 16.sp) }
            } else {
                FilledTonalButton({ controller.command("/rotate") }) { Text("Rotate") }
            }
            IconButton({ controller.play(cast.index + 1) }, enabled = cast.index + 1 < cast.queue.size) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(34.dp)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
            AssistChip({ list = true }, { Text("Playlist") })
            if (item.type != "audio") {
                val fit = settings["scale"] as? String ?: "fit"
                AssistChip({ save("scale", if (fit == "fit") "fill" else if (fit == "fill") "stretch" else "fit") },
                    { Text("Screen: " + fit.replaceFirstChar { it.uppercase() }) })
            }
            AssistChip({
                val times = listOf(0, 15, 30, 60, 90)
                val current = times.firstOrNull { cast.sleepMinutes <= it } ?: 90
                controller.sleep(times[(times.indexOf(current) + 1) % times.size])
            }, { Text(if (cast.sleepMinutes == 0) "Sleep timer" else "Sleep in ${cast.sleepMinutes} min") })
            AssistChip({ controller.command("/volume", "&d=0") }, { Text("Mute") })
            if (item.type == "video") {
                AssistChip({ actions.pickSubtitle() }, { Text("Subtitles") })
                if (cast.tracks.size > 1) AssistChip({ audio = true }, { Text("Audio") })
            }
            AssistChip({ controller.command("/volume", "&d=-1") }, { Text("Vol −") })
            AssistChip({ controller.command("/volume", "&d=1") }, { Text("Vol +") })
        }
    }
    if (list) ModalBottomSheet({ list = false }) {
        LazyColumn {
            itemsIndexed(cast.queue) { i, entry ->
                ListItem({ Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (i == cast.index) MaterialTheme.colorScheme.primary else Color.White) },
                    Modifier.clickable { controller.play(i); list = false }, trailingContent = {
                        Row {
                            IconButton({ controller.moveUp(i) }, enabled = i > 0) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up") }
                            IconButton({ controller.remove(i) }, enabled = i != cast.index) { Icon(Icons.Rounded.Close, "Remove") }
                        }
                    })
            }
            item { TextButton({ controller.shuffle() }, Modifier.padding(horizontal = 16.dp)) { Text("Shuffle what is next") } }
            item { TextButton({ controller.clearQueue(); list = false }, Modifier.padding(16.dp)) { Text("Stop and clear") } }
        }
    }
    if (audio) ModalBottomSheet({ audio = false }) {
        cast.tracks.forEachIndexed { n, (index, language) ->
            ListItem({ Text("Audio ${n + 1} ($language)") }, Modifier.clickable { controller.command("/track", "&i=$index"); audio = false })
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun <T : Any> Choice(label: String, key: String, values: Map<String, *>, default: T,
                             options: List<Pair<T, String>>, save: (String, Any) -> Unit) {
    Text(label, color = Muted, modifier = Modifier.padding(top = 10.dp))
    val selected = values[key] ?: default
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, text) -> FilterChip(selected == value, { save(key, value) }, { Text(text) }) }
    }
}

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
    ElevatedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) { Column(Modifier.padding(16.dp), content = content) }
}

@Composable
private fun Settings(values: Map<String, *>, accent: Color, save: (String, Any) -> Unit, back: () -> Unit,
                     changeTv: () -> Unit, quit: () -> Unit) {
    var privacy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Background).pointerInput(Unit) { detectTapGestures {} }
        .verticalScroll(rememberScrollState()).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.Rounded.ArrowBack, "Back") }
            Title("Settings")
        }
        Group("Your TV") {
            Text(values["tvname"] as? String ?: "My TV")
            TextButton(changeTv) { Text("Change TV") }
        }
        Group("Playback") {
            Choice("Screen fit (videos and photos)", "scale", values, "fit", listOf("fit" to "Fit", "fill" to "Fill", "stretch" to "Stretch"), save)
            Choice("Back and forward jump", "skip", values, 10, listOf(5, 10, 15, 30, 60).map { it to "$it s" }, save)
            Choice("Speed", "speed", values, 100, listOf(50 to "0.5x", 75 to "0.75x", 100 to "1x", 125 to "1.25x", 150 to "1.5x", 200 to "2x"), save)
            Choice("Continue videos where you stopped", "resume", values, 1, listOf(1 to "On", 0 to "Off"), save)
            Choice("When a file ends", "repeat", values, 0, listOf(0 to "Next", 1 to "Repeat one", 2 to "Repeat all", 3 to "Stop"), save)
            Choice("Photo slideshow", "slide", values, 5, listOf(0 to "Off", 3 to "3 s", 5 to "5 s", 10 to "10 s", 30 to "30 s"), save)
            Choice("Title on TV", "title", values, 1, listOf(1 to "Show", 0 to "Hide"), save)
        }
        Group("Screen mirroring") {
            Choice("Picture quality (applies next time)", "quality", values, 1, listOf(0 to "Smooth", 1 to "Balanced", 2 to "Sharp"), save)
        }
        Group("Subtitles") {
            Choice("Size", "subsize", values, 30, listOf(22 to "Small", 30 to "Medium", 40 to "Large", 52 to "Huge"), save)
            Choice("Colour", "subyellow", values, 0, listOf(0 to "White", 1 to "Yellow"), save)
            Choice("Timing", "subdelay", values, 0, listOf(-2000, -1000, -500, 0, 500, 1000, 2000).map { it to "${it / 1000f} s" }, save)
        }
        Group("Accent colour") {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Accents.forEach { hex ->
                    Box(Modifier.size(44.dp).shadow(6.dp, CircleShape).background(parse(hex), CircleShape)
                        .border(3.dp, if (parse(hex) == accent) Color.White else Color.Transparent, CircleShape)
                        .clickable { save("accent2", hex) })
                }
            }
        }
        Group("About") {
            Text("Modern Cast 7.0")
            TextButton({ privacy = true }) { Text("Privacy policy") }
            TextButton(quit) { Text("Close TV and phone app") }
        }
    }
    if (privacy) AlertDialog({ privacy = false }, { TextButton({ privacy = false }) { Text("OK") } },
        title = { Text("Privacy policy") }, text = {
            Text("Modern Cast does not collect or send personal data to the developer or anyone else.\n\n" +
                "Files you pick go only to the TV you connect to, over your local network.\n\n" +
                "The TV address, code, settings and crash details stay on your devices. There are no ads, accounts or analytics. " +
                "Uninstalling removes the data.")
        })
}
