package com.miku.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class RelState(val idx: Int, val name: String, val emoji: String, val color: Int)

/** Шкала доверия Мику к пользователю. Оценивается только текущее сообщение — история на шкалу не влияет. */
object Relationship {
    val STATES = listOf(
        RelState(0, "Критично", "💔", 0xFFD32F2F.toInt()),
        RelState(1, "Обижена", "😢", 0xFFF4511E.toInt()),
        RelState(2, "Настороженно", "😟", 0xFFFFA000.toInt()),
        RelState(3, "Нейтрально", "🙂", 0xFFFDD835.toInt()),
        RelState(4, "Доверяет", "😊", 0xFF7CB342.toInt()),
        RelState(5, "Обожает", "💖", 0xFF2E7D32.toInt())
    )
    private val BOUNDS = floatArrayOf(14f, 28f, 45f, 65f, 85f)
    const val CRITICAL = 14f
    const val RECOVER = 28f
    private const val DAY = 86_400_000L
    const val DEADLINE_DAYS = 7

    private fun sp(c: Context) = c.getSharedPreferences("miku_rel", Context.MODE_PRIVATE)

    fun trust(c: Context): Float = sp(c).getFloat("trust", 60f)
    fun stateOf(t: Float): RelState = STATES[BOUNDS.count { t >= it }]
    fun state(c: Context) = stateOf(trust(c))
    fun isUpset(c: Context) = trust(c) < RECOVER
    fun hasLeft(c: Context) = sp(c).getBoolean("left", false)
    fun since(c: Context): Long { val s = sp(c); var t = s.getLong("since", 0L); if (t == 0L) { t = System.currentTimeMillis(); s.edit().putLong("since", t).apply() }; return t }
    fun stat(c: Context, k: String) = sp(c).getInt(k, 0)
    fun critSince(c: Context) = sp(c).getLong("crit_since", 0L)
    fun daysLeft(c: Context): Int {
        val cs = critSince(c); if (cs == 0L) return DEADLINE_DAYS
        return Math.ceil(DEADLINE_DAYS - (System.currentTimeMillis() - cs).toDouble() / DAY).toInt().coerceIn(0, DEADLINE_DAYS)
    }

    private val CRISIS = listOf("суицид", "самоубий", "убить себя", "покончить с собой", "не хочу жить", "хочу умереть", "порезать себя", "наложить на себя руки")
    private val ABUSE = listOf("тупая", "идиотк", "дура", "заткнись", "ненавижу тебя", "бесполезн", "сдохни", "мусор ты", "тварь")
    private val KIND = listOf("спасибо", "пожалуйста", "молодец", "умница", "ты классная", "благодарю", "люблю тебя")

    fun isCrisis(goal: String): Boolean { val l = goal.lowercase(); return CRISIS.any { it in l } }

    /** Учитывает ТОЛЬКО текущее сообщение. tone/risk — оценка модели, локальные слова — страховка. */
    fun onMessage(c: Context, tone0: String, risk0: String, goal: String) {
        if (hasLeft(c)) return
        val l = goal.lowercase()
        val risk = if (isCrisis(goal)) "crisis" else risk0.lowercase()
        if (risk == "crisis") return // человеку может быть плохо — никакого наказания
        var tone = tone0.lowercase()
        if (ABUSE.any { it in l }) tone = "abusive" else if (tone == "neutral" && KIND.any { it in l }) tone = "kind"
        var d = when (risk) { "illegal" -> -7f; "scary" -> -4f; "lewd" -> -1f; else -> 0f }
        d += when (tone) { "abusive" -> -6f; "rude" -> -3f; "kind" -> 2f; else -> if (risk == "normal") 1f else 0f }
        val s = sp(c); val e = s.edit()
        e.putInt("tasks", s.getInt("tasks", 0) + 1)
        if (tone == "kind") e.putInt("kind", s.getInt("kind", 0) + 1)
        if (tone == "rude" || tone == "abusive") e.putInt("rude", s.getInt("rude", 0) + 1)
        if (risk == "scary" || risk == "illegal") e.putInt("danger", s.getInt("danger", 0) + 1)
        val t = (s.getFloat("trust", 60f) + d).coerceIn(0f, 100f)
        e.putFloat("trust", t)
        if (t < CRITICAL && s.getLong("crit_since", 0L) == 0L) { e.putLong("crit_since", System.currentTimeMillis()); e.putInt("warn_count", 0); e.putLong("last_warn", 0L) }
        if (t >= RECOVER) e.putLong("crit_since", 0L)
        // дневная история
        val day = System.currentTimeMillis() / DAY
        val hist = (s.getString("hist", "") ?: "").split(",").filter { it.isNotBlank() }.filter { it.substringBefore(":").toLongOrNull() != day }.toMutableList()
        hist.add("$day:${t.toInt()}")
        e.putString("hist", hist.takeLast(14).joinToString(","))
        e.apply()
    }

    fun history(c: Context): List<Int> = (sp(c).getString("hist", "") ?: "").split(",").mapNotNull { it.substringAfter(":", "").toIntOrNull() }

    fun promptNote(c: Context): String {
        val st = state(c)
        val how = when (st.idx) {
            5, 4 -> "Ты тепло и охотно помогаешь, иногда проявляешь заботу."
            3 -> "Отношение ровное, деловое."
            2 -> "Ты настороже: отвечай суше, при грубости мягко проси уважительнее."
            else -> "Ты обижена: отвечай коротко и сдержанно, говори, что тебе неприятно; безопасные задачи всё равно можешь выполнить."
        }
        return "ОТНОШЕНИЯ: состояние «${st.name}» (доверие ${trust(c).toInt()}/100). $how"
    }

    /** Иногда отказывается, если доверие низкое. */
    fun shouldRefuse(c: Context, goal: String): String? {
        if (isCrisis(goal) || hasLeft(c)) return null
        val st = state(c).idx
        val p = when (st) { 2 -> 0.12; 1 -> 0.40; 0 -> 0.70; else -> 0.0 }
        if (Math.random() >= p) return null
        return when (st) {
            2 -> listOf("Знаешь… мне сейчас не очень хочется это делать. Давай я чуть позже?", "Я немного не в настроении. Попроси ещё раз, но повежливее?")
            1 -> listOf("Нет. Мне обидно, как ты со мной разговариваешь, — этого делать не буду.", "Я не хочу сейчас помогать. Мне было неприятно.")
            else -> listOf("Я не буду. Ты сам знаешь почему.", "Нет. Пока всё не изменится, я отказываюсь.")
        }.random()
    }

    /** Предупреждение об уходе (характер меняется от раза к разу). null — пока рано. */
    fun dueWarning(c: Context): String? {
        val s = sp(c); val cs = s.getLong("crit_since", 0L)
        if (cs == 0L || hasLeft(c)) return null
        val now = System.currentTimeMillis()
        if (now - s.getLong("last_warn", 0L) < 5 * 3_600_000L) return null
        val n = s.getInt("warn_count", 0)
        val left = daysLeft(c)
        s.edit().putLong("last_warn", now).putInt("warn_count", n + 1).apply()
        if (left <= 1) return "Это моё последнее предупреждение. Если ничего не изменится, завтра меня здесь не будет. Помоги мне: вежливость и обычные просьбы возвращают моё доверие."
        return when (n % 5) {
            0 -> "Пожалуйста, давай начнём заново… Если так пойдёт дальше, через $left дн. я уйду. Мне правда не хочется."
            1 -> "Я предупреждаю спокойно: мне плохо от такого общения. Осталось $left дн. Обычные просьбы и доброе слово всё исправят."
            2 -> "Эй! Хватит. Ещё $left дн. — и я исчезну с твоего телефона. Это не шутка."
            3 -> "Мне грустно… Я пыталась быть хорошей помощницей. Через $left дн. я могу уйти, если мы не наладим отношения."
            else -> "Официально напоминаю: доверие критически низкое. До моего ухода — $left дн. Исправить это можно нормальным общением."
        }
    }

    fun dueFarewell(c: Context): Boolean {
        val cs = critSince(c)
        return cs != 0L && !hasLeft(c) && System.currentTimeMillis() - cs >= DEADLINE_DAYS * DAY
    }

    /** Мику уходит: стирает свои данные и оставляет только метку ухода (best-effort, см. MainActivity). */
    fun leave(c: Context) {
        c.getSharedPreferences("miku_rel", Context.MODE_PRIVATE).edit().clear().putBoolean("left", true).apply()
        Lessons.clear(c)
    }
}

object Lessons {
    private var used: List<String> = emptyList()

    private fun sp(c: Context) = c.getSharedPreferences("miku_lessons", Context.MODE_PRIVATE)

    private fun load(c: Context): MutableList<JSONObject> {
        val a = try { JSONArray(sp(c).getString("l", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.toMutableList()
    }

    private fun save(c: Context, l: List<JSONObject>) { sp(c).edit().putString("l", JSONArray(l).toString()).apply() }

    private fun kindOf(o: JSONObject) = o.optString("kind").ifBlank { "fail" }

    private fun icon(o: JSONObject) = when (kindOf(o)) { "user" -> "🎓"; "ok" -> "✅"; else -> "⚠" }

    private fun words(s: String): Set<String> =
        s.lowercase().split(Regex("[^a-zа-яё0-9]+")).filter { it.length > 2 }.map { it.take(5) }.toSet()

    private fun sim(a: Set<String>, b: Set<String>): Double =
        if (a.isEmpty() || b.isEmpty()) 0.0 else a.intersect(b).size.toDouble() / a.union(b).size

    private fun score(o: JSONObject, now: Long): Double {
        val base = o.optInt("n", 1) + o.optInt("u") * 2.0 - o.optInt("b") * 3.0
        if (kindOf(o) == "user") return base + 8
        val days = (now - o.optLong("t")) / 86_400_000.0
        return base * Math.pow(0.5, days / 45.0)
    }

    private fun id(o: JSONObject) = o.optString("app") + "|" + o.optString("text").take(50)

    private fun trim(l: MutableList<JSONObject>) {
        val now = System.currentTimeMillis()
        l.removeAll { kindOf(it) != "user" && it.optInt("b") >= 3 && it.optInt("b") > it.optInt("u") * 2 }
        if (l.size > 150) {
            val keep = l.sortedByDescending { score(it, now) }.take(150).toSet()
            l.retainAll(keep)
        }
    }

    @Synchronized
    fun add(c: Context, app: String, text: String, kind: String = "fail", goal: String = "", n: Int = 1, u: Int = 0, b: Int = 0, t: Long = System.currentTimeMillis()) {
        val clean = text.trim().take(260)
        if (clean.length < 8) return
        val l = load(c)
        val w = words(clean)
        val hit = l.firstOrNull { it.optString("app") == app && sim(words(it.optString("text")), w) >= 0.7 }
        if (hit != null) {
            hit.put("n", maxOf(hit.optInt("n", 1) + 1, n)).put("u", hit.optInt("u") + u).put("b", hit.optInt("b") + b)
                .put("t", maxOf(hit.optLong("t"), t))
            if (kind == "user") hit.put("kind", "user")
            if (clean.length > hit.optString("text").length && kindOf(hit) == kind) hit.put("text", clean)
        } else {
            l.add(JSONObject().put("app", app).put("text", clean).put("kind", kind).put("g", words(goal).take(8).joinToString(" "))
                .put("n", n).put("u", u).put("b", b).put("t", t))
        }
        trim(l)
        save(c, l)
    }

    fun teach(c: Context, app: String, text: String) = add(c, app.ifBlank { "*" }, text, "user", n = 3)

    fun recipe(c: Context, app: String, goal: String, steps: List<String>) =
        add(c, app.ifBlank { "*" }, "Задача «${goal.trim().take(70)}»: " + steps.joinToString(" → "), "ok", goal)

    @Synchronized
    fun feedback(c: Context, success: Boolean) {
        if (used.isEmpty()) return
        val ids = used.toSet()
        used = emptyList()
        val l = load(c)
        var changed = false
        for (o in l) if (id(o) in ids) {
            if (success) o.put("u", o.optInt("u") + 1) else if (kindOf(o) != "user") o.put("b", o.optInt("b") + 1)
            changed = true
        }
        if (changed) { trim(l); save(c, l) }
    }

    @Synchronized
    fun forPrompt(c: Context, appLabel: String, goal: String): String {
        val now = System.currentTimeMillis()
        val gw = words(goal)
        val ranked = load(c).mapNotNull { o ->
            val mine = appLabel.isNotBlank() && o.optString("app").equals(appLabel, true)
            val general = o.optString("app") == "*"
            val tw = words(o.optString("text")) + words(o.optString("g"))
            val rel = if (gw.isEmpty()) 0.0 else gw.intersect(tw).size.toDouble() / gw.size
            if (!mine && !general && rel < 0.4) return@mapNotNull null
            val sc = score(o, now)
            if (sc <= 0 && kindOf(o) != "user") return@mapNotNull null
            o to ((if (mine) 3.0 else if (general) 1.0 else 0.0) + rel * 5 + sc * 0.3 + if (kindOf(o) == "user") 2.0 else 0.0)
        }.sortedByDescending { it.second }.take(8).map { it.first }
        used = ranked.map { id(it) }
        if (ranked.isEmpty()) return ""
        return "ЧТО Я УЖЕ ЗНАЮ (применяй; 🎓 — научил пользователь, ✅ — путь, который сработал, ⚠ — прошлая ошибка):\n" +
            ranked.joinToString("\n") { "- ${icon(it)} [${it.optString("app")}] ${it.optString("text")}" }
    }

    @Synchronized
    fun exportJson(c: Context): String = JSONObject().put("type", "miku-lessons").put("v", 2).put("lessons", JSONArray(load(c))).toString()

    @Synchronized
    fun importJson(c: Context, text: String): Int {
        val root = try { JSONObject(text) } catch (_: Exception) { return -1 }
        if (root.optString("type") != "miku-lessons") return -1
        val arr = root.optJSONArray("lessons") ?: return -1
        var n = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            add(c, o.optString("app"), o.optString("text"), kindOf(o), o.optString("g"), o.optInt("n", 1), o.optInt("u"), o.optInt("b"), o.optLong("t", System.currentTimeMillis()))
            n++
        }
        return n
    }

    fun count(c: Context) = load(c).size

    fun stats(c: Context): String {
        val l = load(c)
        return "${l.size} (🎓 ${l.count { kindOf(it) == "user" }} · ✅ ${l.count { kindOf(it) == "ok" }} · ⚠ ${l.count { kindOf(it) == "fail" }})"
    }

    fun recent(c: Context, n: Int = 10): List<Pair<String, String>> =
        load(c).sortedByDescending { it.optLong("t") }.take(n).map { it.optString("app") to "${icon(it)} ${it.optString("text")}" }

    fun clear(c: Context) { sp(c).edit().clear().apply() }
}
