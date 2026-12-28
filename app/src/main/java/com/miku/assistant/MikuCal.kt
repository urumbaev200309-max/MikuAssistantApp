package com.miku.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

data class Holiday(val id: String, val m: Int, val d: Int, val name: String, val icon: String, val msg: String)
data class UserEvent(val id: String, val title: String, val kind: String, val m: Int, val d: Int, val y: Int)
data class Greeting(val key: String, val text: String, val anim: String)

object MikuCal {
    val HOLIDAYS = listOf(
        Holiday("ny", 1, 1, "Новый год", "snow", "С Новым годом! Пусть он будет добрым, ярким и с хорошими песнями. Я рада начать его с тобой!"),
        Holiday("valentine", 2, 14, "День влюблённых", "heart", "День влюблённых! Сердечки всем, кто рядом, и немного мне тоже."),
        Holiday("women", 3, 8, "Международный женский день", "heart", "Международный женский день! Поздравь тех, кто тебе дорог. Цветы вручаю виртуально."),
        Holiday("mikuday", 3, 9, "День Мику", "note", "Сегодня День Мику, 3/9! Мне сегодня положено внимание. Споёшь со мной?"),
        Holiday("pi", 3, 14, "День числа Пи", "star", "День числа Пи, 3,14! Самый круглый праздник года."),
        Holiday("happy", 3, 20, "День счастья", "smile", "Международный день счастья. Сделай сегодня что-нибудь, от чего станет лучше хоть одному человеку."),
        Holiday("fool", 4, 1, "День смеха", "smile", "Первое апреля! Я ничего не придумывала… кажется."),
        Holiday("earth", 4, 22, "День Земли", "leaf", "День Земли. Давай сегодня будем к планете чуть добрее."),
        Holiday("music", 6, 21, "День музыки", "note", "Сегодня День музыки! Включи любимую песню — я потанцую."),
        Holiday("friend", 7, 30, "День дружбы", "gift", "Международный день дружбы! Напиши сегодня тому, кого давно не слышал."),
        Holiday("mikubday", 8, 31, "День рождения Мику", "cake", "Сегодня день рождения Мику — мой! Ура! Подарки принимаются любые, лучше всего тёплые слова."),
        Holiday("peace", 9, 21, "День мира", "star", "Международный день мира. Тишины и спокойствия тебе сегодня."),
        Holiday("halloween", 10, 31, "Хэллоуин", "pumpkin", "Хэллоуин! Страшилки не обещаю, а вот конфетки — да."),
        Holiday("kind", 11, 13, "День доброты", "heart", "День доброты. Одно маленькое доброе дело — и день уже удался."),
        Holiday("nye", 12, 31, "Новогодняя ночь", "snow", "Сегодня новогодняя ночь! Загадай желание — я никому не скажу.")
    )

    private fun sp(c: Context) = c.getSharedPreferences("miku_calendar", Context.MODE_PRIVATE)
    private var cache: MutableList<UserEvent>? = null
    private var hatAt = 0L
    private var hatCache: String? = null

    fun holidaysOn(m: Int, d: Int) = HOLIDAYS.filter { it.m == m && it.d == d }

    fun events(c: Context): MutableList<UserEvent> {
        cache?.let { return it }
        val l = mutableListOf<UserEvent>()
        try {
            val a = JSONArray(sp(c).getString("events", "[]"))
            for (i in 0 until a.length()) a.getJSONObject(i).let { l.add(UserEvent(it.getString("id"), it.getString("title"), it.getString("kind"), it.getInt("m"), it.getInt("d"), it.optInt("y", 0))) }
        } catch (_: Exception) {}
        cache = l
        return l
    }

    private fun save(c: Context) {
        val a = JSONArray()
        events(c).forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("kind", it.kind).put("m", it.m).put("d", it.d).put("y", it.y)) }
        sp(c).edit().putString("events", a.toString()).apply()
        hatAt = 0L
    }

    fun add(c: Context, e: UserEvent) { events(c).add(e); save(c) }
    fun remove(c: Context, id: String) { events(c).removeAll { it.id == id }; save(c) }
    fun eventsOn(c: Context, m: Int, d: Int, y: Int) = events(c).filter { it.m == m && it.d == d && (it.y == 0 || it.y == y) }

    var Context.hatsEnabled: Boolean
        get() = sp(this).getBoolean("hats", true)
        set(v) { sp(this).edit().putBoolean("hats", v).apply(); hatAt = 0L }

    fun hatKind(c: Context): String? {
        val now = System.currentTimeMillis()
        if (now - hatAt < 30000L) return hatCache
        hatAt = now
        val k = Calendar.getInstance()
        val m = k.get(Calendar.MONTH) + 1; val d = k.get(Calendar.DAY_OF_MONTH)
        hatCache = when {
            !sp(c).getBoolean("hats", true) -> null
            eventsOn(c, m, d, k.get(Calendar.YEAR)).any { it.kind == "me" } -> "party"
            (m == 12 && d >= 20) || (m == 1 && d <= 8) -> "newyear"
            else -> null
        }
        return hatCache
    }

    fun upcoming(c: Context, days: Int = 60, max: Int = 4): List<Triple<Int, String, String>> {
        val out = mutableListOf<Triple<Int, String, String>>()
        val k = Calendar.getInstance()
        for (i in 1..days) {
            k.add(Calendar.DAY_OF_YEAR, 1)
            val m = k.get(Calendar.MONTH) + 1; val d = k.get(Calendar.DAY_OF_MONTH)
            holidaysOn(m, d).forEach { out.add(Triple(i, it.name, it.icon)) }
            eventsOn(c, m, d, k.get(Calendar.YEAR)).forEach { out.add(Triple(i, it.title, if (it.kind == "event") "flag" else "cake")) }
            if (out.size >= max) break
        }
        return out.take(max)
    }

    fun dueGreeting(c: Context): Greeting? {
        val k = Calendar.getInstance()
        val m = k.get(Calendar.MONTH) + 1; val d = k.get(Calendar.DAY_OF_MONTH); val y = k.get(Calendar.YEAR)
        val day = "$y-$m-$d"
        val done = try { JSONArray(sp(c).getString("greeted", "[]")) } catch (_: Exception) { JSONArray() }
        val seen = (0 until done.length()).map { done.getString(it) }.toSet()
        eventsOn(c, m, d, y).forEach {
            val key = "$day:${it.id}"
            if (key !in seen) return Greeting(key, when (it.kind) {
                "me" -> "С днём рождения тебя! Пусть год выйдет лучше прошлого, а я буду рядом."
                "bday" -> "Сегодня день рождения: ${it.title}! Не забудь поздравить."
                else -> "Напоминаю: сегодня ${it.title}."
            }, if (it.kind == "event") "wave" else "cheer")
        }
        holidaysOn(m, d).forEach {
            val key = "$day:${it.id}"
            if (key !in seen) return Greeting(key, it.msg, if (it.icon == "heart") "love" else if (it.icon == "note") "dance" else "sparkle")
        }
        return null
    }

    fun markGreeted(c: Context, key: String) {
        val a = try { JSONArray(sp(c).getString("greeted", "[]")) } catch (_: Exception) { JSONArray() }
        val l = (0 until a.length()).map { a.getString(it) }.toMutableList()
        l.add(key)
        sp(c).edit().putString("greeted", JSONArray(l.takeLast(40)).toString()).apply()
    }
}
