package com.miku.assistant

import android.graphics.Color
import android.graphics.Point
import org.json.JSONArray
import org.json.JSONObject

/** Сессия рисования: холст, палитра и инструменты запоминаются один раз, дальше слои выполняются сами. */
object Painter {
    class Setup(val canvas: DrawCompiler.Canvas?, val palette: List<Pair<Int, Point>>, val tools: Map<String, Point>, val sizes: Map<String, Point>)
    @Volatile var setup: Setup? = null

    private val NAMES = mapOf("red" to "#E53935", "красный" to "#E53935", "green" to "#43A047", "зелёный" to "#43A047", "blue" to "#1E88E5", "синий" to "#1E88E5",
        "yellow" to "#FDD835", "жёлтый" to "#FDD835", "black" to "#000000", "чёрный" to "#000000", "white" to "#FFFFFF", "белый" to "#FFFFFF",
        "orange" to "#FB8C00", "оранжевый" to "#FB8C00", "pink" to "#EC407A", "розовый" to "#EC407A", "purple" to "#8E24AA", "фиолетовый" to "#8E24AA",
        "brown" to "#6D4C41", "коричневый" to "#6D4C41", "gray" to "#9E9E9E", "серый" to "#9E9E9E", "cyan" to "#00ACC1", "голубой" to "#4FC3F7")

    fun colorOf(s: String): Int? = try { Color.parseColor(NAMES[s.trim().lowercase()] ?: s.trim()) } catch (_: Exception) { null }

    private fun pt(o: JSONObject?): Point? = if (o != null && o.has("x") && o.has("y")) Point(o.optInt("x"), o.optInt("y")) else null

    fun parseSetup(j: JSONObject): Setup {
        val cv = j.optJSONArray("canvas")
        val canvas = if (cv != null && cv.length() == 4) DrawCompiler.Canvas(cv.optInt(0), cv.optInt(1), cv.optInt(2), cv.optInt(3)) else null
        val pal = ArrayList<Pair<Int, Point>>()
        j.optJSONArray("palette")?.let { a -> for (i in 0 until a.length()) { val o = a.optJSONObject(i) ?: continue; val c = colorOf(o.optString("c")); val p = pt(o); if (c != null && p != null) pal.add(c to p) } }
        val tools = HashMap<String, Point>(); j.optJSONObject("tools")?.let { t -> for (k in t.keys()) pt(t.optJSONObject(k))?.let { tools[k.lowercase()] = it } }
        val sizes = HashMap<String, Point>(); j.optJSONObject("sizes")?.let { t -> for (k in t.keys()) pt(t.optJSONObject(k))?.let { sizes[k.lowercase()] = it } }
        lastTool = ""; lastSize = ""; lastColor = null
        ArtKit.readSetup(j)
        return Setup(canvas, pal, tools, sizes).also { setup = it }
    }

    private fun nearest(pal: List<Pair<Int, Point>>, c: Int): Point? = pal.minByOrNull {
        val a = it.first
        val dr = Color.red(a) - Color.red(c); val dg = Color.green(a) - Color.green(c); val db = Color.blue(a) - Color.blue(c)
        dr * dr + dg * dg + db * db
    }?.second

    private var lastTool = ""; private var lastSize = ""; private var lastColor: Int? = null
    private fun tap(acc: AssistantAccessibilityService, p: Point?) { if (p != null) { acc.tapRaw(p.x, p.y); Thread.sleep(230) } }

    /** @return число выполненных слоёв, -1 — нет настроенного холста. */
    fun run(acc: AssistantAccessibilityService, layers: JSONArray, fallback: DrawCompiler.Canvas? = null, cancelled: () -> Boolean): Int {
        MikuCanvasHost.view?.let { return CanvasPainter.run(it, layers, cancelled) }
        val s = setup
        val cv = s?.canvas ?: fallback ?: return -1
        var done = 0
        for (i in 0 until minOf(layers.length(), 30)) {
            if (cancelled()) break
            val L = layers.optJSONObject(i) ?: continue
            val tool = L.optString("tool", "pen").lowercase()
            if (tool == "undo" || tool == "redo") { repeat(L.optInt("count", 1).coerceIn(1, 10)) { tap(acc, s?.tools?.get(tool)) }; done++; continue }
            if (L.optBoolean("new_layer", false)) tap(acc, s?.tools?.get("layer_add"))
            if (s != null) {
                if (tool != lastTool) { tap(acc, s.tools[tool] ?: if (tool == "fill" || tool == "eraser") null else (s.tools["brush"] ?: s.tools["pen"])); lastTool = tool }
                val sz = L.optString("size").lowercase().ifBlank { if (tool == "eraser") "small" else "" }
                sz.takeIf { it.isNotBlank() && it != lastSize }?.let { k -> s.sizes[k]?.let { tap(acc, it) }; lastSize = k }
                if (L.has("size_px")) ArtKit.setSlider(acc, "size", L.optDouble("size_px").toFloat())
                if (L.has("opacity")) ArtKit.setSlider(acc, "opacity", L.optDouble("opacity").toFloat())
                L.optString("color").takeIf { it.isNotBlank() }?.let { name -> colorOf(name)?.let { c ->
                    if (c != lastColor) { if (ArtKit.hasHsb()) ArtKit.setColor(acc, c) else tap(acc, nearest(s.palette, c)); lastColor = c } } }
            }
            if (tool == "fill") {
                val fp = L.optJSONArray("fill_points")
                if (fp != null) for (k in 0 until minOf(fp.length(), 40)) {
                    if (cancelled()) break
                    val q = fp.optJSONArray(k) ?: continue
                    acc.tapRaw(cv.x(q.optDouble(0)), cv.y(q.optDouble(1))); Thread.sleep(260)
                }
            } else {
                val raw = ArrayList<List<Pair<Int, Int>>>()
                L.optJSONArray("strokes")?.let { sa -> for (k in 0 until sa.length()) { val st = sa.optJSONArray(k) ?: continue
                    raw.add((0 until st.length()).mapNotNull { n -> st.optJSONArray(n)?.let { it.optInt(0) to it.optInt(1) } }) } }
                val strokes = DrawCompiler.compile(cv, L.optJSONArray("shapes"), raw, true)
                if (strokes.isNotEmpty()) ArtKit.paintStrokes(acc, strokes, tool, cancelled)
            }
            done++
            Thread.sleep(160)
        }
        return done
    }
}

/** Экранные кнопки игры: стик и кнопки по именам. Нужны для move/press. */
object GameControls {
    @Volatile var joystick: Point? = null
    @Volatile var radius = 120
    val buttons = HashMap<String, Point>()

    fun set(j: JSONObject) {
        j.optJSONObject("joystick")?.let { if (it.has("x") && it.has("y")) { joystick = Point(it.optInt("x"), it.optInt("y")); radius = it.optInt("r", 120).coerceIn(40, 400) } }
        buttons.clear()
        j.optJSONObject("buttons")?.let { b -> for (k in b.keys()) b.optJSONObject(k)?.let { if (it.has("x") && it.has("y")) buttons[k.lowercase()] = Point(it.optInt("x"), it.optInt("y")) } }
    }

    fun vec(dir: String): Pair<Float, Float> = when (dir.lowercase()) {
        "left" -> -1f to 0f; "right" -> 1f to 0f; "up" -> 0f to -1f; "down" -> 0f to 1f
        "up_left" -> -.71f to -.71f; "up_right" -> .71f to -.71f; "down_left" -> -.71f to .71f; "down_right" -> .71f to .71f
        else -> 0f to 0f
    }
}
