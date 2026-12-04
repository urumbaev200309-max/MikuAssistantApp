package com.miku.assistant

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import kotlin.concurrent.thread
import kotlin.math.sqrt

class InternalAudioService : Service() {

    companion object {
        @Volatile var isListening = false
        @Volatile var currentLevel = 0f
    }

    private var projection: MediaProjection? = null
    private var recorder: AudioRecord? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotif()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            stopSelf()
            return START_NOT_STICKY
        }
        val code = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (code != Activity.RESULT_OK || data == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(code, data)
        val proj = projection ?: run { stopSelf(); return START_NOT_STICKY }

        val config = AudioPlaybackCaptureConfiguration.Builder(proj)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .build()

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(16000)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()

        val bufSize = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(2048)
        recorder = AudioRecord.Builder()
            .setAudioFormat(format)
            .setBufferSizeInBytes(bufSize)
            .setAudioPlaybackCaptureConfig(config)
            .build()

        isListening = true
        recorder?.startRecording()

        thread {
            val buf = ShortArray(1024)
            while (isListening) {
                val read = recorder?.read(buf, 0, buf.size) ?: -1
                if (read > 0) {
                    var sum = 0.0
                    for (i in 0 until read) {
                        sum += buf[i].toDouble() * buf[i].toDouble()
                    }
                    val rms = sqrt(sum / read).toFloat()
                    currentLevel = (rms / 6000f).coerceIn(0f, 1f)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotif() {
        val chId = "miku_internal_audio"
        val mgr = getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(NotificationChannel(chId, "Звук телефона Мику", NotificationManager.IMPORTANCE_LOW))
        val notif = Notification.Builder(this, chId)
            .setContentTitle("Мику слушает звук внутри телефона")
            .setSmallIcon(R.mipmap.ic_launcher)
            .build()
        startForeground(102, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        isListening = false
        currentLevel = 0f
        try { recorder?.stop() } catch (_: Exception) {}
        try { recorder?.release() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
