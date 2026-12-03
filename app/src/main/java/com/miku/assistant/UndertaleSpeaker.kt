package com.miku.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.sin

class UndertaleSpeaker(context: Context) {
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("ru", "RU")
                ttsReady = true
            }
        }
    }

    fun playBlip(volumePercent: Int) {
        if (volumePercent <= 0) return
        thread {
            try {
                val sampleRate = 16000
                val samplesCount = (sampleRate * 0.022).toInt()
                val buf = ShortArray(samplesCount)
                val amp = (volumePercent / 100.0) * 6000.0
                val freq = 780.0 + (Math.random() * 140.0)
                for (i in 0 until samplesCount) {
                    val env = 1.0 - (i.toDouble() / samplesCount)
                    buf[i] = (sin(2.0 * Math.PI * freq * i / sampleRate) * amp * env).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(samplesCount * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(buf, 0, samplesCount)
                track.play()
                Thread.sleep(30)
                track.release()
            } catch (_: Exception) {
            }
        }
    }

    fun speak(text: String) {
        if (ttsReady && text.isNotBlank()) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "miku_tts")
        }
    }

    fun stopSpeaking() {
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
    }
}
