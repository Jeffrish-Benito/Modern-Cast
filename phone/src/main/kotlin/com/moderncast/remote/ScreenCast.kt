package com.moderncast.remote

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.WindowManager
import com.moderncast.common.MIRROR_PORT
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

/** Sends the screen to the TV. Packets: type (1 = size and setup, 2 = video, 3 = sound), length, data. */
class ScreenCast(
    private val context: Context,
    private val projection: MediaProjection,
    private val ip: String,
    private val pin: String,
    private val sound: ((running: () -> Boolean, send: (ByteArray, Int) -> Unit) -> Unit)?,
    private val done: (String) -> Unit,
    private val quality: Int,
) : Thread() {
    @Volatile private var running = true
    private val socket = Socket()
    private lateinit var out: DataOutputStream

    fun end() {
        running = false
        runCatching { socket.close() }
    }

    @Synchronized
    private fun send(type: Int, data: ByteArray, length: Int) {
        out.writeByte(type)
        out.writeInt(length)
        out.write(data, 0, length)
        out.flush()
    }

    /**
     * The phone screen, shrunk until it fits inside 1280 x 1072. Many TV decoders cannot draw more
     * than 1088 rows, which cut off the bottom of an upright phone screen.
     */
    private fun size(): Point {
        val real = Point()
        @Suppress("DEPRECATION")
        (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealSize(real)
        val f = minOf(1f, 1280f / maxOf(real.x, real.y), 1072f / real.y)
        return Point((real.x * f).toInt() / 16 * 16, (real.y * f).toInt() / 16 * 16)
    }

    override fun run() {
        var error = ""
        var codec: MediaCodec? = null
        var surface: Surface? = null
        var display: VirtualDisplay? = null
        var audio: Thread? = null
        // Android 14 requires this before the screen can be captured
        val callback = object : MediaProjection.Callback() {
            override fun onStop() { running = false }
        }
        try {
            projection.registerCallback(callback, Handler(Looper.getMainLooper()))
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(ip, MIRROR_PORT), 4000)
            out = DataOutputStream(BufferedOutputStream(socket.getOutputStream(), 64 * 1024))
            out.writeUTF(pin)
            out.flush()
            socket.soTimeout = 5000
            if (socket.getInputStream().read() != 1) throw IOException("The TV refused the code")
            val capture = sound
            if (capture != null) audio = thread {
                runCatching { capture({ running }) { data, n -> send(3, data, n) } }
            }
            var size = Point()
            var buffer = ByteArray(256 * 1024)
            val info = MediaCodec.BufferInfo()
            var checked = 0L
            while (running) {
                val now = System.currentTimeMillis()
                if (now - checked > 500) { // the phone may have been turned
                    checked = now
                    val latest = size()
                    if (latest != size) {
                        size = latest
                        display?.surface = null
                        codec?.stop()
                        codec?.release()
                        surface?.release()
                        val format = MediaFormat.createVideoFormat("video/avc", size.x, size.y)
                        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                        format.setInteger(MediaFormat.KEY_BIT_RATE, when (quality) { 0 -> 2500000; 2 -> 8000000; else -> 4500000 })
                        if (android.os.Build.VERSION.SDK_INT >= 26) format.setInteger("latency", 1)
                        format.setInteger("priority", 0)
                        format.setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                        format.setLong("repeat-previous-frame-after", 100000L)
                        val encoder = MediaCodec.createEncoderByType("video/avc")
                        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                        val input = encoder.createInputSurface()
                        encoder.start()
                        codec = encoder
                        surface = input
                        val existing = display
                        if (existing == null) display = projection.createVirtualDisplay("ModernCast", size.x, size.y, 320,
                            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, input, null, null)
                        else {
                            existing.resize(size.x, size.y, 320)
                            existing.surface = input
                        }
                    }
                }
                val encoder = codec ?: break
                val slot = encoder.dequeueOutputBuffer(info, 20000)
                if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val format = encoder.outputFormat
                    val bytes = ByteArrayOutputStream()
                    val header = DataOutputStream(bytes)
                    header.writeInt(size.x)
                    header.writeInt(size.y)
                    for (key in arrayOf("csd-0", "csd-1")) {
                        val csd = format.getByteBuffer(key)?.duplicate()
                        val data = ByteArray(csd?.remaining() ?: 0)
                        csd?.get(data)
                        header.writeInt(data.size)
                        header.write(data)
                    }
                    send(1, bytes.toByteArray(), bytes.size())
                } else if (slot >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        if (buffer.size < info.size) buffer = ByteArray(info.size * 2)
                        encoder.getOutputBuffer(slot)?.let {
                            it.position(info.offset)
                            it.get(buffer, 0, info.size)
                            send(2, buffer, info.size)
                        }
                    }
                    encoder.releaseOutputBuffer(slot, false)
                }
            }
        } catch (e: Exception) {
            if (running) error = "Screen mirroring stopped. Please try again."
        } finally {
            end()
            runCatching { audio?.join(1000) }
            display?.release()
            codec?.release()
            surface?.release()
            projection.unregisterCallback(callback)
            projection.stop()
            done(error)
        }
    }
}
