package com.miku.assistant

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Backup {
    private val PREFS = listOf("miku_prefs", "miku_rel", "miku_lessons", "miku_models")
    private val SECRET_KEYS = setOf("api_key", "key_profiles")

    fun full(c: Context, withKeys: Boolean): String {
        val root = JSONObject().put("type", "miku-backup").put("v", 1).put("time", System.currentTimeMillis())
        val prefs = JSONObject()
        for (name in PREFS) {
            val o = JSONObject()
            for ((k, v) in c.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                if (name == "miku_rel" && k == "left") continue
                if (!withKeys && k in SECRET_KEYS) continue
                val e = when (v) {
                    is Boolean -> JSONObject().put("t", "b").put("v", v)
                    is Int -> JSONObject().put("t", "i").put("v", v)
                    is Long -> JSONObject().put("t", "l").put("v", v)
                    is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", v)
                    is Set<*> -> JSONObject().put("t", "set").put("v", JSONArray(v.map { it.toString() }))
                    else -> continue
                }
                o.put(k, e)
            }
            prefs.put(name, o)
        }
        root.put("prefs", prefs)
        root.put("models", ModelPack.exportLibrary(c))
        root.put("voice", voiceFiles(c))
        return root.toString()
    }

    private fun voiceFiles(c: Context): JSONObject {
        val o = JSONObject()
        val j = File(c.filesDir, "custom_voice.json")
        if (j.exists()) o.put("custom_voice.json", Base64.encodeToString(j.readBytes(), Base64.NO_WRAP))
        File(c.filesDir, "voice_samples").listFiles()?.filter { it.isFile && it.length() < 4_000_000 }?.forEach {
            o.put("voice_samples/" + it.name, Base64.encodeToString(it.readBytes(), Base64.NO_WRAP))
        }
        return o
    }

    fun restore(c: Context, text: String): String? {
        val root = try { JSONObject(text) } catch (_: Exception) { return "Это не файл резервной копии." }
        if (root.optString("type") != "miku-backup") return "Это не файл резервной копии Мику."
        return try {
            val prefs = root.optJSONObject("prefs") ?: JSONObject()
            for (name in PREFS) {
                val o = prefs.optJSONObject(name) ?: continue
                val ed = c.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
                for (k in o.keys()) {
                    if (name == "miku_rel" && k == "left") continue
                        val e = o.optJSONObject(k) ?: continue
                    when (e.optString("t")) {
                        "b" -> ed.putBoolean(k, e.optBoolean("v"))
                        "i" -> ed.putInt(k, e.optInt("v"))
                        "l" -> ed.putLong(k, e.optLong("v"))
                        "f" -> ed.putFloat(k, e.optDouble("v").toFloat())
                        "s" -> ed.putString(k, e.optString("v"))
                        "set" -> {
                            val a = e.optJSONArray("v") ?: JSONArray()
                            ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet())
                        }
                    }
                }
                ed.commit()
            }
            val voice = root.optJSONObject("voice")
            if (voice != null) {
                File(c.filesDir, "voice_samples").mkdirs()
                for (k in voice.keys()) {
                    if (k != "custom_voice.json" && !k.startsWith("voice_samples/")) continue
                    val name = k.substringAfterLast('/')
                    if (name.isBlank() || name.contains("..")) continue
                    val target = if (k == "custom_voice.json") File(c.filesDir, k) else File(File(c.filesDir, "voice_samples"), name)
                    target.writeBytes(Base64.decode(voice.getString(k), Base64.DEFAULT))
                }
                VoiceEngine.init(c)
            }
            val models = root.optJSONObject("models")
            if (models != null) {
                val active = c.getSharedPreferences("miku_models", Context.MODE_PRIVATE).getString("active", "").orEmpty()
                ModelPack.importLibrary(c, models, active)
            }
            null
        } catch (e: Exception) { "Не удалось восстановить: ${e.message.orEmpty().take(80)}" }
    }
}
