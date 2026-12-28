package com.miku.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

data class TouchStep(val t: String, val x: Int = 0, val y: Int = 0, val x2: Int = 0, val y2: Int = 0, val ms: Long = 0L, val fingers: List<List<Int>> = emptyList(), val name: String = "", val dir: String = "")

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
    val requiresConfirm: Boolean = false,
    val amount: Int = 0,
    val emotion: String = "",
    val remember: String = "",
    val steps: List<TouchStep> = emptyList(),
    val realtime: Boolean = false,
    val canvas: List<Int> = emptyList(),
    val shapesJson: String = "",
    val normalized: Boolean = false,
    val tone: String = "neutral",
    val risk: String = "normal",
    val lesson: String = "",
    val setupJson: String = "",
    val layersJson: String = ""
)

object AgentBrain {
    @Volatile private var activeConn: HttpURLConnection? = null
    /** Мгновенно обрывает идущий запрос к нейросети (кнопка «Стоп»). */
    fun cancelCurrent() { val c = activeConn; if (c != null) Thread { try { c.disconnect() } catch (_: Exception) {} }.start() }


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
            q.contains("уведомлен") -> AgentStep("read_notifications", reply = "Смотрю уведомления!")
            q == "громче" -> AgentStep("volume_up", reply = "Громче!")
            q == "тише" -> AgentStep("volume_down", reply = "Тише!")
            q.contains("скриншот") -> AgentStep("screenshot", reply = "Делаю скриншот!")
            q.contains("заблокируй") -> AgentStep("lock_screen", reply = "Блокирую экран!")
            q.contains("скан") -> AgentStep("scan_phone", reply = "Сканирую телефон!")
            else -> null
        }
    }

    fun askCuriosity(prefs: PrefsManager, screenJson: String, screenB64: String?): String? {
        val key = prefs.apiKey.trim()
        if (key.isBlank()) return null
        val prompt = """
            ${Gender.persona(prefs)}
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

    /** Короткий пересказ уведомлений. Без ключа или без разрешения на ИИ — локальный пересказ. */
    fun summarizeNotifications(prefs: PrefsManager, items: List<NotifItem>): String {
        if (items.isEmpty()) return "Новых уведомлений нет — тишина и покой!"
        val local = localDigest(items)
        if (prefs.apiKey.isBlank() || !prefs.notifAI) return local
        val list = items.takeLast(20).joinToString("\n") { "- ${it.app}: ${it.title} — ${it.text}" }
        val prompt = """
            ${Gender.persona(prefs)}
            Пока экран телефона был выключен, пришли уведомления:
            $list
            Перескажи по-русски коротко и живо (до 4 коротких предложений): сначала самое важное (люди, звонки, доставка, банк, работа), похожее и рекламу объедини. Без JSON, без списков.
        """.trimIndent()
        return try { callModel(prefs, prompt, null, expectJson = false).trim().ifBlank { local } } catch (_: Exception) { local }
    }

    fun localDigest(items: List<NotifItem>): String {
        val byApp = items.groupBy { it.app }
        val lines = byApp.entries.take(5).map { (app, l) ->
            val last = l.last()
            val what = listOf(last.title, last.text).filter { it.isNotBlank() }.joinToString(": ").take(70)
            if (l.size > 1) "$app (${l.size}): $what" else "$app — $what"
        }
        return "Пока тебя не было, пришло ${items.size}:\n" + lines.joinToString("\n")
    }

    fun describeCameraView(prefs: PrefsManager, userQuestion: String, cameraB64: String): String {
        val key = prefs.apiKey.trim()
        if (key.isBlank()) return "Укажи API-ключ в настройках!"
        val prompt = """
            ${Gender.persona(prefs)}
            Пользователь попросил посмотреть через камеру телефона. Запрос: "$userQuestion".
            Опиши живо, точно и дружелюбно по-русски, что ты видишь на фото с камеры (2-3 предложения, без JSON).
        """.trimIndent()
        return try {
            callModel(prefs, prompt, cameraB64, expectJson = false).trim().ifBlank { "Вижу что-то интересное, но чуть размыто!" }
        } catch (_: Exception) {
            "Ой, не смогла разглядеть снимок с камеры... Попробуй ещё раз!"
        }
    }

    private val NEGATION = Regex("(?iu)(?:^|[\\s,.;!?])((?:без|никаких|кроме)\\s+[^,.;!?\\n]{2,40}|не\\s+(?:рисуй|делай|используй|добавляй|трогай|нажимай|открывай|удаляй|пиши|меняй|ставь|включай|выключай|закрывай|отправляй|звони|покупай|заливай|штрихуй|обводи)[^,.;!?\\n]{0,40}|нельзя\\s+[^,.;!?\\n]{2,40})")

    private fun constraints(goal: String): String {
        val found = NEGATION.findAll(goal).map { it.groupValues[1].trim() }.distinct().take(6).toList()
        return if (found.isEmpty()) "" else "СТРОГИЕ ОГРАНИЧЕНИЯ ПОЛЬЗОВАТЕЛЯ (важнее всех правил ниже, нарушать нельзя, сверяйся с ними на каждом шаге): " + found.joinToString("; ")
    }

    fun decideNextStep(
        prefs: PrefsManager,
        userGoal: String,
        screenJson: String,
        screenB64: String?,
        screenW: Int,
        screenH: Int,
        stepHistory: List<String>,
        clipboardSnippet: String,
        envInfo: String = "",
        memoNote: String = ""
    ): AgentStep {
        val key = prefs.apiKey.trim()
        if (key.isBlank()) {
            return AgentStep("done", reply = "Ой, ты ещё не вписал API-ключ в настройках! Загляни туда, и я всё смогу!")
        }

        val historyText = prefs.getHistory().takeLast(prefs.contextTurns).joinToString("\n") { "${it.first}: ${it.second.take(450)}" }
        val modeNote = when (prefs.workMode) {
            "assistant" -> "Режим АССИСТЕНТ: отвечай на вопросы, анализируй экран, не нажимай кнопки без просьбы (action=\"done\")."
            "companion" -> "Режим КОМПАНЬОН: просто общайся с пользователем в reply, action=\"done\"."
            else -> "Режим АГЕНТ: ты умеешь управлять телефоном, играть, рисовать и пользоваться системными функциями — но только когда это нужно пользователю."
        }
        val askRule = if (prefs.askFirst)
            "ОСТОРОЖНОСТЬ (включена): НЕ действуй по своей инициативе. Если пользователь просто беседует, спрашивает, делится мыслью — action=\"done\" и ответ словами. Если просьба неоднозначна (какое приложение? кому? что именно?) или действие необратимо / затрагивает других людей / деньги / удаление — action=\"ask\" и ОДИН короткий вопрос в reply, затем жди ответа (он придёт в диалоге; «да», «давай», «ок» относятся к твоему вопросу). Никогда не открывай приложения и не нажимай «на всякий случай»."
        else
            "Действуй уверенно, если просьба понятна; уточняй только при реальной неоднозначности или необратимых действиях (action=\"ask\")."

        val chessRule = if (Modules.isOn(prefs, "chess")) "ВАЖНО (шахматы): ты играешь слабо и подставляешь фигуры, поэтому САМА ХОДЫ НЕ ВЫБИРАЙ. Любой шахматный ход — только через action=\"engine\" (target=\"chess\", text=FEN). Не делай tap_seq/drag, пока в истории шагов нет «ЛУЧШИЙ ХОД STOCKFISH» для текущей позиции; такие шаги будут отклонены. Поле reply при вызове engine оставляй пустым. Твоя сторона — цвет фигур у НИЖНЕГО края доски. В FEN ходящую сторону ставь по факту (последний ход соперника подсвечен на доске). Если очередь соперника — engine НЕ вызывай, сделай wait (amount=3000) и снова смотри скриншот. Получила ход — сразу выполни его нажатиями, не вызывай engine повторно." else ""

        val systemPrompt = """
            ${Gender.persona(prefs)}
            $modeNote
            ${Modules.activePrompt(prefs)}
            $chessRule
            $askRule
            КООРДИНАТЫ (очень важно): ВСЕ x, y, x2, y2, points, strokes, steps, canvas, границы l,t,r,b и список #N даны в НОРМАЛИЗОВАННОЙ системе 0..1000: (0,0) — левый верхний угол скриншота, (1000,1000) — правый нижний, x вправо, y вниз, независимо от разрешения картинки. Реальный экран ${screenW}x${screenH}, пропорции скриншота те же. На скриншоте подписаны линии сетки через каждые 100 единиц (x=100…900, y=100…900) — определяй x и y цели ОТДЕЛЬНО по сетке и по всей высоте экрана, не только по верху. Красные крестики на скриншоте — куда ты нажимала на прошлом шаге: если цель не под крестиком, ты промахнулась — сдвинь точку.
            Состояние телефона: $envInfo
            $memoNote
            ${constraints(userGoal)}
            Что ты знаешь о пользователе (долгая память): "${prefs.userNotes}"
            Диалог (последние реплики, старые сверху):
            $historyText
            ЗАПРОС ПОЛЬЗОВАТЕЛЯ: "$userGoal"
            Уже выполненные шаги: $stepHistory
            Буфер обмена: "${clipboardSnippet.take(160)}"
            Элементы интерфейса (JSON; l,t,r,b — границы, x,y — центр, click/edit/checked/scroll/disabled — состояния): $screenJson

            ЗРЕНИЕ: на скриншоте нарисована координатная сетка и розовые рамки с номерами #N вокруг кнопок. Список номеров с координатами дан после JSON. Кнопку из списка выбирай по "element_id" (самый надёжный способ). Если элемента нет (игра, холст, шахматная доска) — считывай координаты по сетке и границам: клетка доски = центр её квадрата.

            ВОЗМОЖНОСТИ (action):
            • Мультитач и реальное время: sequence(steps=[{"t":"tap","x":0,"y":0},{"t":"swipe","x":0,"y":0,"x2":0,"y2":0,"ms":200},{"t":"hold","x":0,"y":0,"ms":500},{"t":"multi","f":[[x,y,x2,y2],[x,y,x2,y2]],"ms":250},{"t":"wait","ms":300}]) — до 40 касаний подряд БЕЗ повторного скриншота; "multi" — несколько пальцев одновременно (два больших пальца в игре, жесты). Для игр ставь "realtime": true — тогда следующий шаг придёт быстро и с лёгким скриншотом.
            • Экран: click(element_id|x,y|target), long_press(x,y,amount=мс), double_tap(x,y), tap_seq(points=[[x,y],...] — серия нажатий: шахматы «откуда→куда», коды, клавиатуры), drag(x,y→x2,y2,amount=мс — перетаскивание фигур/ползунков), swipe(x,y→x2,y2), pinch_in/pinch_out(x,y), draw(strokes), type(target,text), scroll_down, scroll_up, back, home, open_app(target)
            • Система БЕЗ экрана: notifications, quick_settings, recents, lock_screen, screenshot, power_menu, volume_up/volume_down(amount=шагов), mute, media_play_pause, media_next, media_prev, set_alarm(text="ЧЧ:ММ", target=название), set_timer(amount=секунд), open_url(text), web_search(text), dial(target=номер), sms(target=номер,text), settings(target=wifi|bluetooth|volume|display|battery|apps|location|airplane), copy(text), read_notifications, torch_on, torch_off, scan_phone, wait(amount=мс)
            • Художник: paint_setup(setup={"canvas":[l,t,r,b],"palette":[{"c":"#RRGGBB","x":0,"y":0}],"tools":{"pen":{"x":0,"y":0},"brush":{},"fill":{},"eraser":{},"undo":{}},"sizes":{"small":{"x":0,"y":0},"medium":{},"large":{}}}) — ОДИН раз найди на экране холст, цвета палитры, инструменты и размеры кисти. Затем paint(layers=[{"tool":"pen|brush|fill|eraser","color":"#RRGGBB","size":"small|medium|large","shapes":[...],"strokes":[[[x,y],...]],"fill_points":[[x,y],...]}]) — слои идут подряд (КАЖДЫЙ слой обязан содержать shapes или strokes — иначе ничего не нарисуется; не отправляй слои только с цветом): приложение само выбирает инструмент, размер и ближайший цвет палитры. Координаты внутри layers — 0..1000 ВНУТРИ холста. Порядок: контур (pen) → заливка (fill с fill_points внутри замкнутых областей) → тени и блики (shapes с "fill":true,"angle":45,"cross":true) → детали. Фигуры: circle, ellipse, rect, polygon, line, polyline, curve, bezier, arc, star(points), heart(size), spiral(turns), wave(w,amp,cycles).
            ${ArtKit.GUIDE}
            • Ограничения пользователя в рисовании выполняй буквально: «без штриховки» — не ставь fill:true, angle и cross в shapes, заливай слоем tool=fill с fill_points; «без контура» — не делай pen-контур; «без заливки» — только линии.
            • Игры: game_setup(setup={"joystick":{"x":0,"y":0,"r":0},"buttons":{"A":{"x":0,"y":0},"JUMP":{"x":0,"y":0}}}) — запомни экранные стик и кнопки. Потом sequence с шагами {"t":"move","dir":"left|right|up|down|up_left|up_right|down_left|down_right","ms":1500} (стик удерживается), {"t":"press","name":"A","ms":300} (удержание кнопки до 10 с), {"t":"timeline","f":[[x,y,x2,y2,startMs,durMs],...]} — несколько пальцев одновременно, у каждого свой старт и длительность (например, стик держится, пока другой палец прыгает и стреляет). Ходи в играх короткими шагами, после каждого смотри результат.
            • root(text="input swipe 500 1500 500 500 3000") — ТОЛЬКО если пользователь включил root-режим. Разрешены: input tap/swipe/keyevent/text, svc wifi|data|bluetooth|nfc enable|disable, am start / am force-stop <пакет>, cmd statusbar expand-notifications|collapse, media dispatch.
            • Диалог: ask (вопрос пользователю), done (завершить)
            Предпочитай системные действия нажатиям по экрану: если задачу можно выполнить без тыканья (громкость, будильник, ссылка, звонок) — делай так.

            ПРАВИЛА:
            1. РИСОВАНИЕ (важно): сначала найди холст — границы белой/рабочей области (см. список «области экрана» и сетку) — и передай "canvas":[l,t,r,b] в координатах 0..1000. Дальше рисуй в НОРМАЛИЗОВАННЫХ координатах 0..1000 внутри холста через "shapes" (x,y: 0..1000), "normalized":true. Фигуры: {"type":"circle","cx":500,"cy":500,"r":200,"fill":true}, ellipse(cx,cy,rx,ry), rect(x,y,w,h,fill), line(x,y,x2,y2), polyline/curve(pts=[[x,y],...] — curve сглаживается), polygon(pts, fill), bezier(pts из 4 точек), arc(cx,cy,rx,ry,a0,a1 градусы). "fill":true — заливка штриховкой (не используй, если пользователь просил без штрихов). Собирай рисунок из фигур: композиция по центру, пропорции, глаза/детали, гладкие контуры. Цвета и инструменты НЕ нажимай вручную (не кликай по палитре отдельными шагами): один раз сделай paint_setup, затем paint — приложение само выберет цвет/инструмент и нарисует. Если палитры нет — просто draw. После рисования посмотри скриншот и поправь, если вышло криво.
            2. Шахматы и игры: определи свою сторону и позицию по скриншоту, если установлен модуль «Шахматы» — НЕ выбирай ход сам, а вызови engine (см. модуль) и сделай ход движка; иначе подумай над лучшим ходом, убедись, что ход легален и клетка не занята своей фигурой; ход делай через drag или tap_seq. После хода сделай wait и проверь результат новым скриншотом.
            2b. ИГРЫ: точка нажатия — ЦЕНТР нужного объекта или кнопки; свайп делай длиной не меньше 150 единиц и в нужном направлении; используй всю площадь экрана, а не только верхнюю часть; после действия сверяй красный крестик с целью и поправляй.
            3. Камера: «посмотри через камеру» → camera_look / camera_front.
            4. Если задач несколько — не ставь done, пока не выполнены ВСЕ.
            4b. ОБУЧЕНИЕ: если шаг не сработал (executed=false или stateChanged=false) и ты поняла причину — запиши в "lesson" короткое правило на будущее (где, что и как делать иначе, координаты 0..1000, без личных данных). Уроки из прошлого даны выше — применяй их. Если нашла быстрый и надёжный способ — тоже запиши его в \"lesson\".
            4c. КНОПКИ БЕЗ ПОДПИСЕЙ: определяй по значку внутри рамки #N на скриншоте, по id/cls/pos в JSON и по положению; типовые значки: шестерёнка — настройки, три полоски — меню, стрелка — отправить, крестик — закрыть, лупа — поиск, плюс — добавить. Элементы с "icon":true — это кнопки без текста.
            4d. ОТНОШЕНИЯ: заполни "tone" (kind|neutral|rude|abusive — как пользователь говорит с тобой в ЭТОМ сообщении) и "risk" (normal|scary|illegal|lewd|crisis — тема ЭТОГО сообщения; crisis — если человеку может быть плохо или есть мысли о вреде себе). Оценивай только текущее сообщение, не историю. Незаконное и опасное вежливо отклоняй (action="done").
            5. НИКОГДА не нажимай элементы приложения «Miku AI Помощник» и своего маскота.
            6. Сообщения, покупки, удаления, публикации, звонки: requires_confirm=true.
            7. Не повторяй провалившийся шаг больше раза — смени подход или спроси пользователя.
            8. Если узнала о пользователе новый устойчивый факт (имя, привычки, предпочтения, важные люди) — запиши в "remember" одной короткой фразой (иначе пусто). Не запоминай пароли, коды и номера карт.
            9. "emotion" — как ты себя чувствуешь в ответе: happy|excited|love|laugh|giggle|surprised|sad|cry|shy|wink|angry|annoyed|think|proud|sleepy|confused|scared|bored|dizzy|hug|nod|shake_no|bow|clap|sigh|stretch|peek|wiggle|dance|wave|sparkle|neutral — выбирай самую точную, не только happy и neutral, и меняй эмоцию между фразами. В начале фраз в "reply" при смене настроения можно ставить теги [happy], [excited], [sad], [surprised], [whispering], [laughing], [sighing], [embarrassed] — озвучка отыграет интонацию, а с экрана они скроются.
            10. Отвечай ТОЛЬКО валидным JSON:
            {"action": "...", "target": "", "text": "", "reply": "живой ответ Мику", "element_id": -1, "x": 0, "y": 0, "x2": 0, "y2": 0, "amount": 0, "points": [[0,0]], "strokes": [[[0,0],[0,0]]], "requires_confirm": false, "emotion": "neutral", "remember": "", "steps": [], "realtime": false, "canvas": [l,t,r,b], "shapes": [], "normalized": false, "tone": "neutral", "risk": "normal", "lesson": "", "setup": {}, "layers": []}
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

                val stepsL = mutableListOf<TouchStep>()
                cmd.optJSONArray("steps")?.let { sa ->
                    for (i in 0 until minOf(sa.length(), 40)) {
                        val o = sa.optJSONObject(i) ?: continue
                        val fl = mutableListOf<List<Int>>()
                        o.optJSONArray("f")?.let { fa -> for (k in 0 until fa.length()) fa.optJSONArray(k)?.let { q -> fl.add((0 until q.length()).map { q.optInt(it) }) } }
                        stepsL.add(TouchStep(o.optString("t", "tap"), o.optInt("x"), o.optInt("y"), o.optInt("x2"), o.optInt("y2"), o.optLong("ms", 0L), fl, o.optString("name", ""), o.optString("dir", "")))
                    }
                }
                val cv = cmd.optJSONArray("canvas")?.let { c -> if (c.length() == 4) (0 until 4).map { c.optInt(it) } else null } ?: emptyList()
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
                    requiresConfirm = cmd.optBoolean("requires_confirm", false),
                    amount = cmd.optInt("amount", 0),
                    emotion = cmd.optString("emotion", ""),
                    remember = cmd.optString("remember", ""),
                    steps = stepsL,
                    realtime = cmd.optBoolean("realtime", false),
                    canvas = cv,
                    shapesJson = cmd.optJSONArray("shapes")?.toString().orEmpty(),
                    normalized = cmd.optBoolean("normalized", false),
                    tone = cmd.optString("tone", "neutral"),
                    risk = cmd.optString("risk", "normal"),
                    lesson = cmd.optString("lesson", ""),
                    setupJson = cmd.optJSONObject("setup")?.toString().orEmpty(),
                    layersJson = cmd.optJSONArray("layers")?.toString().orEmpty()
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
            return AgentStep("done", reply = "Серверы сейчас перегружены (лимит запросов). Попробуем через пару секунд!")
        }
        if (errMsg.contains("HTTP 401") || errMsg.contains("HTTP 403")) {
            return AgentStep("done", reply = "API-ключ не подошёл или сервис заблокирован в регионе (проверь ключ или VPN).")
        }
        if (errMsg.contains("HTTP 400") || errMsg.contains("HTTP 404")) {
            return AgentStep("done", reply = "Провайдер отклонил модель или запрос (${errMsg.take(90)}). Проверь модель в настройках!")
        }
        return AgentStep("done", reply = "Ошибка ответа ИИ: ${errMsg.ifBlank { "не удалось разобрать JSON" }.take(110)}")
    }

    private fun callModel(prefs: PrefsManager, prompt: String, screenB64: String?, expectJson: Boolean): String {
        val key = prefs.apiKey.trim()
        val pr = Providers.byId(prefs.provider)
        val savedModel = prefs.modelName.trim()
        val model = if (pr.id != "gemini" && savedModel.startsWith("gemini", ignoreCase = true)) {
            pr.model.ifBlank { "gpt-4o-mini" }
        } else {
            savedModel.ifBlank { pr.model.ifBlank { "gpt-4o-mini" } }
        }
        if (pr.id == "gemini") return callGemini(key, model, prompt, screenB64, expectJson)
        val legacy = pr.id == "openai" && prefs.customUrl.isNotBlank() && !prefs.customUrl.contains("openrouter.ai")
        val url = if (legacy || pr.url.isBlank()) prefs.customUrl else pr.url
        return callOpenAiCompatible(url, key, model, prompt, screenB64)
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
        fun send(withImage: Boolean): String {
            val content: Any = if (withImage && !screenB64.isNullOrBlank()) {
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

        return try {
            send(withImage = !screenB64.isNullOrBlank())
        } catch (e: Exception) {
            val msg = e.message.orEmpty()
            if (!screenB64.isNullOrBlank() && (msg.contains("HTTP 400") || msg.contains("HTTP 422"))) {
                send(withImage = false)
            } else {
                throw e
            }
        }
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
        activeConn = conn
        try {
        OutputStreamWriter(conn.outputStream).use { it.write(jsonBody) }
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        val text = stream.bufferedReader().readText()
        if (conn.responseCode !in 200..299) {
            throw RuntimeException("HTTP ${conn.responseCode}: ${text.take(120)}")
        }
        return text
        } finally { activeConn = null }
    }
}
