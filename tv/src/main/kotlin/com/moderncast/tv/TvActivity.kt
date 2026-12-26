package com.moderncast.tv

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.moderncast.common.Crash
import com.moderncast.common.FIND_PORT
import com.moderncast.common.HttpServer
import com.moderncast.common.TV_PORT
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.InetSocketAddress
import java.security.SecureRandom
import java.util.Collections
import kotlin.concurrent.thread

class TvActivity : ComponentActivity() {
    private var tv: TvController? = null
    private var server: HttpServer? = null
    private var finder: DatagramSocket? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Crash.install(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = getPreferences(MODE_PRIVATE)
        val pin = prefs.getString("pin6", null) ?: (100000 + SecureRandom().nextInt(900000)).toString().also {
            prefs.edit().putString("pin6", it).apply()
        }
        val controller = TvController(this, pin) { finish() }
        tv = controller
        var problem = ""
        try {
            server = HttpServer(TV_PORT, controller::handle)
            controller.mirror = MirrorReceiver(controller)
            answerSearches()
        } catch (e: IOException) {
            problem = "Could not start. Close Modern Cast and open it again."
        }
        setContent { TvScreen(controller, problem, ::address) }
    }

    /** This TV's address on the network, for the waiting screen. */
    private fun address(): String = runCatching {
        Collections.list(NetworkInterface.getNetworkInterfaces())
            .flatMap { Collections.list(it.inetAddresses) }
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    }.getOrNull() ?: ""

    private fun answerSearches() {
        val socket = DatagramSocket(null).apply { reuseAddress = true; bind(InetSocketAddress(FIND_PORT)) }
        finder = socket
        thread {
            val buffer = ByteArray(64)
            while (!socket.isClosed) {
                try {
                    val question = DatagramPacket(buffer, buffer.size)
                    socket.receive(question)
                    if (String(buffer, 0, question.length) != "TVCAST?") continue
                    val answer = "TVCAST ${Build.MODEL}".toByteArray()
                    socket.send(DatagramPacket(answer, answer.size, question.socketAddress))
                } catch (e: IOException) {
                }
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val controller = tv ?: return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> controller.toggle()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> controller.jump(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> controller.jump(1)
            KeyEvent.KEYCODE_BACK -> if (!controller.back()) return super.onKeyDown(keyCode, event)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    /** Leaving the app frees everything: important on a 1 GB TV. */
    override fun onStop() {
        super.onStop()
        server?.close()
        finder?.close()
        tv?.mirror?.close()
        tv?.release()
        server = null
        finder = null
        tv = null
        finish()
    }
}
