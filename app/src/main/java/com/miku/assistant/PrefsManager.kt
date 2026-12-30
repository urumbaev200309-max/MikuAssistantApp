package com.miku.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class PrefsManager(context: Context) {
    private val prefs = context.getSharedPreferences("miku_prefs", Context.MODE_PRIVATE)

    var modulesInstalled: Set<String>
        get() = prefs.getStringSet("modules_on", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("modules_on", v).apply()
    var customModules: String
        get() = prefs.getString("modules_custom", "[]") ?: "[]"
        set(v) = prefs.edit().putString("modules_custom", v).apply()

    var provider: String
        get() = prefs.getString("provider", "gemini") ?: "gemini"
        set(v) = prefs.edit().putString("provider", v).apply()

    var apiKey: String
        get() = prefs.getString("api_key", "") ?: ""
        set(v) = prefs.edit().putString("api_key", v).apply()

    var customUrl: String
        get() = prefs.getString("custom_url", "https://openrouter.ai/api/v1/chat/completions") ?: ""
        set(v) = prefs.edit().putString("custom_url", v).apply()

    var modelName: String
        get() = prefs.getString("model_name", "gemini-2.5-flash-lite") ?: "gemini-2.5-flash-lite"
        set(v) = prefs.edit().putString("model_name", v).apply()

    // Несколько сохранённых профилей ключей (провайдер + ключ + модель)
    var keyProfilesRaw: String
        get() = prefs.getString("key_profiles", "[]") ?: "[]"
        set(v) = prefs.edit().putString("key_profiles", v).apply()

    fun keyProfiles(): List<KeyProfile> = KeyProfile.list(keyProfilesRaw)

    fun saveProfile(p: KeyProfile) {
        val l = keyProfiles().filter { it.name != p.name } + p
        keyProfilesRaw = KeyProfile.toRaw(l)
    }

    fun deleteProfile(name: String) { keyProfilesRaw = KeyProfile.toRaw(keyProfiles().filter { it.name != name }) }

    fun activateProfile(p: KeyProfile) { provider = p.provider; apiKey = p.key; customUrl = p.url; modelName = p.model }

    var personality: String
        get() = prefs.getString("personality", "Ты — дружелюбная, живая и остроумная пиксельная Хацунэ Мику, помощник на Android.") ?: ""
        set(v) = prefs.edit().putString("personality", v).apply()

    var quickNotes: String
        get() = prefs.getString("quick_notes", "") ?: ""
        set(v) = prefs.edit().putString("quick_notes", v).apply()

    var userNotes: String
        get() = prefs.getString("user_notes", "") ?: ""
        set(v) = prefs.edit().putString("user_notes", v).apply()

    var workMode: String
        get() = prefs.getString("work_mode", "agent") ?: "agent" // companion, assistant, agent
        set(v) = prefs.edit().putString("work_mode", v).apply()

    var powerMode: String
        get() = prefs.getString("power_mode", "balanced") ?: "balanced" // eco, balanced, live
        set(v) = prefs.edit().putString("power_mode", v).apply()

    var safeMode: Boolean
        get() = prefs.getBoolean("safe_mode", true)
        set(v) = prefs.edit().putBoolean("safe_mode", v).apply()

    var beepEnabled: Boolean
        get() = prefs.getBoolean("beep_enabled", true)
        set(v) = prefs.edit().putBoolean("beep_enabled", v).apply()

    var beepVolume: Int
        get() = prefs.getInt("beep_volume", 60)
        set(v) = prefs.edit().putInt("beep_volume", v).apply()

    var typeSpeedMs: Int
        get() = prefs.getInt("type_speed_ms", 28)
        set(v) = prefs.edit().putInt("type_speed_ms", v).apply()

    var themeMode: String
        get() = prefs.getString("theme_mode", "dark") ?: "dark"
        set(v) = prefs.edit().putString("theme_mode", v).apply()

    var volumeButtonSummon: Boolean
        get() = prefs.getBoolean("volume_btn_summon", true)
        set(v) = prefs.edit().putBoolean("volume_btn_summon", v).apply()

    var voiceLoop: Boolean
        get() = prefs.getBoolean("voice_loop", false)
        set(v) = prefs.edit().putBoolean("voice_loop", v).apply()

    var ttsEnabled: Boolean
        get() = prefs.getBoolean("tts_enabled", false)
        set(v) = prefs.edit().putBoolean("tts_enabled", v).apply()

    // Opt-in only: snapshots are never persisted unless the user enables this setting.
    var saveMikuMoments: Boolean
        get() = prefs.getBoolean("save_miku_moments", false)
        set(v) = prefs.edit().putBoolean("save_miku_moments", v).apply()

    // Сколько последних реплик диалога передавать модели (раньше было 6)
    var contextTurns: Int
        get() = prefs.getInt("context_turns", 40)
        set(v) = prefs.edit().putInt("context_turns", v.coerceIn(6, 120)).apply()

    // Не нажимать на экран по своей инициативе: сначала спросить
    var askFirst: Boolean
        get() = prefs.getBoolean("ask_first", true)
        set(v) = prefs.edit().putBoolean("ask_first", v).apply()

    // Дайджест уведомлений после разблокировки экрана
    var notifDigest: Boolean
        get() = prefs.getBoolean("notif_digest", true)
        set(v) = prefs.edit().putBoolean("notif_digest", v).apply()

    // Разрешить нейросети пересказывать уведомления (текст уходит выбранному провайдеру). Если выкл — только локальный пересказ.
    var notifAI: Boolean
        get() = prefs.getBoolean("notif_ai", true)
        set(v) = prefs.edit().putBoolean("notif_ai", v).apply()

    // Долгая память: короткие факты, которые Мику сама запоминает по ходу разговора
    fun addFact(fact: String) {
        val f = fact.trim().take(160)
        if (f.isBlank() || userNotes.contains(f)) return
        userNotes = (userNotes + "\n• " + f).trim().takeLast(2000)
    }

    /** Разрешить root-команды (только если телефон рутован и пользователь согласен). */
    var rootEnabled: Boolean
        get() = prefs.getBoolean("root_enabled", false)
        set(v) = prefs.edit().putBoolean("root_enabled", v).apply()

    var mascotGender: String
        get() = prefs.getString("mascot_gender", "auto") ?: "auto"
        set(v) = prefs.edit().putString("mascot_gender", v).apply()

    var mascotDismissed: Boolean
        get() = prefs.getBoolean("mascot_dismissed", false)
        set(v) = prefs.edit().putBoolean("mascot_dismissed", v).apply()

    fun wipeAll() { prefs.edit().clear().apply() }

    fun getHistory(): List<Pair<String, String>> {
        val raw = prefs.getString("chat_history", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val list = mutableListOf<Pair<String, String>>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            list.add(o.optString("role") to o.optString("text"))
        }
        return list
    }

    fun appendHistory(role: String, text: String) {
        val list = getHistory().toMutableList()
        list.add(role to text)
        val trimmed = list.takeLast(150)
        val arr = JSONArray()
        for ((r, t) in trimmed) {
            arr.put(JSONObject().put("role", r).put("text", t))
        }
        prefs.edit().putString("chat_history", arr.toString()).apply()
    }

    fun clearHistory() {
        prefs.edit().putString("chat_history", "[]").apply()
    }
}
