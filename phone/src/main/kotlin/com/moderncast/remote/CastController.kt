package com.moderncast.remote

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.moderncast.common.FIND_PORT
import com.moderncast.common.HttpServer
import com.moderncast.common.TV_PORT
import com.moderncast.common.enc
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class Item(val uri: Uri, val name: String, val type: String, val mime: String, val size: Long, val token: String) {
    @Volatile var subtitle: Item? = null
}

/** A file picked in the library. */
class Media(val uri: Uri, val name: String, val type: String)

data class CastState(
    val connected: Boolean = false,
    val message: String = "Not connected",
    val state: String = "idle",
    val position: Int = 0,
    val duration: Int = 0,
    val tracks: List<Pair<Int, String>> = emptyList(),
    val crash: String = "",
    val queue: List<Item> = emptyList(),
    val index: Int = -1,
    val tvs: Map<String, String> = emptyMap(),
    val searching: Boolean = false,
    val mirroring: Boolean = false,
    val sleepMinutes: Int = 0,
    val slidesPaused: Boolean = false,
)

/** Serves the chosen files to the TV and controls it. */
class CastController(private val context: Context, private val busy: (Boolean) -> Unit) {
    private val prefs = context.getSharedPreferences("s", Context.MODE_PRIVATE)
    private val served = ConcurrentHashMap<String, Item>()
    private val random = SecureRandom()
    private val queue = CopyOnWriteArrayList<Item>()
    // Commands have their own thread, so a slow status check never delays a button
    private val commands = Executors.newSingleThreadExecutor()
    private val poller = Executors.newSingleThreadScheduledExecutor()
    private val server = HttpServer(0, ::serve)
    private val tvs = ConcurrentHashMap<String, String>()
    private val heard = ConcurrentHashMap<String, Long>()

    @Volatile private var live = CastState()
    @Volatile var mirroring = false
    @Volatile private var searching = false
    @Volatile private var index = -1
    @Volatile private var playId = ""
    @Volatile private var slidesPaused = false
    private var slide: ScheduledFuture<*>? = null
    @Volatile private var failures = 0
    @Volatile private var pendingSubtitle: Item? = null
    @Volatile private var badCode = false
    @Volatile private var sleepAt = 0L
    private var lastRetry = 0L
    private val resume = context.getSharedPreferences("resume", Context.MODE_PRIVATE)

    init {
        poller.scheduleWithFixedDelay({ runCatching { poll() } }, 500, 700, TimeUnit.MILLISECONDS)
    }

    fun snapshot() = live.copy(queue = queue.toList(), index = index, tvs = HashMap(tvs),
        searching = searching, mirroring = mirroring, slidesPaused = slidesPaused,
        sleepMinutes = if (sleepAt == 0L) 0 else ((sleepAt - System.currentTimeMillis()) / 60000 + 1).toInt())

    fun close() {
        poller.shutdownNow()
        commands.shutdownNow()
        server.close()
    }

    fun report(message: String) { live = live.copy(message = message) }

    private fun describe(uri: Uri, type: String): Item {
        var name = "File"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val s = c.getColumnIndex(OpenableColumns.SIZE)
                if (n >= 0) name = c.getString(n) ?: name
                if (s >= 0) size = c.getLong(s)
            }
        }
        val token = newToken()
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        return Item(uri, name, type, mime, size, token).also { served[token] = it }
    }

    private fun serve(request: HttpServer.Request, out: OutputStream) {
        val item = if (request.path.startsWith("/m/")) served[request.path.substring(3)] else null
        val file = item?.let { context.contentResolver.openFileDescriptor(it.uri, "r") }
        if (item == null || file == null) {
            HttpServer.reply(out, "404 Not Found", "")
            return
        }
        file.use { fd ->
            val size = if (fd.statSize >= 0) fd.statSize else item.size
            val mime = item.mime.ifEmpty { context.contentResolver.getType(item.uri) ?: "application/octet-stream" }
            HttpServer.file(request, out, size, mime) { offset ->
                // closing this stream must leave the file open: "use" above closes it
                val stream = object : FileInputStream(fd.fileDescriptor) { override fun close() {} }
                stream.channel.position(offset)
                stream
            }
        }
    }

    private fun call(path: String, params: String = ""): Boolean {
        val ip = prefs.getString("ip", "").orEmpty()
        if (ip.isEmpty()) return false
        var connection: HttpURLConnection? = null
        try {
            val url = URL("http://$ip:$TV_PORT$path?pin=${enc(prefs.getString("pin", "").orEmpty())}$params")
            connection = (url.openConnection() as HttpURLConnection).apply { connectTimeout = 3000; readTimeout = 6000 }
            val code = connection.responseCode
            if (code == 403 || code == 429) {
                failures = 3
                badCode = true
                live = live.copy(connected = false,
                    message = if (code == 403) "That code is not right" else "Too many wrong codes. Wait a minute.")
                return false
            }
            if (code != 200) return false
            val values = connection.inputStream.bufferedReader().readLines().filter { '=' in it }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            read(values)
            failures = 0
            return true
        } catch (e: IOException) {
            if (++failures >= 3) live = live.copy(connected = false, message = "TV not reachable. Is Modern Cast open on the TV?")
            return false
        } finally {
            connection?.disconnect()
        }
    }

    private fun read(values: Map<String, String>) {
        fun decoded(key: String) = URLDecoder.decode(values[key].orEmpty(), "UTF-8")
        val state = values["state"] ?: "idle"
        val tracks = values["tracks"].orEmpty().split(',').filter { ':' in it }.mapNotNull { entry ->
            entry.substringBefore(':').toIntOrNull()?.let { it to entry.substringAfter(':') }
        }
        badCode = false
        live = live.copy(connected = true, state = state, message = decoded("error").ifEmpty { "Connected" },
            position = values["pos"]?.toIntOrNull() ?: 0, duration = values["dur"]?.toIntOrNull() ?: 0,
            tracks = tracks, crash = decoded("crash"))
        if (values["id"] == playId) remember(state)
        // "ended" counts only for the item sent last, and only once
        val finished = synchronized(this) {
            (state == "ended" && playId.isNotEmpty() && playId == values["id"]).also { if (it) playId = "" }
        }
        if (finished) advance()
    }

    private fun key(item: Item) = "${item.name}:${item.size}"

    /** Keeps the place in longer videos so they can carry on later. */
    private fun remember(state: String) {
        val item = queue.getOrNull(index) ?: return
        if (item.type != "video" || live.duration < 120000) return
        if (state == "ended" || live.position > live.duration - 30000) resume.edit().remove(key(item)).apply()
        else if ((state == "playing" || state == "paused") && live.position > 20000)
            resume.edit().putInt(key(item), live.position).apply()
    }

    private fun poll() {
        var working = false
        val time = System.currentTimeMillis()
        if (sleepAt != 0L && time >= sleepAt) {
            sleepAt = 0
            playId = ""
            cancelSlide()
            call("/stop")
        }
        // a TV that dropped off is tried again every few seconds
        if (!live.connected && failures >= 3 && !badCode && time - lastRetry > 5000) {
            lastRetry = time
            call("/status")
        }
        if (prefs.getString("ip", "").orEmpty().isNotEmpty() && (live.connected || failures < 3) && call("/status")) {
            working = live.state == "playing" || live.state == "loading" || live.state == "paused" ||
                (live.state == "photo" && slide != null)
        }
        busy(working || mirroring)
    }

    private fun advance() {
        val repeat = prefs.getInt("repeat", 0) // 0 off, 1 this one, 2 the whole list
        if (repeat == 1) play(index)
        else if (prefs.getInt("autoplay", 1) == 1 && index + 1 < queue.size) play(index + 1)
        else if (repeat == 2 && queue.isNotEmpty()) play(0)
    }

    @Synchronized
    private fun cancelSlide() {
        slide?.cancel(false)
        slide = null
    }

    /** The slideshow runs on its own clock, and loops through every photo in the list. */
    @Synchronized
    private fun armSlide() {
        cancelSlide()
        val seconds = prefs.getInt("slide", 5)
        if (seconds <= 0 || slidesPaused || queue.getOrNull(index)?.type != "photo") return
        slide = poller.schedule(Runnable {
            val count = queue.size
            val next = (1 until count).map { (index + it) % count }.firstOrNull { queue.getOrNull(it)?.type == "photo" }
            if (next != null) commands.execute { send(next, -1) }
        }, seconds.toLong(), TimeUnit.SECONDS)
    }

    fun toggleSlides() {
        slidesPaused = !slidesPaused
        armSlide()
    }

    private fun sendSettings() {
        call("/set", "&scale=${prefs.getString("scale", "fit")}&speed=${prefs.getInt("speed", 100)}" +
            "&skip=${prefs.getInt("skip", 10)}&subsize=${prefs.getInt("subsize", 30)}" +
            "&subdelay=${prefs.getInt("subdelay", 0)}&subyellow=${prefs.getInt("subyellow", 0)}" +
            "&title=${prefs.getInt("title", 1)}&trans=${prefs.getString("trans", "fade")}&urot=${prefs.getInt("urot", 0)}" +
            "&fx=${prefs.getInt("flipx", 0)}&fy=${prefs.getInt("flipy", 0)}")
    }

    fun connect() {
        failures = 0
        badCode = false
        live = live.copy(connected = false, message = "Connecting...")
        commands.execute { sendSettings() }
    }

    fun settingsChanged() {
        commands.execute { sendSettings() }
        armSlide()
    }

    fun command(path: String, params: String = "") {
        failures = 0
        commands.execute { call(path, params) }
    }

    /** Adds files; a null type means work it out from each file. */
    fun add(uris: List<Uri>, type: String?, start: Int = 0, replace: Boolean = false, playNow: Boolean = true) {
        commands.execute {
            if (replace) { queue.clear(); served.clear(); index = -1 }
            val first = queue.size
            uris.forEach { uri ->
                runCatching {
                    val mime = context.contentResolver.getType(uri).orEmpty()
                    queue.add(describe(uri, type ?: when {
                        mime.startsWith("image/") -> "photo"
                        mime.startsWith("audio/") -> "audio"
                        else -> "video"
                    }))
                }
            }
            queue.getOrNull(first + start)?.let {
                if (it.type == "video" && pendingSubtitle != null) { it.subtitle = pendingSubtitle; pendingSubtitle = null }
            }
            if (playNow) send(first + start, -1)
        }
    }

    /** Plays a list from the library, starting at the one tapped. */
    fun cast(files: List<Media>, start: Int) {
        failures = 0
        slidesPaused = false
        commands.execute {
            queue.clear()
            served.clear()
            queue.addAll(files.map { prepare(it) })
            send(start, -1)
        }
    }

    fun enqueue(files: List<Media>) {
        commands.execute { queue.addAll(files.map { prepare(it) }) }
    }

    // The type and size are looked up only when the TV asks for the file, so long lists start at once
    private fun prepare(media: Media): Item {
        val item = Item(media.uri, media.name, media.type, "", 0, newToken())
        served[item.token] = item
        return item
    }

    private fun newToken(): String {
        val bytes = ByteArray(12).also { random.nextBytes(it) }
        return bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    fun remove(i: Int) {
        commands.execute {
            if (i == index || i !in queue.indices) return@execute
            queue.removeAt(i)
            if (i < index) index--
        }
    }

    fun moveUp(i: Int) {
        commands.execute {
            if (i <= 0 || i >= queue.size) return@execute
            queue.add(i - 1, queue.removeAt(i))
            if (index == i) index = i - 1 else if (index == i - 1) index = i
        }
    }

    /** Mixes everything that has not played yet. */
    fun shuffle() {
        commands.execute {
            val from = index + 1
            val rest = queue.drop(from).shuffled()
            while (queue.size > from) queue.removeAt(queue.size - 1)
            queue.addAll(rest)
        }
    }

    fun sleep(minutes: Int) { sleepAt = if (minutes == 0) 0 else System.currentTimeMillis() + minutes * 60000L }

    fun play(i: Int) {
        failures = 0
        commands.execute { send(i, -1) }
    }

    fun clearQueue() {
        commands.execute {
            cancelSlide()
            call("/stop")
            queue.clear()
            served.clear()
            index = -1
        }
    }

    fun setSubtitle(uri: Uri) {
        commands.execute {
            val subtitle = describe(uri, "sub")
            val current = queue.getOrNull(index)
            if (current?.type == "video") {
                current.subtitle = subtitle
                call("/sub", "&port=${server.port}&sub=${enc("/m/" + subtitle.token)}")
            } else pendingSubtitle = subtitle
        }
    }

    private fun send(i: Int, at: Int) {
        val item = queue.getOrNull(i) ?: return
        val start = if (at >= 0) at else if (item.type == "video" && prefs.getInt("resume", 1) == 1) resume.getInt(key(item), 0) else 0
        cancelSlide()
        index = i
        playId = "${item.token}-${System.currentTimeMillis()}"
        busy(true)
        sendSettings()
        val subtitle = item.subtitle?.let { "&sub=" + enc("/m/" + it.token) } ?: ""
        val sent = call("/play", "&port=${server.port}&path=${enc("/m/" + item.token)}&type=${item.type}" +
            "&name=${enc(item.name)}&next=${enc(queue.getOrNull(i + 1)?.name ?: "")}" +
            "&id=$playId&at=$start&rot=${rotation(item)}$subtitle")
        if (!sent && live.message == "Connected") live = live.copy(message = "The TV did not answer")
        armSlide()
    }

    private fun rotation(item: Item): Int {
        if (item.type != "photo" || Build.VERSION.SDK_INT < 24) return 0
        return runCatching {
            context.contentResolver.openInputStream(item.uri)?.use {
                when (android.media.ExifInterface(it).getAttributeInt("Orientation", 1)) {
                    6 -> 90
                    3 -> 180
                    8 -> 270
                    else -> 0
                }
            } ?: 0
        }.getOrDefault(0)
    }

    /** One quiet look for TVs on Wi-Fi or this phone's hotspot. */
    @Synchronized
    fun find() {
        if (searching) return
        searching = true
        failures = 0
        thread {
            try {
                DatagramSocket().use { socket ->
                    socket.broadcast = true
                    socket.soTimeout = 500
                    val question = "TVCAST?".toByteArray()
                    val targets = mutableListOf(InetAddress.getByName("255.255.255.255"))
                    Collections.list(NetworkInterface.getNetworkInterfaces()).forEach { network ->
                        network.interfaceAddresses.forEach { a -> a.broadcast?.let { targets.add(it) } }
                    }
                    targets.forEach { runCatching { socket.send(DatagramPacket(question, question.size, it, FIND_PORT)) } }
                    val end = System.currentTimeMillis() + 2000
                    val buffer = ByteArray(128)
                    while (System.currentTimeMillis() < end) {
                        val packet = DatagramPacket(buffer, buffer.size)
                        try { socket.receive(packet) } catch (e: SocketTimeoutException) { continue }
                        val reply = String(buffer, 0, packet.length)
                        if (!reply.startsWith("TVCAST ")) continue
                        val ip = packet.address.hostAddress ?: continue
                        tvs[ip] = reply.substring(7)
                        // the same TV with a new address: follow it
                        if (!live.connected && reply.substring(7) == prefs.getString("tvname", "") &&
                            ip != prefs.getString("ip", "")) prefs.edit().putString("ip", ip).apply()
                        heard[ip] = System.currentTimeMillis()
                    }
                }
            } catch (e: IOException) {
                // no network yet: the screen keeps searching
            } finally {
                heard.filter { System.currentTimeMillis() - it.value > 9000 }.keys.forEach { tvs.remove(it); heard.remove(it) }
                searching = false
            }
        }
    }
}
