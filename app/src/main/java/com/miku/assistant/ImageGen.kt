package com.miku.assistant

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object ImageGen {
    @Volatile var lastError = ""
    private val MODELS = listOf("gemini-2.5-flash-image", "gemini-3.1-flash-image", "gemini-3.1-flash-lite-image")
    private const val STYLE = "Anime style illustration, clean dark lineart, flat cel shading with 3-4 tones per color, vivid colors, plain white background, subject centered, no text, no watermark. "

    fun generate(key: String, prompt: String): Bitmap? {
        for (m in MODELS) {
            try {
                val body = JSONObject()
                    .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", STYLE + prompt)))))
                    .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("TEXT").put("IMAGE")))
                val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true; connectTimeout = 15000; readTimeout = 90000
                    setRequestProperty("Content-Type", "application/json"); setRequestProperty("x-goog-api-key", key)
                }
                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                val text = (if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
                if (conn.responseCode !in 200..299) { lastError = "$m: HTTP ${conn.responseCode} ${text.take(110)}"; continue }
                val parts = JSONObject(text).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    val d = (p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data"))?.optString("data").orEmpty()
                    if (d.isNotBlank()) { val b = Base64.decode(d, Base64.DEFAULT); BitmapFactory.decodeByteArray(b, 0, b.size)?.let { return it } }
                }
                lastError = "$m: нет картинки в ответе"
            } catch (e: Exception) { lastError = "$m: ${e.message.orEmpty().take(110)}" }
        }
        return null
    }
}
