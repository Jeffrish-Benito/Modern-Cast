package com.moderncast.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.moderncast.common.Crash

/** Keeps casting alive with the phone screen off. */
class CastService : Service() {
    inner class Local : Binder() { val service get() = this@CastService }

    lateinit var controller: CastController
        private set
    private lateinit var wake: PowerManager.WakeLock
    private lateinit var wifi: WifiManager.WifiLock
    private val main = Handler(Looper.getMainLooper())
    private var cast: ScreenCast? = null

    override fun onBind(intent: Intent?): IBinder = Local()
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "toggle" -> controller.command(if (controller.snapshot().state == "playing") "/pause" else "/resume")
            "next" -> controller.play(controller.snapshot().index + 1)
            "close" -> {
                stopMirror()
                stopForeground(true)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun action(name: String, icon: Int, label: String): Notification.Action {
        val pending = PendingIntent.getService(this, name.hashCode(), Intent(this, CastService::class.java).setAction(name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        @Suppress("DEPRECATION")
        return Notification.Action.Builder(icon, label, pending).build()
    }

    override fun onCreate() {
        super.onCreate()
        Crash.install(this)
        wake = (getSystemService(POWER_SERVICE) as PowerManager).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "moderncast:serve")
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "moderncast:wifi")
        controller = CastController(this, ::hold)
        front(false)
    }

    override fun onDestroy() {
        stopMirror()
        controller.close()
        hold(false)
        super.onDestroy()
    }

    @Synchronized
    private fun hold(on: Boolean) {
        if (on && !wake.isHeld) { wake.acquire(); wifi.acquire() }
        if (!on && wake.isHeld) { wake.release(); if (wifi.isHeld) wifi.release() }
    }

    private fun front(sharing: Boolean) {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("cast", "Casting", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "cast")
        } else @Suppress("DEPRECATION") Notification.Builder(this)
        val notification = builder.setSmallIcon(R.drawable.ic_fg).setContentTitle("Modern Cast")
            .setContentText(if (sharing) "Sharing your screen" else "Ready to cast")
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .addAction(action("toggle", android.R.drawable.ic_media_play, "Play / pause"))
            .addAction(action("next", android.R.drawable.ic_media_next, "Next"))
            .addAction(action("close", android.R.drawable.ic_menu_close_clear_cancel, "Close"))
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (sharing) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            startForeground(1, notification, type)
        } else startForeground(1, notification)
    }

    fun startMirror(result: Int, data: Intent, withSound: Boolean) {
        stopMirror()
        try {
            front(true)
            val projection = (getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager)
                .getMediaProjection(result, data) ?: return
            val prefs = getSharedPreferences("s", MODE_PRIVATE)
            lateinit var mine: ScreenCast
            mine = ScreenCast(this, projection, prefs.getString("ip", "").orEmpty(), prefs.getString("pin", "").orEmpty(),
                if (withSound && Build.VERSION.SDK_INT >= 29) screenSound(projection) else null, done = { error ->
                main.post {
                    if (cast === mine) {
                        finishMirror()
                        if (error.isNotEmpty()) controller.report(error)
                    }
                }
            }, quality = prefs.getInt("quality", 1))
            cast = mine
            controller.mirroring = true
            hold(true)
            mine.start()
        } catch (e: RuntimeException) {
            finishMirror()
            controller.report("Screen sharing was not allowed")
        }
    }

    fun stopMirror() {
        cast?.end()
        finishMirror()
    }

    private fun finishMirror() {
        if (cast == null) return
        cast = null
        controller.mirroring = false
        front(false)
    }
}
