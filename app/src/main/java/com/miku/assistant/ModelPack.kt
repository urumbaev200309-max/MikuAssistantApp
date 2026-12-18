package com.miku.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.util.Base64
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Пользовательская модель: один JSON-файл со спрайтами (пиксельные строки или PNG в base64) и анимациями.
 * Формат описан в MODEL_FORMAT.md; AI_PROMPT можно отдать любой нейросети, чтобы она сгенерировала файл.
 */
object ModelPack {
    @Volatile var version = 0
    @Volatile var name: String? = null
    @Volatile var frames: Map<String, Bitmap> = emptyMap()
    @Volatile var anims: Map<String, MikuAnimator.Anim> = emptyMap()
    private val drawables = HashMap<String, BitmapDrawable>()
    val active: Boolean get() = frames.containsKey("idle")

    private fun file(ctx: Context) = File(ctx.filesDir, "custom_model.json")
    private fun libDir(ctx: Context) = File(ctx.filesDir, "models").also { it.mkdirs() }
    private fun idx(ctx: Context) = File(libDir(ctx), "index.json")

    class Saved(val id: String, val name: String)

    /** Все сохранённые модели: повторно загружать .json не нужно. */
    fun library(ctx: Context): List<Saved> = try {
        val o = JSONObject(if (idx(ctx).exists()) idx(ctx).readText() else "{}")
        o.keys().asSequence().map { Saved(it, o.optString(it)) }.filter { File(libDir(ctx), "$it.json").exists() }.toList().sortedBy { it.name.lowercase() }
    } catch (_: Exception) { emptyList() }

    fun activeId(ctx: Context): String = ctx.getSharedPreferences("miku_models", Context.MODE_PRIVATE).getString("active", "") ?: ""
    private fun setActive(ctx: Context, id: String) = ctx.getSharedPreferences("miku_models", Context.MODE_PRIVATE).edit().putString("active", id).apply()

    private fun saveToLibrary(ctx: Context, json: String, name: String): String {
        val id = (name.lowercase().replace(Regex("[^a-z0-9а-яё]+"), "_").trim('_').take(24).ifBlank { "model" }) + "_" + Integer.toHexString(json.hashCode())
        File(libDir(ctx), "$id.json").writeText(json)
        val o = try { JSONObject(if (idx(ctx).exists()) idx(ctx).readText() else "{}") } catch (_: Exception) { JSONObject() }
        o.put(id, name); idx(ctx).writeText(o.toString())
        return id
    }

    /** Переключиться на сохранённую модель. @return null — успех. */
    fun activate(ctx: Context, id: String): String? = try {
        val txt = File(libDir(ctx), "$id.json").readText()
        val parsed = parse(txt); file(ctx).writeText(txt); swap(parsed); setActive(ctx, id); null
    } catch (e: Exception) { "Не удалось открыть модель: ${e.message?.take(80)}" }

    fun removeSaved(ctx: Context, id: String) {
        File(libDir(ctx), "$id.json").delete()
        try { val o = JSONObject(idx(ctx).readText()); o.remove(id); idx(ctx).writeText(o.toString()) } catch (_: Exception) {}
        if (activeId(ctx) == id) { setActive(ctx, ""); reset(ctx) }
    }

    /** Самый частый яркий цвет кадра idle — основа цветовой гаммы приложения. */
    fun dominantColor(): Int? {
        val b = frames["idle"] ?: return null
        val counts = HashMap<Int, Int>()
        val step = maxOf(1, minOf(b.width, b.height) / 48)
        val hsv = FloatArray(3)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val c = b.getPixel(x, y)
                if (Color.alpha(c) >= 200) {
                    Color.colorToHSV(c, hsv)
                    if (hsv[2] >= 0.3f && hsv[1] >= 0.18f) {
                        val key = Color.rgb(Color.red(c) and 0xF0, Color.green(c) and 0xF0, Color.blue(c) and 0xF0)
                        counts[key] = (counts[key] ?: 0) + 1
                    }
                }
                x += step
            }
            y += step
        }
        return counts.maxByOrNull { it.value }?.key
    }

    fun drawableFor(ctx: Context, frame: String): BitmapDrawable? {
        val bmp = frames[frame] ?: frames["idle"] ?: return null
        val key = if (frames.containsKey(frame)) frame else "idle"
        return drawables.getOrPut(key) { BitmapDrawable(ctx.resources, bmp).apply { isFilterBitmap = false } }
    }

    /** Загружает сохранённую модель при старте. */
    fun load(ctx: Context) {
        val id = activeId(ctx)
        val f = file(ctx).takeIf { it.exists() } ?: File(libDir(ctx), "$id.json").takeIf { id.isNotBlank() && it.exists() } ?: return
        try {
            val txt = f.readText(); val p = parse(txt); swap(p)
            if (f != file(ctx)) file(ctx).writeText(txt)
            if (activeId(ctx).isBlank() || !File(libDir(ctx), activeId(ctx) + ".json").exists()) setActive(ctx, saveToLibrary(ctx, txt, p.name ?: "Модель"))
        } catch (_: Exception) { reset(ctx) }
    }

    /** @return null — успех, иначе текст ошибки для пользователя. */
    fun install(ctx: Context, json: String): String? {
        if (json.length > 6_000_000) return "Файл слишком большой (максимум ~6 МБ)."
        return try {
            val parsed = parse(json)
            file(ctx).writeText(json)
            swap(parsed)
            setActive(ctx, saveToLibrary(ctx, json, parsed.name ?: "Модель"))
            null
        } catch (e: IllegalArgumentException) { e.message ?: "Неверный формат модели." }
        catch (e: Exception) { "Не удалось прочитать файл: ${e.message?.take(80)}" }
    }

    fun exportLibrary(ctx: Context): JSONObject {
        val o = JSONObject()
        for (m in library(ctx)) o.put(m.id, JSONObject().put("name", m.name).put("json", File(libDir(ctx), "${m.id}.json").readText()))
        return o
    }

    fun importLibrary(ctx: Context, models: JSONObject, active: String) {
        val index = try { JSONObject(if (idx(ctx).exists()) idx(ctx).readText() else "{}") } catch (_: Exception) { JSONObject() }
        for (id in models.keys()) {
            val m = models.optJSONObject(id) ?: continue
            val safe = id.replace(Regex("[^A-Za-z0-9а-яёА-ЯЁ_-]"), "_")
            File(libDir(ctx), "$safe.json").writeText(m.optString("json"))
            index.put(safe, m.optString("name", safe))
        }
        idx(ctx).writeText(index.toString())
        if (active.isNotBlank() && File(libDir(ctx), "$active.json").exists()) activate(ctx, active) else load(ctx)
    }

    fun reset(ctx: Context) {
        file(ctx).delete(); setActive(ctx, "")
        swap(Parsed(null, emptyMap(), emptyMap()))
    }

    class Parsed(val name: String?, val frames: Map<String, Bitmap>, val anims: Map<String, MikuAnimator.Anim>)

    private fun swap(p: Parsed) {
        drawables.clear()
        name = p.name; frames = p.frames; anims = p.anims
        version++
    }

    private fun parse(json: String): Parsed {
        val root = try { JSONObject(json) } catch (_: Exception) { throw IllegalArgumentException("Это не JSON-файл.") }
        if (root.optString("format") != "miku-model") throw IllegalArgumentException("Нет поля \"format\": \"miku-model\".")
        val fr = root.optJSONObject("frames") ?: throw IllegalArgumentException("Нет блока \"frames\".")
        if (fr.length() > 150) throw IllegalArgumentException("Слишком много кадров (максимум 150).")
        val scale = root.optInt("scale", 8).coerceIn(1, 16)
        val pal = HashMap<Char, Int>()
        root.optJSONObject("palette")?.let { pj ->
            for (k in pj.keys()) if (k.length == 1) try { pal[k[0]] = Color.parseColor(pj.getString(k)) } catch (_: Exception) {
                throw IllegalArgumentException("Неверный цвет в палитре: ${pj.optString(k)}")
            }
        }
        val bitmaps = HashMap<String, Bitmap>()
        for (key in fr.keys()) {
            val v = fr.get(key)
            bitmaps[key] = when {
                v is JSONObject && v.has("png") -> {
                    val bytes = try { Base64.decode(v.getString("png").substringAfter("base64,"), Base64.DEFAULT) } catch (_: Exception) { throw IllegalArgumentException("Кадр «$key»: плохой base64.") }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also {
                        if (it.width > 1024 || it.height > 1024) throw IllegalArgumentException("Кадр «$key» больше 1024 px.")
                    } ?: throw IllegalArgumentException("Кадр «$key»: не удалось прочитать PNG.")
                }
                v is org.json.JSONArray -> {
                    val h = v.length()
                    if (h == 0 || h > 128) throw IllegalArgumentException("Кадр «$key»: высота 1–128 строк.")
                    val w = v.getString(0).length
                    if (w == 0 || w > 128) throw IllegalArgumentException("Кадр «$key»: ширина 1–128.")
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    for (y in 0 until h) {
                        val row = v.getString(y)
                        for (x in 0 until w) {
                            val ch = row.getOrElse(x) { '.' }
                            bmp.setPixel(x, y, if (ch == '.' || ch == ' ') 0 else pal[ch] ?: throw IllegalArgumentException("Кадр «$key»: символа '$ch' нет в палитре."))
                        }
                    }
                    Bitmap.createScaledBitmap(bmp, w * scale, h * scale, false)
                }
                else -> throw IllegalArgumentException("Кадр «$key»: нужен массив строк или {\"png\": \"...\"}.")
            }
        }
        if (!bitmaps.containsKey("idle")) throw IllegalArgumentException("Обязателен кадр \"idle\".")
        val anims = HashMap<String, MikuAnimator.Anim>()
        root.optJSONObject("animations")?.let { aj ->
            for (id in aj.keys()) {
                val a = aj.getJSONObject(id)
                val fa = a.optJSONArray("frames") ?: continue
                val list = ArrayList<MikuAnimator.Fr>()
                for (i in 0 until fa.length()) {
                    val e = fa.getJSONArray(i)
                    list.add(MikuAnimator.Fr(e.getString(0), e.optLong(1, 300L).coerceIn(30L, 5000L)))
                }
                if (list.isEmpty()) continue
                val m = a.optJSONObject("motion") ?: JSONObject()
                val bobY = m.optDouble("bobY", 0.0).toFloat(); val bobHz = m.optDouble("bobHz", 0.5).toFloat()
                val rot = m.optDouble("rotate", 0.0).toFloat(); val rotHz = m.optDouble("rotateHz", 0.5).toFloat()
                val swayX = m.optDouble("swayX", 0.0).toFloat(); val hop = m.optDouble("hop", 0.0).toFloat()
                val hopHz = m.optDouble("hopHz", 1.0).toFloat(); val squash = m.optDouble("squash", 0.0).toFloat()
                val tilt = m.optDouble("tilt", 0.0).toFloat()
                val two = 2f * PI.toFloat()
                anims[id] = MikuAnimator.Anim(id, list, a.optBoolean("loop", true), a.optDouble("speed", 1.0).toFloat().coerceIn(0.2f, 4f)) { t, o ->
                    o.dy = -bobY * sin(two * bobHz * t) - hop * abs(sin(PI.toFloat() * hopHz * t))
                    o.rot = rot * sin(two * rotHz * t) + tilt
                    o.dx = swayX * sin(two * rotHz * t)
                    o.sy = 1f + squash * sin(two * bobHz * t); o.sx = 1f - squash * sin(two * bobHz * t)
                }
            }
        }
        return Parsed(root.optString("name", "Моя модель").take(40), bitmaps, anims)
    }

    const val AI_PROMPT = """Создай файл модели для приложения Miku AI Помощник: один валидный JSON, без пояснений и без markdown — только JSON.
Персонаж: <ОПИШИ СВОЕГО ПЕРСОНАЖА>. Стиль: пиксель-арт, 24x24 пикселя на кадр.

Формат:
{
 "format": "miku-model", "version": 1, "name": "Имя",
 "scale": 8,
 "palette": {"1":"#000000","2":"#FFB74D","3":"#FFFFFF"},
 "frames": {
   "idle": ["........", "...11...", ...],   // КАЖДЫЙ кадр — массив строк одинаковой длины; '.' = прозрачный; символы — ключи палитры
   "idle2": [...], "blink": [...], "talk1": [...], "talk2": [...], "walk1": [...], "walk2": [...],
   "happy": [...], "think1": [...], "sleep": [...], "surprised": [...], "sad": [...], "love1": [...], "dance1": [...], "dance2": [...]
 },
 "animations": {
   "idle":  {"loop": true,  "frames": [["idle",450],["idle2",350]], "motion": {"bobY":1.2,"bobHz":0.5,"squash":0.01}},
   "walk":  {"loop": true,  "frames": [["walk1",130],["walk2",130]], "motion": {"bobY":2,"bobHz":4,"rotate":3,"rotateHz":2}},
   "talk":  {"loop": true,  "frames": [["idle",100],["talk1",120],["talk2",120]]},
   "think": {"loop": true,  "frames": [["think1",500]]}
 }
}
Правила: обязателен кадр "idle". Все кадры одного размера (до 64x64). Имена анимаций, которые приложение использует: idle, blink, talk, walk, run, think, happy, hop, cheer, laugh, wave, dance, dance_fast, surprised, held, sleep, yawn, love, pet, shy, wink, sparkle, sad, angry. Если анимации нет — приложение само подвигает кадр "idle". motion (все поля необязательны): bobY, bobHz (покачивание), rotate, rotateHz (наклон), swayX (качание вбок), hop, hopHz (прыжки), squash (сжатие), tilt (постоянный наклон). Нарисуй минимум 10 кадров."""
}
