package com.moderncast.common

import android.content.Context
import java.io.File
import java.net.URLEncoder

const val TV_PORT = 47810
const val FIND_PORT = 47811
const val MIRROR_PORT = 47812

fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

/** Saves the reason for a crash so it can be shown on the next start. */
object Crash {
    private var installed = false

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        installed = true
        val file = File(context.filesDir, "crash.txt")
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { file.writeText(error.stackTraceToString().take(1500)) }
            old?.uncaughtException(thread, error)
        }
    }

    fun read(context: Context): String = runCatching { File(context.filesDir, "crash.txt").readText() }.getOrDefault("")
    fun clear(context: Context) { File(context.filesDir, "crash.txt").delete() }
}
