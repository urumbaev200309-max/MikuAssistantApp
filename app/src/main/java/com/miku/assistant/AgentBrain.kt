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
            ОБЩАЯ ЦЕЛЬ ПОЛЬЗОВАТЕЛЯ: "$userGoal"
            Уже выполненные шаги: $stepHistory
            Буфер обмена: "${clipboardSnippet.take(160)}"
            Элементы текущего экрана (JSON с координатами x, y): $screenJson

            СТРОГИЕ ПРАВИЛА:
            1. Если в цели 2 и более задач (например: "открой X и напиши Y"), НЕ ставь action="done", пока ВСЕ части цели не будут полностью выполнены!
            2. Для "click" и "type" указывай точные "x" и "y" из JSON (и "target"). Если нужного элемента нет на экране, используй "scroll_down" или "open_app".
            3. НИКОГДА не нажимай и не открывай само приложение "Miku AI Помощник".
            4. Если действие отправляет сообщение, удаляет или оплачивает — ставь "requires_confirm": true.
            5. Верни ТОЛЬКО валидный JSON-объект:
            {"action": "open_app"|"click"|"type"|"scroll_down"|"scroll_up"|"back"|"home"|"done", "target": "приложение или элемент", "x": 540, "y": 1200, "text": "текст ввода", "reply": "короткий понятный статус на русском", "requires_confirm": false}
        """.trimIndent()

        val rawText = when (prefs.provider) {
            "openrouter" -> callOpenAiCompatible("https://openrouter.ai/api/v1/chat/completions", key, prefs.modelName.ifBlank { "google/gemini-3.5-flash-lite" }, systemPrompt)
            "openai" -> callOpenAiCompatible(prefs.customUrl, key, prefs.modelName.ifBlank { "gpt-4o-mini" }, systemPrompt)
            else -> callGemini(key, prefs.modelName.ifBlank { "gemini-3.5-flash-lite" }, systemPrompt)
        }

        val clean = extractJsonObject(rawText)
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
            // Never leak raw JSON/code to user speech bubble
            val safeText = rawText.replace(Regex("\\{.*\\}", RegexOption.DOT_MATCHES_ALL), "").trim()
            AgentStep("done", reply = safeText.ifBlank { "Не удалось распознать шаг, попробуйте уточнить команду." }.take(180))
        }
    }

    private fun extractJsonObject(raw: String): String {
        val trimmed = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        return if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
    }

    private fun callGemini(apiKey: String, model: String, prompt: String): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val body = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(
                    JSONObject().put("text", prompt)
                ))
            ))
            put("generationConfig", JSONObject().apply {
                put("responseMimeType", "application/json")
            })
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
