package com.moderncast.remote

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import androidx.annotation.RequiresApi

/** Android 10+ lets the sound of apps that allow it be captured. */
@RequiresApi(29)
@SuppressLint("MissingPermission")
fun screenSound(projection: MediaProjection): (() -> Boolean, (ByteArray, Int) -> Unit) -> Unit = { running, send ->
    val capture = AudioPlaybackCaptureConfiguration.Builder(projection)
        .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
        .addMatchingUsage(AudioAttributes.USAGE_GAME)
        .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
        .build()
    val record = AudioRecord.Builder()
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
        .setBufferSizeInBytes(32 * 1024)
        .setAudioPlaybackCaptureConfig(capture)
        .build()
    try {
        record.startRecording()
        val buffer = ByteArray(4096)
        while (running()) {
            val n = record.read(buffer, 0, buffer.size)
            if (n <= 0) break
            send(buffer, n)
        }
    } finally {
        record.release()
    }
}
