package com.miku.assistant

import org.json.JSONArray
import org.json.JSONObject

/**
 * Модули — наборы навыков для агента. Установленный модуль добавляет свои инструкции в «мозг» Мику.
 * Свои модули можно подключать из .json: {"id","title","desc","icon":"BULB","prompt":"..."}.
 */
object Modules {
    class M(val id: String, val title: String, val desc: String, val ic: Ic, val prompt: String, val custom: Boolean = false)

    val builtin: List<M> = listOf(
        M("chess", "Шахматы", "Читает доску, считает ходы на несколько шагов вперёд, ходит двумя нажатиями.", Ic.BULB,
            "МОДУЛЬ «ШАХМАТЫ». В шахматах: 1) по скриншоту/элементам определи позицию и мысленно запиши её в FEN, учитывая ориентацию доски (чьи фигуры снизу); " +
            "2) перебери шахи, взятия и угрозы на 2–3 хода вперёд, не подставляй фигуры; 3) ход = два нажатия по центрам клеток (откуда → куда); рокировка — ход короля, превращение пешки — выбирай ферзя; " +
            "4) после хода дождись ответа соперника и ПЕРЕЧИТАЙ позицию заново. Если позиция считана неуверенно — не ходи, а переспроси через новый скриншот."),
        M("artist", "Художник Pro", "Скетчи слоями: контур, заливка, тени, блики. Аниме-пропорции и аккуратные линии.", Ic.SPARK,
            "МОДУЛЬ «ХУДОЖНИК». Рисуй как человек: 1) лёгкая композиция крупными фигурами; 2) чистый контур (pen, size small) плавными curve/bezier, без дрожи; 3) заливка областей (fill) по цвету; " +
            "4) тени штриховкой (angle 45, cross) и блики белым; 5) детали (глаза, волосы прядями, складки). Аниме-лицо: глаза на середине высоты головы, большие, с бликами; нос и рот маленькие. " +
            "Держи фигуры внутри холста, не больше 12 слоёв за раз; в конце посмотри скриншот и поправь."),
        M("boardgames", "Настольные игры", "Шашки, крестики-нолики, судоку, 2048, сапёр, 4 в ряд: анализ поля и ходы.", Ic.SWAP,
            "МОДУЛЬ «НАСТОЛЬНЫЕ ИГРЫ». Для пошаговых игр: считай поле как таблицу (строки/столбцы) и сверяй с экраном; ходи только легальными ходами; " +
            "крестики-нолики и 4 в ряд — блокируй выигрыш соперника в 1 ход; судоку — заполняй клетки с единственным кандидатом; 2048 — держи крупную плитку в углу; сапёр — открывай клетки с гарантированной безопасностью. После каждого хода проверяй скриншот."),
        M("arcade", "Аркады и реакция", "Короткими рывками управляет стиком и кнопками: раннеры, платформеры, змейка.", Ic.PLAY,
            "МОДУЛЬ «АРКАДЫ». Сначала game_setup: найди стик и кнопки. Управляй короткими шагами (move/press) и после каждой серии смотри скриншот: препятствия впереди, жизни, счёт. " +
            "Не зажимай кнопки надолго; в раннерах прыгай заранее; если персонаж застрял или игра на паузе — остановись и скажи пользователю."),
        M("forms", "Формы и заявки", "Заполняет анкеты и поля по данным пользователя, проверяет перед отправкой.", Ic.CLIP,
            "МОДУЛЬ «ФОРМЫ». Заполняй поля по порядку, каждое — отдельным шагом type. Данные бери только из слов пользователя и памяти; чего нет — спроси. " +
            "Пароли, платёжные данные и согласия не вводи сама. Перед кнопкой отправки покажи, что заполнено, и запроси подтверждение (requires_confirm)."),
        M("reader", "Чтец экрана", "Кратко пересказывает статьи и переписки, вытаскивает главное и даты.", Ic.SCAN,
            "МОДУЛЬ «ЧТЕЦ». Когда просят пересказать/объяснить экран: прочитай весь видимый текст (при необходимости прокрути), дай 3–5 пунктов сути, отдельно даты, суммы и дедлайны. Не выдумывай то, чего нет на экране.")
    )

    fun custom(p: PrefsManager): List<M> = try {
        val a = JSONArray(p.customModules)
        (0 until a.length()).map { val o = a.getJSONObject(it)
            M(o.getString("id"), o.getString("title"), o.optString("desc"), try { Ic.valueOf(o.optString("icon", "PLUG").uppercase()) } catch (_: Exception) { Ic.PLUG }, o.getString("prompt"), true) }
    } catch (_: Exception) { emptyList() }

    fun all(p: PrefsManager): List<M> = builtin + custom(p)
    fun isOn(p: PrefsManager, id: String) = id in p.modulesInstalled
    fun setOn(p: PrefsManager, id: String, on: Boolean) { p.modulesInstalled = if (on) p.modulesInstalled + id else p.modulesInstalled - id }

    /** Инструкции установленных модулей для «мозга». */
    fun activePrompt(p: PrefsManager): String {
        val on = all(p).filter { isOn(p, it.id) }
        return if (on.isEmpty()) "" else "УСТАНОВЛЕННЫЕ МОДУЛИ (используй, когда уместно):\n" + on.joinToString("\n") { it.prompt.take(1600) }
    }

    /** Подключить свой модуль из .json. @return null — успех, иначе текст ошибки. */
    fun importJson(p: PrefsManager, txt: String): String? = try {
        val o = JSONObject(txt)
        val id = o.getString("id").lowercase().replace(Regex("[^a-z0-9_]"), "_").take(24)
        if (id.isBlank() || o.getString("title").isBlank() || o.getString("prompt").length < 20) "Нужны поля id, title и prompt (от 20 символов)"
        else if (builtin.any { it.id == id }) "id «$id» занят встроенным модулем"
        else {
            val a = try { JSONArray(p.customModules) } catch (_: Exception) { JSONArray() }
            val keep = JSONArray(); for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") != id) keep.put(a.get(i))
            keep.put(JSONObject().put("id", id).put("title", o.getString("title").take(30)).put("desc", o.optString("desc").take(120)).put("icon", o.optString("icon", "PLUG")).put("prompt", o.getString("prompt").take(1600)))
            p.customModules = keep.toString(); setOn(p, id, true); null
        }
    } catch (e: Exception) { "Не похоже на модуль: ${e.message?.take(60)}" }

    fun removeCustom(p: PrefsManager, id: String) {
        val a = try { JSONArray(p.customModules) } catch (_: Exception) { return }
        val keep = JSONArray(); for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") != id) keep.put(a.get(i))
        p.customModules = keep.toString(); setOn(p, id, false)
    }

    const val AI_PROMPT = "Помоги создать модуль для ИИ-помощницы Мику. Верни ТОЛЬКО JSON: {\"id\":\"латиницей\",\"title\":\"Название\",\"desc\":\"1 строка что умеет\",\"icon\":\"одно из: BULB SPARK SWAP PLAY CLIP SCAN CAMERA MIC NOTE HEART GEAR PLUG\",\"prompt\":\"инструкции для агента: когда использовать, пошаговый алгоритм, чего нельзя (до 1500 символов)\"}. Тема модуля: "
}
