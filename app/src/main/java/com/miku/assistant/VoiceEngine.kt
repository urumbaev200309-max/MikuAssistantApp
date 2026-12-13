package com.miku.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.speech.tts.TextToSpeech
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Голос Мику. Режимы:
 *  builtin — встроенная вокалоид-озвучка по слогам/буквам + лёгкий высокий системный TTS;
 *  samples — свои звуки из голосового пака (по буквам/классам, питч меняется по тексту);
 *  system  — системный TTS со своими параметрами (высота, скорость, язык, имя голоса);
 *  http    — внешний TTS по API (включая Fish Audio, ElevenLabs, OpenAI TTS и др.);
 *  fish    — упрощённый конфиг специально для Fish Audio (достаточно api_key и voice_id).
 */
object VoiceEngine {
    @Volatile var name: String? = null
    @Volatile var mode: String = "builtin"
    @Volatile var lastError: String = ""
    private var sp: SoundPool? = null
    private var ctx: Context? = null
    private val builtin = HashMap<String, Int>()
    private val samples = HashMap<String, Int>()
    private var http: JSONObject? = null
    private var sysPitch = 1.0f; private var sysRate = 1.0f; private var sysLang = "ru-RU"; private var sysVoice = ""
    private var basePitch = 1.0f; private var variation = 0.15f
    @Volatile private var conn: HttpURLConnection? = null
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var cancelled = false
    private var tick = 0

    // Пентатоника вокалоида (C5 major / A minor) — звучит мелодично, а не как случайный писк
    private val VOCALOID_SCALE = floatArrayOf(0.944f, 1.000f, 1.059f, 1.122f, 1.189f, 1.260f, 1.335f)

    private fun file(c: Context) = File(c.filesDir, "custom_voice.json")
    private fun dir(c: Context) = File(c.filesDir, "voice_samples")

    fun init(c: Context) {
        if (sp != null) return
        ctx = c.applicationContext
        sp = SoundPool.Builder().setMaxStreams(8).setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
        for (k in listOf("a", "e", "i", "o", "u", "son", "hiss", "pop")) {
            val id = c.resources.getIdentifier("mv_$k", "raw", c.packageName)
            if (id != 0) builtin[k] = sp!!.load(c, id, 1)
        }
        try { if (file(c).exists()) apply(c, file(c).readText()) } catch (_: Exception) { clearPack() }
    }

    val active: Boolean get() = mode != "builtin"

    // ---------- пак ----------
    /** null — успех, иначе текст ошибки. */
    fun install(c: Context, json: String): String? {
        if (json.length > 8_000_000) return "Файл слишком большой (максимум ~8 МБ)."
        return try { apply(c, json); file(c).writeText(json); lastError = ""; null }
        catch (e: IllegalArgumentException) { clearPack(); file(c).delete(); e.message ?: "Неверный формат голоса." }
        catch (e: Exception) { clearPack(); file(c).delete(); "Не удалось прочитать файл: ${e.message?.take(80)}" }
    }

    /** Один аудиофайл → голос-«писк» (его тембр, высота меняется по буквам). */
    fun installFromAudio(c: Context, bytes: ByteArray, title: String): String? {
        if (bytes.size > 1_500_000) return "Звук слишком длинный: нужен короткий файл (до ~1,5 МБ, лучше 0,1–0,5 секунды)."
        val j = JSONObject().put("format", "miku-voice").put("version", 1).put("name", title.take(40)).put("mode", "samples")
            .put("samples", JSONObject().put("default", Base64.encodeToString(bytes, Base64.NO_WRAP))).put("variation", 0.16)
        return install(c, j.toString())
    }

    fun reset(c: Context) { file(c).delete(); clearPack() }

    private fun clearPack() {
        samples.values.forEach { sp?.unload(it) }; samples.clear()
        ctx?.let { dir(it).deleteRecursively() }
        mode = "builtin"; name = null; http = null; lastError = ""
        sysPitch = 1f; sysRate = 1f; sysVoice = ""; sysLang = "ru-RU"; basePitch = 1f; variation = 0.15f
    }

    private fun apply(c: Context, json: String) {
        val j = try { JSONObject(json) } catch (_: Exception) { throw IllegalArgumentException("Это не JSON-файл.") }
        if (j.optString("format") != "miku-voice") throw IllegalArgumentException("Нет поля \"format\": \"miku-voice\".")
        val rawMode = j.optString("mode", "system").lowercase()
        if (rawMode !in listOf("samples", "http", "system", "fish")) throw IllegalArgumentException("mode должен быть fish, http, samples или system.")
        clearPack()
        var m = rawMode
        var newHttp: JSONObject? = null
        if (rawMode == "fish") {
            val apiKey = j.optString("api_key").ifBlank { j.optJSONObject("fish")?.optString("api_key").orEmpty() }.trim()
            val voiceId = j.optString("voice_id").ifBlank { j.optString("reference_id") }.ifBlank { j.optJSONObject("fish")?.optString("reference_id").orEmpty() }.trim()
            val fishModel = j.optString("fish_model").ifBlank { j.optJSONObject("fish")?.optString("model").orEmpty() }.ifBlank { "s1" }
            if (apiKey.isBlank() || voiceId.isBlank()) throw IllegalArgumentException("Для Fish Audio нужны поля \"api_key\" и \"voice_id\" (или \"reference_id\").")
            newHttp = JSONObject()
                .put("url", "https://api.fish.audio/v1/tts")
                .put("method", "POST")
                .put("headers", JSONObject().put("Authorization", "Bearer $apiKey").put("model", fishModel))
                .put("body", JSONObject().put("text", "{text}").put("reference_id", voiceId).put("format", "mp3"))
                .put("response", "audio")
                .put("format", "mp3")
            m = "http"
        } else if (rawMode == "samples") {
            val s = j.optJSONObject("samples") ?: throw IllegalArgumentException("Нет блока \"samples\".")
            if (s.length() == 0 || s.length() > 60) throw IllegalArgumentException("Нужно от 1 до 60 звуков.")
            dir(c).mkdirs()
            var total = 0
            for (key in s.keys()) {
                val bytes = try { Base64.decode(s.getString(key).substringAfter("base64,"), Base64.DEFAULT) } catch (_: Exception) { throw IllegalArgumentException("Звук «$key»: плохой base64.") }
                total += bytes.size
                if (bytes.size > 1_500_000 || total > 6_000_000) throw IllegalArgumentException("Звуки слишком большие (до 1,5 МБ каждый, до 6 МБ всего).")
                val ext = if (bytes.size > 4 && bytes[0] == 'R'.code.toByte()) "wav" else if (bytes.size > 4 && bytes[0] == 'O'.code.toByte()) "ogg" else "mp3"
                val f = File(dir(c), "s${samples.size}.$ext"); f.writeBytes(bytes)
                samples[key.lowercase()] = sp!!.load(f.absolutePath, 1)
            }
        } else if (rawMode == "http") {
            val h = j.optJSONObject("http") ?: throw IllegalArgumentException("Нет блока \"http\".")
            val u = h.optString("url")
            if (!urlAllowed(u)) throw IllegalArgumentException("URL должен начинаться с https:// (http:// разрешён только для localhost и домашней сети).")
            newHttp = h
        }
        j.optJSONObject("system")?.let {
            sysPitch = it.optDouble("pitch", 1.0).toFloat().coerceIn(0.3f, 2f); sysRate = it.optDouble("rate", 1.0).toFloat().coerceIn(0.3f, 2.5f)
            sysLang = it.optString("language", "ru-RU"); sysVoice = it.optString("voice", "")
        }
        basePitch = j.optDouble("base_pitch", 1.0).toFloat().coerceIn(0.4f, 2.5f); variation = j.optDouble("variation", 0.15).toFloat().coerceIn(0f, 0.6f)
        http = newHttp; mode = m; name = j.optString("name", if (rawMode == "fish") "Fish Audio" else "Мой голос").take(40)
    }

    private fun urlAllowed(u: String): Boolean {
        if (u.startsWith("https://")) return true
        val host = u.removePrefix("http://").substringBefore("/").substringBefore(":")
        return u.startsWith("http://") && (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2" || host.startsWith("192.168.") || host.startsWith("10."))
    }

    // ---------- «голос» по буквам при печати ----------
    private fun classOf(ch: Char): String? = when (val c = ch.lowercaseChar()) {
        'а', 'я', 'a' -> "a"
        'е', 'э', 'ё', 'e' -> "e"
        'и', 'ы', 'й', 'i', 'y' -> "i"
        'о', 'o' -> "o"
        'у', 'ю', 'u' -> "u"
        'м', 'н', 'л', 'р', 'в', 'm', 'n', 'l', 'r', 'w', 'j' -> "son"
        'с', 'ш', 'щ', 'ж', 'з', 'ч', 'х', 'ц', 'ф', 's', 'z', 'f', 'h', 'c' -> "hiss"
        'п', 'т', 'к', 'б', 'д', 'г', 'p', 't', 'k', 'b', 'd', 'g', 'q', 'x' -> "pop"
        else -> if (c.isLetterOrDigit()) "e" else null
    }

    /** true — звук обработан движком; false — использовать обычный писк. */
    fun playChar(ch: Char, volumePercent: Int): Boolean {
        val pool = sp ?: return false
        if (mode == "http" || mode == "system" || volumePercent <= 0) return false
        val cls = classOf(ch) ?: return true
        val vowel = cls.length == 1
        tick++
        if (!vowel && tick % 2 == 0) return true      // согласные — через одну, чтобы звучало мягко
        val vol = (volumePercent / 100f).coerceIn(0f, 1f) * (if (vowel) 0.9f else 0.45f)
        val code = ch.lowercaseChar().code
        val rate: Float
        val id: Int?
        if (mode == "samples") {
            id = samples[ch.lowercaseChar().toString()] ?: samples[cls] ?: samples[if (vowel) "vowel" else "consonant"] ?: samples["default"] ?: return true
            rate = basePitch * (1f - variation + ((code * 7) % 11) / 10f * variation * 2f)
        } else {
            id = builtin[cls] ?: return false
            rate = VOCALOID_SCALE[(tick + code) % VOCALOID_SCALE.size]
        }
        pool.play(id, vol, vol, 1, 0, rate.coerceIn(0.5f, 2f))
        return true
    }

    // ---------- системный TTS ----------
    fun applySystem(t: TextToSpeech) {
        try {
            if (mode == "builtin") { t.setPitch(1.42f); t.setSpeechRate(1.10f); t.language = Locale("ru", "RU"); return }
            t.setPitch(sysPitch); t.setSpeechRate(sysRate)
            t.language = Locale.forLanguageTag(sysLang)
            if (sysVoice.isNotBlank()) t.voices?.firstOrNull { it.name.equals(sysVoice, true) }?.let { t.voice = it }
        } catch (_: Exception) {}
    }

    // ---------- внешний TTS (http / Fish Audio) ----------
    /** true — запрос взят в работу движком (при ошибке вызовется fallback). */
    fun speakHttp(text: String, fallback: () -> Unit): Boolean {
        val h = http ?: return false
        if (mode != "http") return false
        val c = ctx ?: return false
        cancelled = false
        lastError = ""
        thread {
            try {
                val esc = JSONObject.quote(text).let { it.substring(1, it.length - 1) }
                val form = h.optString("body_type") == "form"
                val body = (h.opt("body")?.toString() ?: "").replace("{text}", if (form) URLEncoder.encode(text, "UTF-8") else esc)
                val cn = (URL(h.getString("url").replace("{text}", URLEncoder.encode(text, "UTF-8"))).openConnection() as HttpURLConnection)
                conn = cn
                cn.connectTimeout = 15000; cn.readTimeout = 30000
                cn.requestMethod = h.optString("method", "POST").uppercase()
                cn.setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json")
                h.optJSONObject("headers")?.let { hd -> for (k in hd.keys()) cn.setRequestProperty(k, hd.getString(k)) }
                if (cn.requestMethod != "GET" && body.isNotEmpty()) { cn.doOutput = true; cn.outputStream.use { it.write(body.toByteArray()) } }
                if (cn.responseCode !in 200..299) {
                    val errTxt = cn.errorStream?.bufferedReader()?.readText().orEmpty().take(120)
                    throw RuntimeException("HTTP ${cn.responseCode}: $errTxt")
                }
                var bytes = cn.inputStream.use { it.readBytes() }
                if (bytes.size > 8_000_000) throw RuntimeException("слишком большой ответ")
                if (h.optString("response") == "json_base64") {
                    var o: Any? = JSONObject(String(bytes))
                    for (p in h.optString("json_path", "audio").split(".")) o = (o as? JSONObject)?.opt(p)
                    bytes = Base64.decode(o.toString(), Base64.DEFAULT)
                }
                if (cancelled) return@thread
                val f = File(c.cacheDir, "voice_tts." + h.optString("format", "mp3")); f.writeBytes(bytes)
                val mp = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    setDataSource(f.absolutePath)
                    prepare()
                }
                player = mp
                if (cancelled) { mp.release(); return@thread }
                mp.setOnCompletionListener { it.release(); if (player === it) player = null }
                mp.start()
            } catch (e: Exception) {
                lastError = e.message.orEmpty().take(120)
                if (!cancelled) fallback()
            } finally { conn = null }
        }
        return true
    }

    fun stop() {
        cancelled = true
        val cn = conn; if (cn != null) thread { try { cn.disconnect() } catch (_: Exception) {} }
        try { player?.stop(); player?.release() } catch (_: Exception) {}
        player = null
    }

    const val TEMPLATE = """{
 "format": "miku-voice",
 "version": 1,
 "name": "Fish Audio Miku",
 "mode": "fish",
 "api_key": "ВСТАВЬ_КЛЮЧ_FISH_AUDIO",
 "voice_id": "ВСТАВЬ_ID_МОДЕЛИ_С_FISH_AUDIO",
 "fish_model": "s1"
}"""

    const val AI_PROMPT = """Сгенерируй ОДИН готовый валидный JSON-файл голоса формата "miku-voice" для Android-приложения Miku AI Помощник (без пояснений, без комментариев и без ```markdown```).

Выбери подходящий режим под запрос пользователя:

1) Если пользователь хочет Fish Audio (самый живой нейросетевой голос):
{
  "format": "miku-voice",
  "version": 1,
  "name": "Fish Audio Miku",
  "mode": "fish",
  "api_key": "СЮДА_КЛЮЧ_FISH_AUDIO",
  "voice_id": "СЮДА_REFERENCE_ID_ГОЛОСА",
  "fish_model": "s1"
}

2) Если нужен другой внешний TTS API (OpenAI TTS, ElevenLabs, локальный сервер):
{
  "format": "miku-voice",
  "version": 1,
  "name": "Название",
  "mode": "http",
  "http": {
    "url": "https://api.example.com/v1/audio/speech",
    "method": "POST",
    "headers": {"Authorization": "Bearer КЛЮЧ"},
    "body": {"model": "tts-1", "voice": "nova", "input": "{text}"},
    "response": "audio",
    "format": "mp3"
  }
}

3) Если нужен офлайн системный голос Android (настрой высоту и скорость как у аниме/вокалоида):
{
  "format": "miku-voice",
  "version": 1,
  "name": "Вокалоид",
  "mode": "system",
  "system": {"pitch": 1.45, "rate": 1.12, "language": "ru-RU", "voice": ""}
}

Пожелания пользователя по голосу: <ОПИШИ ЖЕЛАЕМЫЙ ГОЛОС ИЛИ ВСТАВЬ КЛЮЧ/ID FISH AUDIO>."""
}
