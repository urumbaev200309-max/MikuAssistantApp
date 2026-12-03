package com.miku.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class AgentStep(
    val action: String,
    val target: String = "",
    val text: String = "",
    val reply: String = "",
    val x: Int = -1,
    val y: Int = -1,
    val requiresConfirm: Boolean = false
)

object AgentBrain {

    fun decideNextStep(
        prefs: PrefsManager,
        userGoal: String,
        screenJson: String,
        stepHistory: List<String>,
        clipboardSnippet: String
    ): AgentStep {
        val key = prefs.apiKey.trim()
        if (key.isBlank()) {
            return AgentStep("done", reply = "Укажите API-ключ в настройках приложения!")
        }

        val historyText = prefs.getHistory().takeLast(6).joinToString("\n") { "${it.first}: ${it.second}" }
        val modeNote = when (prefs.workMode) {
            "assistant" -> "Режим АССИСТЕНТ: отвечай на вопросы, анализируй экран, не выполняй клики без явной просьбы (используй action=\"done\" и напиши ответ в reply)."
            "companion" -> "Режим КОМПАНЬОН: общайся кратко и мило в reply, action=\"done\"."
            else -> "Режим АГЕНТ: можешь управлять телефоном пошагово."
        }

        val systemPrompt = """
            ${prefs.personality}
            $modeNote
            Предпочтения пользователя: "${prefs.userNotes}"
            Недавний диалог:
            $historyText
            Текущий запрос: "$userGoal"
            Уже сделанные шаги: $stepHistory
            Буфер обмена: "${clipboardSnippet.take(180)}"
            Элементы экрана (JSON с координатами x, y): $screenJson

            Правила:
            1. Для "click" и "type" ВСЕГДА указывай точные координаты "x" и "y" нужного элемента из JSON (и "target" с текстом/id).
            2. Проверяй прошлые шаги: если действие не сработало, попробуй scroll_down, back или open_app.
            3. Если действие отправляет сообщение, удаляет или оплачивает — ставь "requires_confirm": true.
            4. Ответь ТОЛЬКО одним JSON-объектом без markdown:
            {"action": "open_app"|"click"|"type"|"scroll_down"|"scroll_up"|"back"|"home"|"done", "target": "приложение или элемент", "x": 540, "y": 1200, "text": "текст ввода", "reply": "ответ пользователю", "requires_confirm": false}
        """.trimIndent()

        val rawText = when (prefs.provider) {
            "openrouter" -> callOpenAiCompatible("https://openrouter.ai/api/v1/chat/completions", key, prefs.modelName.ifBlank { "google/gemini-3.5-flash-lite" }, systemPrompt)
            "openai" -> callOpenAiCompatible(prefs.customUrl, key, prefs.modelName.ifBlank { "gpt-4o-mini" }, systemPrompt)
            else -> callGemini(key, prefs.modelName.ifBlank { "gemini-3.5-flash-lite" }, systemPrompt)
        }

        val clean = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        return try {
            val cmd = JSONObject(clean)
            AgentStep(
                action = cmd.optString("action", "done"),
                target = cmd.optString("target", ""),
                text = cmd.optString("text", ""),
                reply = cmd.optString("reply", "Готово!"),
                x = cmd.optInt("x", -1),
                y = cmd.optInt("y", -1),
                requiresConfirm = cmd.optBoolean("requires_confirm", false)
            )
        } catch (_: Exception) {
            AgentStep("done", reply = clean.take(220))
        }
    }

    private fun callGemini(apiKey: String, model: String, prompt: String): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val body = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(
                    JSONObject().put("text", prompt)
                ))
            ))
        }
        val res = postJson(url, body.toString(), emptyMap())
        val root = JSONObject(res)
        return root.getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
    }

    private fun callOpenAiCompatible(url: String, apiKey: String, model: String, prompt: String): String {
        val body = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", prompt)
            ))
        }
        val res = postJson(url, body.toString(), mapOf("Authorization" to "Bearer $apiKey"))
        val root = JSONObject(res)
        return root.getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
    }

    private fun postJson(urlStr: String, jsonBody: String, headers: Map<String, String>): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            doOutput = true
            connectTimeout = 15000
            readTimeout = 35000
        }
        OutputStreamWriter(conn.outputStream).use { it.write(jsonBody) }
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = stream.bufferedReader().readText()
        if (conn.responseCode !in 200..299) {
            throw RuntimeException("HTTP ${conn.responseCode}: ${text.take(120)}")
        }
        return text
    }
}
