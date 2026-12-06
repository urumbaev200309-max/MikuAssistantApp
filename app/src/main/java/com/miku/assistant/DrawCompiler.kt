package com.miku.assistant

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

/**
 * Превращает «умное» описание рисунка (фигуры в координатах 0..1000 внутри холста) в плавные штрихи на экране.
 * Так модели не нужно угадывать пиксели: она задаёт холст и фигуры, а точки считаются здесь.
 */
object DrawCompiler {
    data class Canvas(val l: Int, val t: Int, val r: Int, val b: Int) {
        fun x(v: Double) = (l + (r - l) * (v.coerceIn(0.0, 1000.0) / 1000.0)).roundToInt()
        fun y(v: Double) = (t + (b - t) * (v.coerceIn(0.0, 1000.0) / 1000.0)).roundToInt()
    }

    private fun pt(c: Canvas, x: Double, y: Double) = c.x(x) to c.y(y)

    private fun catmull(p: List<Pair<Double, Double>>, seg: Int = 8): List<Pair<Double, Double>> {
        if (p.size < 3) return p
        val out = ArrayList<Pair<Double, Double>>()
        for (i in 0 until p.size - 1) {
            val p0 = p.getOrElse(i - 1) { p[i] }; val p1 = p[i]; val p2 = p[i + 1]; val p3 = p.getOrElse(i + 2) { p2 }
            for (s in 0 until seg) {
                val t = s / seg.toDouble(); val t2 = t * t; val t3 = t2 * t
                fun f(a: Double, b: Double, c: Double, d: Double) = 0.5 * ((2 * b) + (-a + c) * t + (2 * a - 5 * b + 4 * c - d) * t2 + (-a + 3 * b - 3 * c + d) * t3)
                out.add(f(p0.first, p1.first, p2.first, p3.first) to f(p0.second, p1.second, p2.second, p3.second))
            }
        }
        out.add(p.last()); return out
    }

    private fun ellipse(cx: Double, cy: Double, rx: Double, ry: Double, a0: Double = 0.0, a1: Double = 360.0, n: Int = 40): List<Pair<Double, Double>> =
        (0..n).map { i -> val a = Math.toRadians(a0 + (a1 - a0) * i / n); (cx + rx * cos(a)) to (cy + ry * sin(a)) }

    /** Штриховка внутри фигуры под любым углом (angle, градусы); cross — вторая штриховка поперёк. */
    private fun hatch(x0: Double, y0: Double, x1: Double, y1: Double, gap: Double, angle: Double, cross: Boolean, inside: (Double, Double) -> Boolean): List<List<Pair<Double, Double>>> {
        val res = ArrayList<List<Pair<Double, Double>>>()
        val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
        val R = hypot(x1 - x0, y1 - y0) / 2
        for (pass in 0..(if (cross) 1 else 0)) {
            val a = Math.toRadians(angle + pass * 90.0)
            val ux = cos(a); val uy = sin(a); val vx = -uy; val vy = ux
            var v = -R + gap / 2; var rev = false
            while (v < R) {
                var first: Pair<Double, Double>? = null; var last: Pair<Double, Double>? = null
                var u = -R
                while (u <= R) {
                    val x = cx + ux * u + vx * v; val y = cy + uy * u + vy * v
                    if (inside(x, y)) { if (first == null) first = x to y; last = x to y }
                    u += 4.0
                }
                if (first != null && last != null && hypot(last.first - first.first, last.second - first.second) > 3.0) res.add(if (rev) listOf(last, first) else listOf(first, last))
                v += gap; rev = !rev
            }
        }
        return res
    }

    private fun arr(a: JSONArray?): List<Pair<Double, Double>> {
        val l = ArrayList<Pair<Double, Double>>()
        if (a != null) for (i in 0 until a.length()) a.optJSONArray(i)?.let { if (it.length() >= 2) l.add(it.optDouble(0) to it.optDouble(1)) }
        return l
    }

    fun compile(canvas: Canvas, shapes: JSONArray?, rawStrokes: List<List<Pair<Int, Int>>>, normalized: Boolean): List<List<Pair<Int, Int>>> {
        val out = ArrayList<List<Pair<Int, Int>>>()
        if (shapes != null) for (i in 0 until minOf(shapes.length(), 80)) {
            val s = shapes.optJSONObject(i) ?: continue
            val fill = s.optBoolean("fill", false)
            val gap = s.optDouble("gap", 22.0).coerceIn(6.0, 80.0)
            val ang = s.optDouble("angle", 0.0); val crs = s.optBoolean("cross", false)
            val polys = ArrayList<List<Pair<Double, Double>>>()
            when (s.optString("type")) {
                "line" -> polys.add(listOf(s.optDouble("x") to s.optDouble("y"), s.optDouble("x2") to s.optDouble("y2")))
                "polyline", "curve" -> { val p = arr(s.optJSONArray("pts")); if (p.size >= 2) polys.add(if (s.optString("type") == "curve" || s.optBoolean("smooth")) catmull(p) else p) }
                "polygon" -> { val p = arr(s.optJSONArray("pts")); if (p.size >= 3) {
                    polys.add(p + p.first())
                    if (fill) { val xs = p.map { it.first }; val ys = p.map { it.second }
                        polys.addAll(hatch(xs.min(), ys.min(), xs.max(), ys.max(), gap, ang, crs) { x, y -> inPoly(p, x, y) }) } } }
                "circle", "ellipse" -> {
                    val cx = s.optDouble("cx"); val cy = s.optDouble("cy")
                    val rx = if (s.has("r")) s.optDouble("r") else s.optDouble("rx"); val ry = if (s.has("r")) s.optDouble("r") else s.optDouble("ry")
                    polys.add(ellipse(cx, cy, rx, ry))
                    if (fill) polys.addAll(hatch(cx - rx, cy - ry, cx + rx, cy + ry, gap, ang, crs) { x, y -> ((x - cx) / rx).pow(2) + ((y - cy) / ry).pow(2) <= 0.9 })
                }
                "arc" -> polys.add(ellipse(s.optDouble("cx"), s.optDouble("cy"), s.optDouble("rx", s.optDouble("r")), s.optDouble("ry", s.optDouble("r")), s.optDouble("a0", 0.0), s.optDouble("a1", 180.0), 24))
                "rect" -> {
                    val x = s.optDouble("x"); val y = s.optDouble("y"); val w = s.optDouble("w"); val h = s.optDouble("h")
                    polys.add(listOf(x to y, x + w to y, x + w to y + h, x to y + h, x to y))
                    if (fill) polys.addAll(hatch(x, y, x + w, y + h, gap, ang, crs) { _, _ -> true })
                }
                "star" -> {
                    val cx = s.optDouble("cx"); val cy = s.optDouble("cy"); val r = s.optDouble("r", 100.0); val n = s.optInt("points", 5).coerceIn(3, 12)
                    val pts = (0..2 * n).map { k -> val rr = if (k % 2 == 0) r else r * 0.42; val a = Math.toRadians(-90.0 + k * 180.0 / n); (cx + rr * cos(a)) to (cy + rr * sin(a)) }
                    polys.add(pts)
                    if (fill) polys.addAll(hatch(cx - r, cy - r, cx + r, cy + r, gap, ang, crs) { x, y -> inPoly(pts, x, y) })
                }
                "heart" -> {
                    val cx = s.optDouble("cx"); val cy = s.optDouble("cy"); val sz = s.optDouble("size", 100.0) / 16.0
                    val pts = (0..60).map { k -> val t = Math.PI * 2 * k / 60
                        (cx + sz * 16 * sin(t).pow(3)) to (cy - sz * (13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t))) }
                    polys.add(pts)
                    if (fill) polys.addAll(hatch(cx - sz * 17, cy - sz * 17, cx + sz * 17, cy + sz * 14, gap, ang, crs) { x, y -> inPoly(pts, x, y) })
                }
                "spiral" -> {
                    val cx = s.optDouble("cx"); val cy = s.optDouble("cy"); val r = s.optDouble("r", 100.0); val turns = s.optDouble("turns", 3.0)
                    polys.add((0..90).map { k -> val t = k / 90.0; val a = Math.PI * 2 * turns * t; (cx + r * t * cos(a)) to (cy + r * t * sin(a)) })
                }
                "wave" -> {
                    val x0 = s.optDouble("x"); val y0 = s.optDouble("y"); val len = s.optDouble("w", 300.0); val amp = s.optDouble("amp", 30.0); val cyc = s.optDouble("cycles", 3.0)
                    polys.add((0..60).map { k -> val t = k / 60.0; (x0 + len * t) to (y0 + amp * sin(2 * Math.PI * cyc * t)) })
                }
                "bezier" -> { val p = arr(s.optJSONArray("pts")); if (p.size == 4) polys.add((0..24).map { k -> val t = k / 24.0; val u = 1 - t
                    (u * u * u * p[0].first + 3 * u * u * t * p[1].first + 3 * u * t * t * p[2].first + t * t * t * p[3].first) to
                    (u * u * u * p[0].second + 3 * u * u * t * p[1].second + 3 * u * t * t * p[2].second + t * t * t * p[3].second) }) }
            }
            for (p in polys) if (p.size >= 2) out.add(p.map { pt(canvas, it.first, it.second) })
        }
        for (st in rawStrokes) out.add(if (normalized) st.map { pt(canvas, it.first.toDouble(), it.second.toDouble()) } else st.map { it.first.coerceIn(canvas.l, canvas.r) to it.second.coerceIn(canvas.t, canvas.b) })
        return out.filter { it.size >= 2 }
    }

    private fun inPoly(p: List<Pair<Double, Double>>, x: Double, y: Double): Boolean {
        var c = false; var j = p.size - 1
        for (i in p.indices) { if ((p[i].second > y) != (p[j].second > y) && x < (p[j].first - p[i].first) * (y - p[i].second) / (p[j].second - p[i].second) + p[i].first) c = !c; j = i }
        return c
    }
}
