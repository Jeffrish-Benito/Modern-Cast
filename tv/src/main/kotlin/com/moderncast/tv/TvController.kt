package com.moderncast.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.moderncast.common.Crash
import com.moderncast.common.HttpServer
import com.moderncast.common.enc
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A photo and the way up it was taken. */
class Shot(val bitmap: Bitmap, val rotation: Int)

/** Everything the TV is doing. The screen reads this; the phone and the remote change it. */
class TvController(private val context: Context, val pin: String, private val quit: () -> Unit) : MirrorReceiver.Screen {
    private val main = Handler(Looper.getMainLooper())

    // Starts after half a second of data, and never holds more than 32 MB on a 1 GB TV
    val player: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(DefaultRenderersFactory(context).setEnableDecoderFallback(true))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(10000, 30000, 500, 1500)
            .setTargetBufferBytes(32 * 1024 * 1024).build())
        .build()
    var buffering by mutableStateOf(false); private set
    var state by mutableStateOf("idle"); private set
    var type by mutableStateOf("video"); private set
    var name by mutableStateOf(""); private set
    var photo by mutableStateOf<Shot?>(null); private set
    var turn by mutableIntStateOf(0); private set
    var flipX by mutableStateOf(false); private set
    var flipY by mutableStateOf(false); private set
    var transition by mutableStateOf("fade"); private set
    var next by mutableStateOf(""); private set
    var scale by mutableStateOf("fit"); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set
    var subtitle by mutableStateOf(""); private set
    var subSize by mutableIntStateOf(30); private set
    var subYellow by mutableStateOf(false); private set
    var titleVisible by mutableStateOf(false); private set
    var controlsVisible by mutableStateOf(false); private set
    var loading by mutableStateOf(false); private set
    var home by mutableStateOf("ready"); private set
    var error by mutableStateOf(""); private set
    var mirrorRatio by mutableStateOf(16f / 9f); private set

    @Volatile var mirrorSurface: Surface? = null
    var mirror: MirrorReceiver? = null

    private var id = ""
    private var rotation = 0
    private var skip = 10
    private var showTitle = true
    private var subDelay = 0
    private var subtitles: Subtitles? = null
    private var generation = 0
    private var phoneSeen = 0L
    private var endedAt = 0L
    private var titleUntil = 0L
    private var controlsUntil = 0L
    private var wrong = 0
    private var lockedUntil = 0L

    private val tick = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            position = player.currentPosition.coerceAtLeast(0)
            duration = player.duration.let { if (it == C.TIME_UNSET) 0 else it }
            subtitle = subtitles?.at(position - subDelay) ?: ""
            titleVisible = showTitle && type == "video" && now < titleUntil
            controlsVisible = (state == "playing" || state == "paused") && (state == "paused" || type == "audio" || now < controlsUntil)
            home = if (now - endedAt < 20000) "ended" else if (now - phoneSeen < 4000) "linked" else "ready"
            main.postDelayed(this, 200)
        }
    }

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING && (state == "playing" || state == "paused")
                if (playbackState == Player.STATE_ENDED) {
                    endedAt = System.currentTimeMillis()
                    stopMedia("ended")
                } else if (playbackState == Player.STATE_READY && state == "loading" && type != "photo") {
                    state = if (player.playWhenReady) "playing" else "paused"
                    if (type == "audio" || !player.currentTracks.containsType(C.TRACK_TYPE_VIDEO)) loading = false
                }
            }
            override fun onRenderedFirstFrame() { loading = false }
            override fun onTracksChanged(tracks: Tracks) {
                val sound = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                if (sound.isNotEmpty() && sound.none { it.isSupported }) error = "This TV cannot play the sound in this file"
            }
            override fun onPlayerError(e: PlaybackException) {
                stopMedia("error")
                error = "This TV could not play the file"
            }
        })
        main.post(tick)
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
        player.release()
    }

    private fun <T> onMain(work: () -> T): T? {
        val task = FutureTask(Callable { work() })
        main.post(task)
        return runCatching { task.get(5, TimeUnit.SECONDS) }.getOrNull()
    }

    // ---- commands from the phone ----
    fun handle(request: HttpServer.Request, out: OutputStream) {
        val reply = onMain { command(request) }
        if (reply == null) HttpServer.reply(out, "503 Busy", "") else HttpServer.reply(out, reply.first, reply.second)
    }

    private fun checkPin(given: String): Boolean {
        val now = System.currentTimeMillis()
        if (now < lockedUntil) return false
        if (pin == given) return true
        if (++wrong >= 5) { wrong = 0; lockedUntil = now + 60000 }
        return false
    }

    private fun command(r: HttpServer.Request): Pair<String, String> {
        if (!checkPin(r.text("pin")))
            return (if (System.currentTimeMillis() < lockedUntil) "429 Too Many Requests" else "403 Forbidden") to ""
        phoneSeen = System.currentTimeMillis()
        when (r.path) {
            "/set" -> apply(r)
            "/play" -> play(r)
            "/pause" -> pause(true)
            "/resume" -> pause(false)
            "/seek" -> seek(r.num("ms").toLong())
            "/skip" -> seek(player.currentPosition + r.num("ms"))
            "/stop" -> stopMedia("idle")
            "/track" -> selectAudio(r.num("i"))
            "/sub" -> loadSubtitles(source(r, "sub"), generation)
            "/volume" -> (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager).adjustStreamVolume(
                AudioManager.STREAM_MUSIC, when (r.num("d", 1)) { 0 -> AudioManager.ADJUST_TOGGLE_MUTE; 1 -> AudioManager.ADJUST_RAISE
                    else -> AudioManager.ADJUST_LOWER },
                AudioManager.FLAG_SHOW_UI)
            "/clearcrash" -> Crash.clear(context)
            "/quit" -> main.postDelayed({ quit() }, 300)
        }
        return "200 OK" to status()
    }

    private fun audioGroups() = player.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }

    private fun status(): String {
        val tracks = audioGroups().mapIndexed { i, g -> "$i:${g.getTrackFormat(0).language ?: "und"}" }.joinToString(",")
        return "state=$state\nid=$id\npos=${player.currentPosition.coerceAtLeast(0)}\ndur=$duration\ntracks=$tracks\n" +
            "error=${enc(error)}\ncrash=${enc(Crash.read(context))}\n"
    }

    private fun selectAudio(i: Int) {
        val group = audioGroups().getOrNull(i) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0)).build()
    }

    private fun apply(r: HttpServer.Request) {
        scale = r.text("scale", scale)
        skip = r.num("skip", skip)
        subSize = r.num("subsize", subSize)
        subDelay = r.num("subdelay", subDelay)
        subYellow = r.num("subyellow", if (subYellow) 1 else 0) == 1
        showTitle = r.num("title", if (showTitle) 1 else 0) == 1
        transition = r.text("trans", transition)
        turn = r.num("urot", turn)
        flipX = r.num("fx", if (flipX) 1 else 0) == 1
        flipY = r.num("fy", if (flipY) 1 else 0) == 1
        player.setPlaybackSpeed(r.num("speed", 100).coerceIn(25, 400) / 100f)
    }

    /** Media addresses always point back at the phone that sent the command. */
    private fun source(r: HttpServer.Request, key: String): String? {
        val path = r.text(key)
        return if (path.startsWith("/m/")) "http://${r.ip}:${r.num("port")}$path" else null
    }

    private fun play(r: HttpServer.Request) {
        val url = source(r, "path") ?: return
        endedAt = 0
        // from one photo to the next the old one stays up, so the transition has something to leave
        if (r.text("type") == "photo" && state == "photo") {
            generation++
            error = ""
        } else stopMedia("loading")
        val mine = generation
        type = r.text("type", "video")
        id = r.text("id")
        name = r.text("name")
        next = r.text("next")
        rotation = r.num("rot")
        loading = type != "audio" && photo == null
        if (type == "photo") { loadPhoto(url, mine); return }
        titleUntil = System.currentTimeMillis() + 4000
        showControls()
        loadSubtitles(source(r, "sub"), mine)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides().build()
        player.setMediaItem(MediaItem.fromUri(url), r.num("at").toLong())
        player.playWhenReady = true
        player.prepare()
    }

    private fun showControls() { controlsUntil = System.currentTimeMillis() + 3500 }

    private fun pause(paused: Boolean) {
        if (state != "playing" && state != "paused") return
        player.playWhenReady = !paused
        state = if (paused) "paused" else "playing"
        showControls()
    }

    private fun seek(ms: Long) {
        if (state != "playing" && state != "paused") return
        player.seekTo(ms.coerceIn(0, maxOf(0, duration)))
        showControls()
    }

    // ---- the TV's own remote ----
    fun toggle() = pause(state == "playing")
    /** Back on the remote stops what is playing; a second press leaves the app. */
    fun back(): Boolean {
        if (state == "idle" || state == "ended" || state == "error") return false
        stopMedia("idle")
        return true
    }
    fun jump(direction: Int) = seek(player.currentPosition + direction * skip * 1000L)

    private fun stopMedia(next: String) {
        generation++
        if (state == "mirror") mirror?.stop()
        state = next
        player.stop()
        player.clearMediaItems()
        subtitles = null
        subtitle = ""
        photo = null
        loading = false
        buffering = false
        titleVisible = false
        controlsVisible = false
        error = ""
    }

    private fun download(url: String, limit: Int): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 15000
        connection.inputStream.use { input ->
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(32768)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                bytes.write(buffer, 0, n)
                if (bytes.size() > limit) throw java.io.IOException("file too large")
            }
            return bytes.toByteArray()
        }
    }

    private fun loadSubtitles(url: String?, mine: Int) {
        if (url == null) return
        thread {
            val loaded = runCatching { Subtitles(String(download(url, 2 * 1024 * 1024))) }.getOrNull()
            main.post { if (mine == generation) subtitles = loaded }
        }
    }

    private fun loadPhoto(url: String, mine: Int) {
        thread {
            val bitmap = try {
                val data = download(url, 30 * 1024 * 1024)
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(data, 0, data.size, options)
                var sample = 1
                while (options.outWidth / sample > 1920 || options.outHeight / sample > 1920) sample *= 2
                BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (e: java.io.IOException) {
                null
            } catch (e: OutOfMemoryError) {
                null
            }
            main.post {
                if (mine != generation) return@post
                if (bitmap == null) {
                    stopMedia("error")
                    error = "Could not show this photo"
                } else {
                    photo = Shot(bitmap, rotation)
                    loading = false
                    state = "photo"
                }
            }
        }
    }

    // ---- screen mirroring ----
    override fun allow(pin: String) = onMain { checkPin(pin) } == true

    override fun open(): Surface? {
        onMain {
            stopMedia("mirror")
            type = "mirror"
        } ?: return null
        repeat(50) {
            mirrorSurface?.let { if (it.isValid) return it }
            Thread.sleep(40)
        }
        onMain { stopMedia("idle") }
        return null
    }

    override fun size(width: Int, height: Int) { main.post { mirrorRatio = width.toFloat() / height } }

    override fun closed(error: String) {
        main.post {
            if (state == "mirror") {
                state = "idle"
                stopMedia("idle")
                this.error = error
            }
        }
    }
}
