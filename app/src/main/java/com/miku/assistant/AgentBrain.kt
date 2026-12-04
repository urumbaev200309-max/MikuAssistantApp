package com.miku.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

data class AgentStep(
    val action: String,
    val elementId: Int = -1,
    val target: String = "",
    val text: String = "",
    val reply: String = "",
    val x: Int = -1,
    val y: Int = -1,
    val x2: Int = -1,
    val y2: Int = -1,
    val points: List<Pair<Int, Int>> = emptyList(),
    val strokes: List<List<Pair<Int, Int>>> = emptyList(),
    val requiresConfirm: Boolean = false
)

object AgentBrain {

    private fun tryOfflineCommand(userGoal: String): AgentStep? {
        val q = userGoal.trim().lowercase()
        val openPrefixes = listOf("открой ", "зайди в ", "запусти ", "открыть ", "open ")
        for (pref in openPrefixes) {
            if (q.startsWith(pref)) {
                val app = userGoal.trim().substring(pref.length).trim()
                if (app.isNotEmpty()) {
                    return AgentStep("open_app", target = app, reply = "Интернет сейчас не нужен — открываю $app!")
                }
            }
        }
        return when {
            q == "назад" || q == "выйди" -> AgentStep("back", reply = "Возвращаюсь назад!")
            q == "домой" || q == "на главный" -> AgentStep("home", reply = "Перехожу на главный экран!")
            q.contains("вниз") || q.contains("листай") -> AgentStep("scroll_down", reply = "Листаю вниз!")
            q.contains("вверх") -> AgentStep("scroll_up", reply = "Листаю вверх!")
            q.contains("включи фонарик") -> AgentStep("torch_on", reply = "Включаю фонарик!")
            q.contains("выключи фонарик") -> AgentStep("torch_off", reply = "Выключаю фонарик!")
            q.contains("скан") -> AgentStep("scan_phone", reply = "Сканирую телефон!")
            else -> null
        }
    }

    fun askCuriosity(prefs: PrefsManager, screenJson: String, screenB64: String?): String? {
        val key = prefs.apiKey.trim()
        if (key.isBlank()) return null
        val prompt = """
            ${prefs.personality}
            Ты сейчас видишь экран телефона (элементы: ${screenJson.take(1200)}).
            Скажи ОДНУ короткую, живую и любопытную фразу или вопрос (до 15 слов) о том, что происходит на экране. Без JSON, просто текст.
        """.trimIndent()
        return try {
            val res = callModel(prefs, prompt, screenB64, expectJson = false).trim()
            if (res.length in 5..140 && !res.contains("{")) res else null
        } catch (_: Exception) {
            null
        }
    }

    fun describeCameraView(prefs: PrefsManager, userQuestion: String, cameraB64: String): String {
        val key = prefs.apiKey.trim()
        if (key.isBlank()) return "Укажи API-ключ в настройках!"
        val prompt = """
            ${prefs.personality}
            Пользователь попросил посмотреть через камеру телефона. Запрос: "$userQuestion".
            Опиши живо, точно и дружелюбно по-русски, что ты видишь на фото с камеры (2-3 предложения, без JSON).
        """.trimIndent()
        return try {
            callModel(prefs, prompt, cameraB64, expectJson = false).trim().ifBlank { "Вижу что-то интересное, но чуть размыто!" }
        } catch (_: Exception) {
            "Ой, не смогла разглядеть снимок с камеры... Попробуй ещё раз!"
        }
    }

    fun decideNextStep(
        prefs: PrefsManager,
        userGoal: String,
        screenJson: String,
        screenB64: String?,
        screenW: Int,
        screenH: Int,
        stepHistory: List<String>,
        clipboardSnippet: String
    ): AgentStep {
        val key = prefs.apiKey.trim()
        if (key.isBlank()) {
            return AgentStep("done", reply = "Ой, ты ещё не вписал API-ключ в настройках! Загляни туда, и я всё смогу!")
        }

        val historyText = prefs.getHistory().takeLast(6).joinToString("\n") { "${it.first}: ${it.second}" }
        val modeNote = when (prefs.workMode) {
            "assistant" -> "Режим АССИСТЕНТ: отвечай на вопросы, анализируй экран, не нажимай кнопки без просьбы (ставь action=\"done\")."
            "companion" -> "Режим КОМПАНЬОН: просто поболтай с пользователем в reply, action=\"done\"."
            else -> "Режим АГЕНТ: ты управляешь телефоном, играешь, рисуешь и выбираешь инструменты."
        }

        val systemPrompt = """
            ${prefs.personality}
            $modeNote
            Разрешение экрана телефона: ${screenW}x${screenH}. Координаты x от 0 до $screenW, y от 0 до $screenH.
            Предпочтения пользователя: "${prefs.userNotes}"
            Недавний диалог:
            $historyText
            ОБЩАЯ ЦЕЛЬ ПОЛЬЗОВАТЕЛЯ: "$userGoal"
            Уже выполненные шаги: $stepHistory
            Буфер обмена: "${clipboardSnippet.take(160)}"
            Элементы интерфейса (JSON): $screenJson

            ПРАВИЛА ТОЧНОГО УПРАВЛЕНИЯ И ЛОГИКИ:
            1. На 960px скриншоте нарисована бирюзовая координатная сетка (x=..., y=...) и розовые рамки #1, #2... вокруг кнопок! Если нужная кнопка помечена номером, можешь указать "element_id": номер (и x,y). Для рисования/игр считывай точные координаты прямо по сетке!
            2. РИСОВАНИЕ: если просят нарисовать что-то:
               - Сначала выбери нужный инструмент (кисть, цвет, толщину) через action="click" по его координатам на панели!
               - Затем нарисуй аккуратный узнаваемый рисунок через action="draw" и массив "strokes": [[[x1,y1],[x2,y2],...], [[x3,y3],[x4,y4],...]] — каждый штрих отдельно (например: контур головы, левый глаз, правый глаз, улыбка, лучи/листья). Используй 6–12 точек на плавных кривых!
            3. ШАХМАТЫ И ИГРЫ: определи свою сторону по скриншоту, продумай лучший ход, проверь что клетка не занята своей фигурой. Нажимай на фигуру ("click") или перетаскивай ("swipe" x,y -> x2,y2).
            4. КАМЕРА: если пользователь просит "посмотри через камеру" / "что вокруг" — верни action="camera_look" (или "camera_front" для селфи-камеры).
            5. Если в цели 2+ задачи (напр. "открой X и нарисуй Y"), НЕ ставь "done", пока ВСЕ части не выполнены.
            6. НИКОГДА не нажимай и не открывай "Miku AI Помощник".
            7. При отправке сообщений или важных действиях ставь "requires_confirm": true.
            8. Ответь ТОЛЬКО валидным JSON-объектом:
            {"action": "open_app"|"click"|"type"|"swipe"|"draw"|"scroll_down"|"scroll_up"|"back"|"home"|"camera_look"|"camera_front"|"done", "target": "приложение или элемент", "x": 540, "y": 1200, "x2": 540, "y2": 800, "strokes": [[[300,600],[450,700],[600,600]]], "text": "текст", "reply": "живой ответ Мику", "element_id": -1, "requires_confirm": false}
        """.trimIndent()

        var lastEx: Exception? = null
        for (attempt in 1..2) {
            try {
                val rawText = callModel(prefs, systemPrompt, screenB64, expectJson = true)
                val clean = extractJsonObject(rawText)
                val cmd = JSONObject(clean)

                val pts = mutableListOf<Pair<Int, Int>>()
                val pArr = cmd.optJSONArray("points")
                if (pArr != null) {
                    for (i in 0 until pArr.length()) {
                        val pair = pArr.optJSONArray(i)
                        if (pair != null && pair.length() >= 2) {
                            pts.add(pair.optInt(0) to pair.optInt(1))
                        }
                    }
                }

                val strokesList = mutableListOf<List<Pair<Int, Int>>>()
                val sArr = cmd.optJSONArray("strokes")
                if (sArr != null) {
                    for (sIdx in 0 until sArr.length()) {
                        val singleStroke = sArr.optJSONArray(sIdx) ?: continue
                        val strokePts = mutableListOf<Pair<Int, Int>>()
                        for (i in 0 until singleStroke.length()) {
                            val pair = singleStroke.optJSONArray(i)
                            if (pair != null && pair.length() >= 2) {
                                strokePts.add(pair.optInt(0) to pair.optInt(1))
                            }
                        }
                        if (strokePts.size >= 2) strokesList.add(strokePts)
                    }
                }

                return AgentStep(
                    action = cmd.optString("action", "done"),
                    elementId = cmd.optInt("element_id", -1),
                    target = cmd.optString("target", ""),
                    text = cmd.optString("text", ""),
                    reply = cmd.optString("reply", "Готово!"),
                    x = cmd.optInt("x", -1),
                    y = cmd.optInt("y", -1),
                    x2 = cmd.optInt("x2", -1),
                    y2 = cmd.optInt("y2", -1),
                    points = pts,
                    strokes = strokesList,
                    requiresConfirm = cmd.optBoolean("requires_confirm", false)
                )
            } catch (e: Exception) {
                lastEx = e
                val msg = e.message.orEmpty()
                if (attempt == 1 && (msg.contains("503") || msg.contains("429"))) {
                    Thread.sleep(1100)
                    continue
                }
                break
            }
        }

        if (lastEx is UnknownHostException || lastEx is ConnectException) {
            tryOfflineCommand(userGoal)?.let { return it }
            return AgentStep("done", reply = "Упс, похоже, нет интернета! Но я всё равно могу открыть нужное приложение по команде «открой ...»!")
        }
        if (lastEx is SocketTimeoutException) {
            tryOfflineCommand(userGoal)?.let { return it }
            return AgentStep("done", reply = "Ой, я задумалась слишком глубоко и сеть не успела ответить... Повтори, пожалуйста!")
        }
        val errMsg = lastEx?.message.orEmpty()
        if (errMsg.contains("503") || errMsg.contains("429")) {
            return AgentStep("done", reply = "Серверы сейчас перегружены желающими! Давай попробуем ещё раз через пару секунд!")
        }
        return AgentStep("done", reply = "Ой-ой, что-то не получилось распознать... Скажи мне ещё разок!")
    }

    private fun callModel(prefs: PrefsManager, prompt: String, screenB64: String?, expectJson: Boolean): String {
        val key = prefs.apiKey.trim()
        return when (prefs.provider) {
            "groq" -> callOpenAiCompatible("https://api.groq.com/openai/v1/chat/completions", key, prefs.modelName.ifBlank { "meta-llama/llama-4-scout-17b-16e-instruct" }, prompt, screenB64)
            "openrouter" -> callOpenAiCompatible("https://openrouter.ai/api/v1/chat/completions", key, prefs.modelName.ifBlank { "openrouter/free" }, prompt, screenB64)
            "openai" -> callOpenAiCompatible(prefs.customUrl, key, prefs.modelName.ifBlank { "gpt-4o-mini" }, prompt, screenB64)
            else -> callGemini(key, prefs.modelName.ifBlank { "gemini-3.5-flash-lite" }, prompt, screenB64, expectJson)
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

    private fun callGemini(apiKey: String, model: String, prompt: String, screenB64: String?, expectJson: Boolean): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (!screenB64.isNullOrBlank()) {
            parts.put(JSONObject().put("inlineData", JSONObject().apply {
                put("mimeType", "image/jpeg")
                put("data", screenB64)
            }))
        }
        val body = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("parts", parts)))
            if (expectJson) {
                put("generationConfig", JSONObject().apply {
                    put("responseMimeType", "application/json")
                })
            }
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

    private fun callOpenAiCompatible(url: String, apiKey: String, model: String, prompt: String, screenB64: String?): String {
        val content: Any = if (!screenB64.isNullOrBlank()) {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", prompt))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$screenB64")))
        } else {
            prompt
        }
        val body = JSONObject().apply {
            put("model", model)
            put("messages", JSONArray().put(
                JSONObject().put("role", "user").put("content", content)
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
