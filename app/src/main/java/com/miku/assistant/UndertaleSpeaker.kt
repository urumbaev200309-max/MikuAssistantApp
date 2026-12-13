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
        VoiceEngine.init(context)
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("ru", "RU")
                ttsReady = true
            }
        }
    }

    /** Звук одной буквы при печати: голос Мику / свой голос; если не подходит — обычный писк. */
    fun playChar(ch: Char, volumePercent: Int) {
        if (!VoiceEngine.playChar(ch, volumePercent)) playBlip(volumePercent)
    }

    /** Короткая проверка голоса из настроек. */
    fun demo() {
        val txt = "Привет! Я Мику, рада тебя слышать!"
        if (VoiceEngine.mode == "http" || VoiceEngine.mode == "system") {
            speak(txt, "happy")
        } else {
            thread { for (ch in txt) { if (!ch.isWhitespace()) playChar(ch, 85); Thread.sleep(62) } }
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

    companion object {
        private val EMOTION_TAG_RE = Regex("\\[[a-zA-Zа-яА-ЯёЁ _-]{2,26}\\]\\s*")
        fun stripTags(text: String): String = EMOTION_TAG_RE.replace(text, "").trim()
        fun emotionTag(emotion: String): String = when (emotion.lowercase().trim()) {
            "happy" -> "[happy] "
            "love" -> "[soft] "
            "laugh" -> "[laughing] "
            "surprised" -> "[surprised] "
            "sad" -> "[sad] "
            "shy" -> "[embarrassed] "
            "wink" -> "[playful] "
            "angry" -> "[angry] "
            "think" -> "[calm] "
            else -> ""
        }
    }

    fun speak(text: String, emotion: String = "") {
        if (text.isBlank()) return
        val clean = stripTags(text)
        val trimmed = text.trimStart()
        val ttsText = if (trimmed.startsWith("[") || trimmed.startsWith("(")) text else emotionTag(emotion) + text
        if (VoiceEngine.speakHttp(ttsText) { speakSystem(clean) }) return
        speakSystem(clean)
    }

    private fun speakSystem(text: String) {
        val clean = stripTags(text)
        if (ttsReady && clean.isNotBlank()) {
            tts?.let { VoiceEngine.applySystem(it) }
            tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "miku_tts")
        }
    }

    fun stopSpeaking() {
        VoiceEngine.stop()
        tts?.stop()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
    }
}
