package com.moderncast.remote

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.net.Uri
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private var service by mutableStateOf<CastService?>(null)
    private var pickType = "video"
    private var shared by mutableStateOf<List<Uri>>(emptyList())
    private var allowedTick by mutableIntStateOf(0)

    private val library = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowedTick++ }

    private fun takeShared(intent: Intent?) {
        if (intent == null) return
        @Suppress("DEPRECATION")
        shared = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE -> intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    /** The phone's volume keys turn the TV up and down while connected. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val controller = service?.controller
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        if ((up || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) && controller != null && controller.snapshot().connected) {
            if (event.action == KeyEvent.ACTION_DOWN) controller.command("/volume", if (up) "&d=1" else "&d=-1")
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as CastService.Local).service
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null }
    }

    private val files = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) service?.controller?.add(uris, pickType)
    }
    private val subtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) service?.controller?.setSubtitle(uri)
    }
    private val screen = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null)
            service?.startMirror(result.resultCode, data, granted(Manifest.permission.RECORD_AUDIO))
    }
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { askScreen() }

    private fun granted(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xFF16052F.toInt()
        window.navigationBarColor = 0xFF2A0A52.toInt()
        if (savedInstanceState == null) takeShared(this.intent)
        val intent = Intent(this, CastService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
        bindService(intent, connection, Context.BIND_AUTO_CREATE)

        val actions = object : Actions {
            override fun pick(type: String) {
                pickType = type
                files.launch(arrayOf(when (type) { "photo" -> "image/*"; "audio" -> "audio/*"; else -> "video/*" }))
            }
            override fun pickSubtitle() = subtitle.launch(arrayOf("*/*"))
            override fun mirror() {
                val wanted = mutableListOf<String>()
                if (Build.VERSION.SDK_INT >= 29 && !granted(Manifest.permission.RECORD_AUDIO)) wanted.add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33 && !granted("android.permission.POST_NOTIFICATIONS")) wanted.add("android.permission.POST_NOTIFICATIONS")
                if (wanted.isEmpty()) askScreen() else permissions.launch(wanted.toTypedArray())
            }
            override fun allowLibrary(type: String) = library.launch(arrayOf(libraryPermission(type)))
            override fun quit() {
                service?.stopMirror()
                stopService(Intent(this@MainActivity, CastService::class.java))
                finish()
            }
        }

        setContent {
            val current = service
            var cast by remember { mutableStateOf(CastState()) }
            LaunchedEffect(current) {
                while (current != null) {
                    cast = current.controller.snapshot()
                    delay(250)
                }
            }
            LaunchedEffect(current, shared, cast.connected) {
                if (current != null && shared.isNotEmpty() && cast.connected) {
                    current.controller.add(shared, null, replace = true)
                    shared = emptyList()
                }
            }
            App(current, cast, actions, allowedTick)
        }
    }

    private fun askScreen() {
        screen.launch((getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).createScreenCaptureIntent())
    }

    override fun onDestroy() {
        unbindService(connection)
        super.onDestroy()
    }
}

interface Actions {
    fun pick(type: String)
    fun pickSubtitle()
    fun mirror()
    fun quit()
    fun allowLibrary(type: String)
}

fun libraryPermission(type: String): String = if (Build.VERSION.SDK_INT < 33) Manifest.permission.READ_EXTERNAL_STORAGE
    else when (type) { "photo" -> "android.permission.READ_MEDIA_IMAGES"; "audio" -> "android.permission.READ_MEDIA_AUDIO"
        else -> "android.permission.READ_MEDIA_VIDEO" }
