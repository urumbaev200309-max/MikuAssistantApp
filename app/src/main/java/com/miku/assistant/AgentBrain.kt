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
    val reply: String = ""
)

object AgentBrain {

    fun decideNextStep(apiKey: String, userGoal: String, screenJson: String): AgentStep {
        if (apiKey.isBlank()) {
            return AgentStep("done", reply = "Укажите Gemini API-ключ в приложении.")
        }
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
        val prompt = """
            Ты — ИИ-агент управления Android-телефоном.
            Цель пользователя: "$userGoal"
            Элементы текущего экрана (JSON): $screenJson

            Верни ТОЛЬКО один JSON-объект без markdown-блоков:
            {"action": "click"|"type"|"back"|"home"|"done", "target": "текст элемента", "text": "текст для ввода", "reply": "короткий статус"}
        """.trimIndent()

        val body = JSONObject().apply {
            put("contents", JSONArray().put(
                JSONObject().put("parts", JSONArray().put(
                    JSONObject().put("text", prompt)
                ))
            ))
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            doOutput = true
            connectTimeout = 12000
            readTimeout = 15000
        }

        OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
        val responseText = conn.inputStream.bufferedReader().readText()
        val root = JSONObject(responseText)
        val rawText = root.getJSONArray("candidates")
            .getJSONObject(0)
            .getJSONObject("content")
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val cmd = JSONObject(rawText)
        return AgentStep(
            action = cmd.optString("action", "done"),
            target = cmd.optString("target", ""),
            text = cmd.optString("text", ""),
            reply = cmd.optString("reply", "Готово")
        )
    }
}
