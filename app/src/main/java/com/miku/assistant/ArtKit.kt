package com.miku.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Path
import android.graphics.Point
import android.graphics.PointF
import android.os.Build
import android.view.Display
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

object ArtKit {
    const val GUIDE = """• Ibis Paint X: внизу панель инструментов — кисть (тап по активной кисти открывает список: dip pen/перо для контура, felt pen/маркер для линий, карандаш, акварель, аэрограф для мягких теней), ластик, заливка-ведро, слои, круг цвета; сверху — undo/redo. Под кистью ползунки «размер» и «прозрачность». В диалоге цвета — ползунки H/S/B и палитра. Каждый инструмент и ползунок найди ОДИН раз в paint_setup: tools (pen, brush, airbrush, watercolor, pencil, fill, eraser, undo, redo, layer_add, eyedropper), sizes, sliders:{"size":{"x":ручкаX,"y":ручкаY,"x0":началоX,"y0":началоY,"x2":конецX,"y2":конецY},"opacity":{...},"hue":{...},"sat":{...},"bri":{...}}. Если есть ползунки hue/sat/bri — любой цвет в слое ставится точно, иначе ближайший из палитры. Поля слоя: tool, color, size (small/medium/large) или size_px 0..1, opacity 0..1, new_layer:true, strokes/shapes/fill_points. undo: {"tool":"undo","count":2}. Как рисует человек: новый слой → лёгкий набросок (opacity 0.3, size small) → новый слой с чистым контуром pen (одним плавным штрихом на линию, концы линий не наползают) → новый слой под контуром: заливка базовыми цветами → тени (тот же цвет темнее и холоднее, opacity 0.5, штриховка fill+angle) → блики светлее → мелкие детали тонкой кистью. Ластик: size small, opacity 1, только по ошибочному штриху (shapes/strokes по его линии), никогда широкими махами; после ластика проверь скриншот. Обводка референса: trace(setup={"ref":[l,t,r,b] область референса на экране 0..1000 или "path":"/путь/к/картинке","detail":1..5,"fill":true,"color":"#000000","size":"small","tool":"pen"}) — приложение само находит контуры и обводит, затем заливает цвета палитры; потом доработай детали через paint."""

    class Slider(val hx: Int, val hy: Int, val lo: Point, val hi: Point)

    @Volatile var sliders: Map<String, Slider> = emptyMap()
    private val level = HashMap<String, Float>()

    fun readSetup(j: JSONObject) {
        val m = HashMap<String, Slider>()
        j.optJSONObject("sliders")?.let { s ->
            for (k in s.keys()) s.optJSONObject(k)?.let { o ->
                if (o.has("x") && o.has("y") && o.has("x0") && o.has("y0") && o.has("x2") && o.has("y2"))
                    m[k.lowercase()] = Slider(o.optInt("x"), o.optInt("y"), Point(o.optInt("x0"), o.optInt("y0")), Point(o.optInt("x2"), o.optInt("y2")))
            }
        }
        sliders = m
        level.clear()
        for ((k, s) in m) {
            val dx = (s.hi.x - s.lo.x).toFloat(); val dy = (s.hi.y - s.lo.y).toFloat()
            val d = dx * dx + dy * dy
            level[k] = if (d <= 0f) 0f else (((s.hx - s.lo.x) * dx + (s.hy - s.lo.y) * dy) / d).coerceIn(0f, 1f)
        }
    }

    fun setSlider(acc: AssistantAccessibilityService, name: String, f: Float) {
        val s = sliders[name] ?: return
        val t = f.coerceIn(0f, 1f)
        val cur = level[name] ?: 0f
        if (abs(cur - t) < 0.025f) return
        fun at(v: Float) = Point((s.lo.x + (s.hi.x - s.lo.x) * v).toInt(), (s.lo.y + (s.hi.y - s.lo.y) * v).toInt())
        val a = at(cur); val b = at(t)
        acc.swipeOrDrag(a.x, a.y, b.x, b.y, 380L)
        Thread.sleep(460)
        level[name] = t
    }

    fun hasHsb() = sliders.containsKey("hue") && sliders.containsKey("sat") && sliders.containsKey("bri")

    fun setColor(acc: AssistantAccessibilityService, c: Int) {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        setSlider(acc, "hue", hsv[0] / 360f)
        setSlider(acc, "sat", hsv[1])
        setSlider(acc, "bri", hsv[2])
    }

    private fun chaikin(p: List<PointF>, n: Int): List<PointF> {
        var a = p
        repeat(n) {
            if (a.size < 3) return a
            val o = ArrayList<PointF>()
            o.add(a.first())
            for (i in 0 until a.size - 1) {
                o.add(PointF(a[i].x * 0.75f + a[i + 1].x * 0.25f, a[i].y * 0.75f + a[i + 1].y * 0.25f))
                o.add(PointF(a[i].x * 0.25f + a[i + 1].x * 0.75f, a[i].y * 0.25f + a[i + 1].y * 0.75f))
            }
            o.add(a.last())
            a = o
        }
        return a
    }

    private fun resample(p: List<PointF>, step: Float): List<PointF> {
        if (p.size < 2) return p
        val o = ArrayList<PointF>()
        o.add(p.first())
        var acc = 0f
        for (i in 1 until p.size) {
            val d = hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
            acc += d
            if (acc >= step) { o.add(p[i]); acc = 0f }
        }
        if (o.last() != p.last()) o.add(p.last())
        return o
    }

    private fun dispatchWait(acc: AssistantAccessibilityService, sd: GestureDescription.StrokeDescription, ms: Long): Boolean {
        val latch = CountDownLatch(1)
        var done = false
        val ok = acc.dispatchGesture(GestureDescription.Builder().addStroke(sd).build(), object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(g: GestureDescription?) { done = true; latch.countDown() }
            override fun onCancelled(g: GestureDescription?) { latch.countDown() }
        }, null)
        if (!ok) return false
        latch.await(ms + 600L, TimeUnit.MILLISECONDS)
        return done
    }

    private fun stroke(acc: AssistantAccessibilityService, p: List<PointF>, slow: Double): Boolean {
        var len = 0f
        for (i in 1 until p.size) len += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y)
        val total = (len / 1.05 * slow).toLong().coerceIn(180L, 3400L)
        val n = p.size
        val cut = if (n >= 9) listOf(0, n / 6, n - 1 - n / 6, n - 1) else listOf(0, n - 1)
        val w = if (cut.size == 4) listOf(0.32, 0.36, 0.32) else listOf(1.0)
        var prev: GestureDescription.StrokeDescription? = null
        for (i in 0 until cut.size - 1) {
            val path = Path().apply {
                moveTo(p[cut[i]].x, p[cut[i]].y)
                for (k in cut[i] + 1..cut[i + 1]) lineTo(p[k].x, p[k].y)
            }
            val last = i == cut.size - 2
            val d = max(40L, (total * w[i]).toLong())
            val sd = if (prev == null) GestureDescription.StrokeDescription(path, 0, d, !last) else prev.continueStroke(path, 0, d, !last)
            prev = sd
            if (!dispatchWait(acc, sd, d)) return false
        }
        return true
    }

    fun paintStrokes(acc: AssistantAccessibilityService, strokes: List<List<Pair<Int, Int>>>, tool: String, cancelled: () -> Boolean): Boolean {
        val slow = when (tool) { "eraser" -> 1.8; "pen", "dip", "pencil" -> 1.15; else -> 0.95 }
        var ok = false
        for (raw in strokes) {
            if (cancelled()) break
            if (raw.size < 2) continue
            val p = resample(chaikin(raw.map { PointF(it.first.toFloat(), it.second.toFloat()) }, 2), 7f)
            if (p.size < 2) continue
            if (stroke(acc, p, slow)) ok = true
            Thread.sleep(70)
        }
        return ok
    }

    fun shot(acc: AssistantAccessibilityService): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        var out: Bitmap? = null
        val latch = CountDownLatch(1)
        acc.takeScreenshot(Display.DEFAULT_DISPLAY, acc.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(s: AccessibilityService.ScreenshotResult) {
                try {
                    val hw = s.hardwareBuffer
                    out = Bitmap.wrapHardwareBuffer(hw, s.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    hw.close()
                } catch (_: Exception) {
                } finally { latch.countDown() }
            }
            override fun onFailure(e: Int) { latch.countDown() }
        })
        latch.await(2500, TimeUnit.MILLISECONDS)
        return out
    }

    private fun thin(g: BooleanArray, w: Int, h: Int) {
        fun v(x: Int, y: Int) = if (x < 0 || y < 0 || x >= w || y >= h) 0 else if (g[y * w + x]) 1 else 0
        var changed = true
        var guard = 0
        while (changed && guard++ < 14) {
            changed = false
            for (pass in 0..1) {
                val del = ArrayList<Int>()
                for (y in 1 until h - 1) for (x in 1 until w - 1) {
                    if (!g[y * w + x]) continue
                    val p2 = v(x, y - 1); val p3 = v(x + 1, y - 1); val p4 = v(x + 1, y); val p5 = v(x + 1, y + 1)
                    val p6 = v(x, y + 1); val p7 = v(x - 1, y + 1); val p8 = v(x - 1, y); val p9 = v(x - 1, y - 1)
                    val b = p2 + p3 + p4 + p5 + p6 + p7 + p8 + p9
                    if (b < 2 || b > 6) continue
                    val seq = intArrayOf(p2, p3, p4, p5, p6, p7, p8, p9, p2)
                    var a = 0
                    for (i in 0 until 8) if (seq[i] == 0 && seq[i + 1] == 1) a++
                    if (a != 1) continue
                    val ok = if (pass == 0) (p2 * p4 * p6 == 0 && p4 * p6 * p8 == 0) else (p2 * p4 * p8 == 0 && p2 * p6 * p8 == 0)
                    if (ok) del.add(y * w + x)
                }
                if (del.isNotEmpty()) { changed = true; for (i in del) g[i] = false }
            }
        }
    }

    private fun dp(p: List<PointF>, eps: Float): List<PointF> {
        if (p.size < 3) return p
        var idx = 0; var md = 0f
        val a = p.first(); val b = p.last()
        val dx = b.x - a.x; val dy = b.y - a.y; val L = hypot(dx, dy)
        for (i in 1 until p.size - 1) {
            val d = if (L == 0f) hypot(p[i].x - a.x, p[i].y - a.y) else abs(dy * p[i].x - dx * p[i].y + b.x * a.y - b.y * a.x) / L
            if (d > md) { md = d; idx = i }
        }
        return if (md > eps) dp(p.subList(0, idx + 1), eps).dropLast(1) + dp(p.subList(idx, p.size), eps) else listOf(a, b)
    }

    private fun walk(g: BooleanArray, w: Int, h: Int): List<List<PointF>> {
        val seen = BooleanArray(w * h)
        val nb = arrayOf(intArrayOf(1, 0), intArrayOf(0, 1), intArrayOf(-1, 0), intArrayOf(0, -1), intArrayOf(1, 1), intArrayOf(-1, 1), intArrayOf(-1, -1), intArrayOf(1, -1))
        fun deg(x: Int, y: Int): Int { var c = 0; for (d in nb) { val nx = x + d[0]; val ny = y + d[1]; if (nx in 0 until w && ny in 0 until h && g[ny * w + nx]) c++ }; return c }
        val res = ArrayList<List<PointF>>()
        fun go(sx: Int, sy: Int) {
            val path = ArrayList<PointF>()
            var x = sx; var y = sy
            while (true) {
                seen[y * w + x] = true
                path.add(PointF(x.toFloat(), y.toFloat()))
                var nx = -1; var ny = -1
                for (d in nb) { val tx = x + d[0]; val ty = y + d[1]; if (tx in 0 until w && ty in 0 until h && g[ty * w + tx] && !seen[ty * w + tx]) { nx = tx; ny = ty; break } }
                if (nx < 0) break
                x = nx; y = ny
            }
            if (path.size >= 2) res.add(path)
        }
        for (y in 0 until h) for (x in 0 until w) if (g[y * w + x] && !seen[y * w + x] && deg(x, y) == 1) go(x, y)
        for (y in 0 until h) for (x in 0 until w) if (g[y * w + x] && !seen[y * w + x]) go(x, y)
        return res
    }

    private fun order(s: List<List<PointF>>): List<List<PointF>> {
        val left = s.toMutableList(); val out = ArrayList<List<PointF>>()
        var cur = PointF(0f, 0f)
        while (left.isNotEmpty()) {
            var bi = 0; var bd = Float.MAX_VALUE; var rev = false
            for ((i, p) in left.withIndex()) {
                val d1 = hypot(p.first().x - cur.x, p.first().y - cur.y); val d2 = hypot(p.last().x - cur.x, p.last().y - cur.y)
                if (d1 < bd) { bd = d1; bi = i; rev = false }
                if (d2 < bd) { bd = d2; bi = i; rev = true }
            }
            val p = left.removeAt(bi).let { if (rev) it.reversed() else it }
            out.add(p); cur = p.last()
        }
        return out
    }

    fun trace(acc: AssistantAccessibilityService, j: JSONObject, shotBmp: Bitmap?, cancelled: () -> Boolean): Int {
        val su = Painter.setup
        val host = MikuCanvasHost.view
        val cv = if (host != null) DrawCompiler.Canvas(0, 0, host.width, host.height) else (su?.canvas ?: return -1)
        val path = j.optString("path")
        val src = (if (path.isNotBlank()) BitmapFactory.decodeFile(path) else (if (host != null) MikuCanvasHost.ref else null) ?: shotBmp) ?: return 0
        if (host != null) return host.paintReference(src, j.optInt("colors", 0), j.optInt("detail", 3).coerceIn(1, 5), cancelled)
        val ref = j.optJSONArray("ref")
        val bx0: Int; val by0: Int; val bx1: Int; val by1: Int
        if (path.isBlank() && host == null && ref != null && ref.length() == 4) {
            bx0 = (src.width * ref.optDouble(0) / 1000).toInt().coerceIn(0, src.width - 2); by0 = (src.height * ref.optDouble(1) / 1000).toInt().coerceIn(0, src.height - 2)
            bx1 = (src.width * ref.optDouble(2) / 1000).toInt().coerceIn(bx0 + 1, src.width); by1 = (src.height * ref.optDouble(3) / 1000).toInt().coerceIn(by0 + 1, src.height)
        } else { bx0 = 0; by0 = 0; bx1 = src.width; by1 = src.height }
        val detail = j.optInt("detail", 3).coerceIn(1, 5)
        val gw = 90 + detail * 30
        val gh = max(8, ((by1 - by0).toDouble() / (bx1 - bx0) * gw).toInt())
        val small = Bitmap.createScaledBitmap(Bitmap.createBitmap(src, bx0, by0, bx1 - bx0, by1 - by0), gw, gh, true)
        val px = IntArray(gw * gh); small.getPixels(px, 0, gw, 0, 0, gw, gh)
        val lum = FloatArray(gw * gh) { val c = px[it]; 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c) }
        val bl = FloatArray(gw * gh)
        for (y in 1 until gh - 1) for (x in 1 until gw - 1) {
            var s = 0f
            for (dy in -1..1) for (dx in -1..1) s += lum[(y + dy) * gw + x + dx]
            bl[y * gw + x] = s / 9f
        }
        val mag = FloatArray(gw * gh)
        var sum = 0f; var sq = 0f; var cnt = 0
        for (y in 1 until gh - 1) for (x in 1 until gw - 1) {
            val gx = -bl[(y - 1) * gw + x - 1] - 2 * bl[y * gw + x - 1] - bl[(y + 1) * gw + x - 1] + bl[(y - 1) * gw + x + 1] + 2 * bl[y * gw + x + 1] + bl[(y + 1) * gw + x + 1]
            val gy = -bl[(y - 1) * gw + x - 1] - 2 * bl[(y - 1) * gw + x] - bl[(y - 1) * gw + x + 1] + bl[(y + 1) * gw + x - 1] + 2 * bl[(y + 1) * gw + x] + bl[(y + 1) * gw + x + 1]
            val m = sqrt(gx * gx + gy * gy)
            mag[y * gw + x] = m; sum += m; sq += m * m; cnt++
        }
        val mean = sum / max(1, cnt); val sd = sqrt(max(0f, sq / max(1, cnt) - mean * mean))
        val thr = mean + (1.5f - 0.2f * detail) * sd
        val edge = BooleanArray(gw * gh) { mag[it] > thr }
        thin(edge, gw, gh)
        val minLen = if (detail >= 4) 4 else 7
        val raw = walk(edge, gw, gh).map { dp(it, 0.9f) }.filter { p ->
            var l = 0f; for (i in 1 until p.size) l += hypot(p[i].x - p[i - 1].x, p[i].y - p[i - 1].y); l >= minLen
        }.sortedByDescending { it.size }.take(40 + detail * 15)
        val cwp = (cv.r - cv.l).toFloat(); val chp = (cv.b - cv.t).toFloat()
        val sc = min(cwp / gw, chp / gh)
        val ox = (cwp - gw * sc) / 2f; val oy = (chp - gh * sc) / 2f
        fun nx(x: Float) = ((ox + x * sc) / cwp * 1000f).toInt().coerceIn(0, 1000)
        fun ny(y: Float) = ((oy + y * sc) / chp * 1000f).toInt().coerceIn(0, 1000)
        val strokes = JSONArray()
        for (p in order(raw)) { val a = JSONArray(); for (q in p) a.put(JSONArray().put(nx(q.x)).put(ny(q.y))); strokes.put(a) }
        val layers = JSONArray()
        layers.put(JSONObject().put("tool", j.optString("tool", "pen")).put("color", j.optString("color", "#000000")).put("size", j.optString("size", "small")).put("strokes", strokes))
        val pal = su?.palette ?: emptyList()
        if (j.optBoolean("fill", false) && (pal.isNotEmpty() || host != null)) {
            val groups = HashMap<Int, ArrayList<JSONArray>>()
            val step = max(3, gw / 22)
            var y = step / 2
            while (y < gh) {
                var x = step / 2
                while (x < gw) {
                    var near = false
                    for (dy in -1..1) for (dx in -1..1) { val tx = x + dx; val ty = y + dy; if (tx in 0 until gw && ty in 0 until gh && edge[ty * gw + tx]) near = true }
                    val c = px[y * gw + x]
                    if (!near && !(Color.red(c) > 238 && Color.green(c) > 238 && Color.blue(c) > 238)) {
                        val best = if (host != null) (c and 0xE0E0E0) else pal.minByOrNull { val a = it.first; val dr = Color.red(a) - Color.red(c); val dg = Color.green(a) - Color.green(c); val db = Color.blue(a) - Color.blue(c); dr * dr + dg * dg + db * db }!!.first
                        groups.getOrPut(best) { ArrayList() }.add(JSONArray().put(nx(x.toFloat())).put(ny(y.toFloat())))
                    }
                    x += step
                }
                y += step
            }
            for ((c, pts) in groups.entries.sortedByDescending { it.value.size }.take(12)) {
                val fp = JSONArray(); val k = max(1, pts.size / 40 + 1)
                for (i in pts.indices step k) fp.put(pts[i])
                layers.put(JSONObject().put("tool", "fill").put("color", String.format("#%06X", 0xFFFFFF and c)).put("fill_points", fp))
            }
        }
        return Painter.run(acc, layers, null, cancelled)
    }
}
