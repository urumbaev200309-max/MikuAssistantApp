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
        M("chess", "Шахматы · Stockfish 17.1", "Настоящий движок Stockfish на полной силе (NNUE) считает ход за Мику.", Ic.BULB,
            "МОДУЛЬ «ШАХМАТЫ» (реальный движок Stockfish, полная сила). НЕ считай ходы сама. Алгоритм: 1) по скриншоту определи позицию и запиши FEN целиком (6 полей: расстановка, чей ход w/b, рокировки KQkq или -, взятие на проходе или -, 0 1); учитывай ориентацию доски — чьи фигуры снизу; " +
            "2) вызови action=\"engine\", target=\"chess\" (если чёрные внизу — \"chess-flip\"), text=FEN и x,y,x2,y2 = левый-верхний и правый-нижний углы ДОСКИ на скриншоте (0..1000): движок сам сделает ход нажатиями, повторять нажатия не нужно; без x,y,x2,y2 — сделай ход из ответа сама (tap_seq из центра клетки «из» в центр клетки «в»); " +
            "4) wait, новый скриншот, перечитай позицию и повтори. Если FEN считан неуверенно — сначала новый скриншот, а не ход."),
        M("boardgames", "Настольные игры · решатели", "Крестики-нолики, 4 в ряд, судоку — идеальные ходы и решения встроенными алгоритмами.", Ic.SWAP,
            "МОДУЛЬ «НАСТОЛЬНЫЕ ИГРЫ» (встроенные решатели, не угадывай сама). Вызывай action=\"engine\" с target и text: " +
            "• tictactoe — text=9 клеток по строкам через пробел, X/O/точка, напр. «XO. .X. ..O|O» (после | — чей ход, необязательно); " +
            "• connect4 — text=6 строк по 7 клеток сверху вниз через пробел, X/O/точка, напр. «....... ....... ....... ...X... ..XO... .XOXO..|X»; " +
            "• sudoku — text=81 цифра (9 строк по 9, пусто=0). " +
            "Результат придёт в истории шагов («ЛУЧШИЙ ХОД: …» или «РЕШЕНИЕ …») — выполни его нажатиями по экрану. После каждого хода смотри скриншот и перечитывай поле.")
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
