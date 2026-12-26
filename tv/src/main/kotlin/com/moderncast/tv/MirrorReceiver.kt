package com.moderncast.tv

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.view.Surface
import com.moderncast.common.MIRROR_PORT
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.concurrent.ArrayBlockingQueue
import kotlin.concurrent.thread

/** Receives and shows the phone's screen. */
class MirrorReceiver(private val screen: Screen) {
    interface Screen {
        fun allow(pin: String): Boolean
        /** Gets the TV ready and returns where to draw, or null. */
        fun open(): Surface?
        fun size(width: Int, height: Int)
        fun closed(error: String)
    }

    private val server = ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(MIRROR_PORT)) }
    @Volatile private var current: Socket? = null

    init {
        thread {
            while (!server.isClosed) {
                try { receive(server.accept()) } catch (e: IOException) { }
            }
        }
    }

    fun stop() { runCatching { current?.close() } }
    fun close() { stop(); runCatching { server.close() } }

    private fun receive(socket: Socket) {
        current = socket
        var codec: MediaCodec? = null
        var track: AudioTrack? = null
        var player: Thread? = null
        val sound = ArrayBlockingQueue<ByteArray>(12)
        var opened = false
        var error = ""
        try {
            socket.soTimeout = 5000
            val input = DataInputStream(BufferedInputStream(socket.getInputStream(), 64 * 1024))
            if (!screen.allow(input.readUTF())) return
            socket.getOutputStream().write(1)
            socket.soTimeout = 15000
            val surface = screen.open() ?: return
            opened = true
            val info = MediaCodec.BufferInfo()
            while (true) {
                val type = input.readByte().toInt()
                val length = input.readInt()
                if (length < 0 || length > 4 * 1024 * 1024) throw IOException("bad data")
                val data = ByteArray(length)
                input.readFully(data)
                if (type == 1) {
                    val header = DataInputStream(ByteArrayInputStream(data))
                    val width = header.readInt()
                    val height = header.readInt()
                    val format = MediaFormat.createVideoFormat("video/avc", width, height)
                    for (key in arrayOf("csd-0", "csd-1")) {
                        val n = header.readInt()
                        if (n < 0 || n > 4096) throw IOException("bad data")
                        val csd = ByteArray(n)
                        header.readFully(csd)
                        if (n > 0) format.setByteBuffer(key, ByteBuffer.wrap(csd))
                    }
                    codec?.release()
                    screen.size(width, height)
                    codec = MediaCodec.createDecoderByType("video/avc").apply {
                        configure(format, surface, null, 0)
                        start()
                    }
                } else if (type == 2) {
                    val decoder = codec ?: continue
                    var slot = -1
                    var tries = 0
                    while (slot < 0 && tries++ < 100) {
                        draw(decoder, info)
                        slot = decoder.dequeueInputBuffer(10000)
                    }
                    if (slot < 0) throw IOException("decoder stalled")
                    val buffer = decoder.getInputBuffer(slot) ?: throw IOException("decoder stalled")
                    buffer.clear()
                    buffer.put(data)
                    decoder.queueInputBuffer(slot, 0, length, System.nanoTime() / 1000, 0)
                    draw(decoder, info)
                } else if (type == 3) {
                    if (track == null) {
                        val min = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                        @Suppress("DEPRECATION")
                        val output = AudioTrack(AudioManager.STREAM_MUSIC, 44100, AudioFormat.CHANNEL_OUT_STEREO,
                            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 16 * 1024), AudioTrack.MODE_STREAM)
                        output.play()
                        track = output
                        player = thread {
                            try {
                                while (true) sound.take().let { output.write(it, 0, it.size) }
                            } catch (e: InterruptedException) { }
                        }
                    }
                    if (!sound.offer(data)) sound.clear() // drop old sound rather than fall behind
                }
            }
        } catch (e: EOFException) {
            // the phone stopped
        } catch (e: IOException) {
            if (!socket.isClosed) error = "Screen mirroring was interrupted"
        } catch (e: RuntimeException) {
            error = "This TV could not show the screen"
        } finally {
            player?.interrupt()
            runCatching { player?.join(1000) }
            track?.release()
            codec?.release()
            runCatching { socket.close() }
            current = null
            if (opened) screen.closed(error)
        }
    }

    private fun draw(codec: MediaCodec, info: MediaCodec.BufferInfo) {
        while (true) {
            val out = codec.dequeueOutputBuffer(info, 0)
            if (out == MediaCodec.INFO_TRY_AGAIN_LATER) return
            if (out >= 0) codec.releaseOutputBuffer(out, true)
        }
    }
}
