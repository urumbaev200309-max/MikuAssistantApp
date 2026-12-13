package com.miku.assistant

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import java.util.concurrent.CountDownLatch
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

object MikuCanvasHost {
    @Volatile var view: MikuCanvasView? = null
    @Volatile var ref: Bitmap? = null
}

class MikuCanvasView(ctx: Context) : View(ctx) {
    class Layer(val bmp: Bitmap) { val cv = Canvas(bmp) }

    val layers = ArrayList<Layer>()
    var cur = 0
    var color = Color.BLACK
    var size = 8f
    var opacity = 1f
    var eraser = false
    var soft = false
    var refBmp: Bitmap? = null
    private var live: Bitmap? = null
    private var liveCv: Canvas? = null
    private var liveOn = false
    private val undo = ArrayList<Pair<Int, Bitmap>>()
    private val redo = ArrayList<Pair<Int, Bitmap>>()
    private val ui = Handler(Looper.getMainLooper())
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val blit = Paint(Paint.FILTER_BITMAP_FLAG)
    private val touch = ArrayList<PointF>()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (layers.isEmpty() && w > 0 && h > 0) {
            layers.add(Layer(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))
            live = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            liveCv = Canvas(live!!)
        }
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.WHITE)
        refBmp?.let { r -> blit.alpha = 70; c.drawBitmap(r, null, android.graphics.Rect(0, 0, width, height), blit) }
        blit.alpha = 255
        for ((i, l) in layers.withIndex()) {
            c.drawBitmap(l.bmp, 0f, 0f, blit)
            if (i == cur && liveOn && !eraser) { blit.alpha = (opacity * 255).toInt(); c.drawBitmap(live!!, 0f, 0f, blit); blit.alpha = 255 }
        }
    }

    fun newLayer() { if (width > 0) { layers.add(Layer(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))); cur = layers.size - 1; postInvalidate() } }

    private fun snap() {
        val l = layers[cur]
        undo.add(cur to l.bmp.copy(Bitmap.Config.ARGB_8888, false)); if (undo.size > 16) undo.removeAt(0)
        redo.clear()
    }

    fun undo() { if (undo.isEmpty()) return; val (i, b) = undo.removeAt(undo.size - 1); redo.add(i to layers[i].bmp.copy(Bitmap.Config.ARGB_8888, false)); restore(i, b) }
    fun redo() { if (redo.isEmpty()) return; val (i, b) = redo.removeAt(redo.size - 1); undo.add(i to layers[i].bmp.copy(Bitmap.Config.ARGB_8888, false)); restore(i, b) }
    private fun restore(i: Int, b: Bitmap) { val l = layers[i]; l.bmp.eraseColor(0); l.cv.drawBitmap(b, 0f, 0f, null); postInvalidate() }

    fun clearAll() { for (l in layers) l.bmp.eraseColor(0); undo.clear(); redo.clear(); postInvalidate() }

    fun flat(): Bitmap {
        val o = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val c = Canvas(o); c.drawColor(Color.WHITE)
        for (l in layers) c.drawBitmap(l.bmp, 0f, 0f, null)
        return o
    }

    private fun setupPen(c: Int, w: Float) {
        pen.xfermode = null; pen.maskFilter = null
        pen.color = if (eraser) Color.BLACK else c
        pen.strokeWidth = w
        if (eraser) pen.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        else if (soft) pen.maskFilter = BlurMaskFilter(max1(size * 0.6f), BlurMaskFilter.Blur.NORMAL)
    }

    private fun max1(v: Float) = if (v < 1f) 1f else v

    private fun render(p: List<PointF>, upto: Int, target: Canvas, tp: Boolean) {
        val n = upto + 1
        for (i in 1 until n) {
            val t = i.toFloat() / (p.size - 1).coerceAtLeast(1)
            val k = if (tp && !eraser) 0.35f + 0.65f * sqrt(sin(PI * t).toFloat().coerceAtLeast(0f)) else 1f
            setupPen(color, size * k)
            target.drawLine(p[i - 1].x, p[i - 1].y, p[i].x, p[i].y, pen)
        }
    }

    private fun smooth(p: List<PointF>): List<PointF> {
        var a = p
        repeat(2) {
            if (a.size < 3) return a
            val o = ArrayList<PointF>(); o.add(a.first())
            for (i in 0 until a.size - 1) {
                o.add(PointF(a[i].x * .75f + a[i + 1].x * .25f, a[i].y * .75f + a[i + 1].y * .25f))
                o.add(PointF(a[i].x * .25f + a[i + 1].x * .75f, a[i].y * .25f + a[i + 1].y * .75f))
            }
            o.add(a.last()); a = o
        }
        return a
    }

    private fun commit() {
        snap()
        val l = layers[cur]
        if (!eraser) { blit.alpha = (opacity * 255).toInt(); l.cv.drawBitmap(live!!, 0f, 0f, blit); blit.alpha = 255 }
        liveCv!!.drawColor(0, PorterDuff.Mode.CLEAR); liveOn = false; invalidate()
    }

    fun stroke(raw: List<PointF>, ms: Long, cancelled: () -> Boolean) {
        if (raw.size < 2 || width == 0) return
        val p = smooth(raw)
        val frames = (ms / 16).toInt().coerceIn(5, 220)
        val lat = CountDownLatch(1)
        ui.post { liveCv!!.drawColor(0, PorterDuff.Mode.CLEAR); liveOn = true; if (eraser) snap() }
        var drawn = 0
        for (f in 1..frames) {
            if (cancelled()) break
            val e = f.toFloat() / frames
            val s = e * e * (3 - 2 * e)
            val upto = (s * (p.size - 1)).toInt().coerceAtLeast(1)
            val from = drawn
            drawn = upto
            ui.post { renderRange(p, from, upto) }
            Thread.sleep(16)
        }
        ui.post { renderRange(p, drawn, p.size - 1); if (eraser) { liveOn = false; invalidate() } else commit(); lat.countDown() }
        lat.await()
    }

    private fun renderRange(p: List<PointF>, from: Int, to: Int) {
        val tgt = if (eraser) layers[cur].cv else liveCv!!
        for (i in (from + 1)..to) {
            val t = i.toFloat() / (p.size - 1)
            val k = if (eraser) 1f else 0.35f + 0.65f * sqrt(sin(PI * t).toFloat().coerceAtLeast(0f))
            setupPen(color, size * k)
            tgt.drawLine(p[i - 1].x, p[i - 1].y, p[i].x, p[i].y, pen)
        }
        invalidate()
    }

    fun fill(px: Int, py: Int, tol: Int = 48) {
        if (px !in 0 until width || py !in 0 until height) return
        val lat = CountDownLatch(1)
        ui.post {
            val w = width; val h = height
            val f = flat(); val src = IntArray(w * h); f.getPixels(src, 0, w, 0, 0, w, h); f.recycle()
            val t = src[py * w + px]
            fun close(c: Int) = Math.abs(Color.red(c) - Color.red(t)) + Math.abs(Color.green(c) - Color.green(t)) + Math.abs(Color.blue(c) - Color.blue(t)) <= tol
            val mask = BooleanArray(w * h)
            val st = ArrayList<Int>(); st.add(py * w + px)
            while (st.isNotEmpty()) {
                val i = st.removeAt(st.size - 1)
                if (mask[i] || !close(src[i])) continue
                val y = i / w; var x0 = i % w; var x1 = x0
                while (x0 > 0 && !mask[y * w + x0 - 1] && close(src[y * w + x0 - 1])) x0--
                while (x1 < w - 1 && !mask[y * w + x1 + 1] && close(src[y * w + x1 + 1])) x1++
                for (x in x0..x1) { mask[y * w + x] = true; if (y > 0 && !mask[(y - 1) * w + x]) st.add((y - 1) * w + x); if (y < h - 1 && !mask[(y + 1) * w + x]) st.add((y + 1) * w + x) }
            }
            snap()
            val l = layers[cur]
            val px2 = IntArray(w * h); l.bmp.getPixels(px2, 0, w, 0, 0, w, h)
            val col = if (eraser) 0 else Color.argb((opacity * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))
            for (y in 0 until h) for (x in 0 until w) {
                var hit = mask[y * w + x]
                if (!hit) { for (d in intArrayOf(-1, 1)) { if (x + d in 0 until w && mask[y * w + x + d]) hit = true; if (y + d in 0 until h && mask[(y + d) * w + x]) hit = true } }
                if (hit) px2[y * w + x] = col
            }
            l.bmp.setPixels(px2, 0, w, 0, 0, w, h)
            invalidate(); lat.countDown()
        }
        lat.await()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { touch.clear(); touch.add(PointF(e.x, e.y)); liveCv?.drawColor(0, PorterDuff.Mode.CLEAR); liveOn = true; if (eraser) snap() }
            MotionEvent.ACTION_MOVE -> {
                val l = touch.last()
                if (hypot(e.x - l.x, e.y - l.y) > 2f) {
                    touch.add(PointF(e.x, e.y))
                    val tgt = if (eraser) layers[cur].cv else liveCv!!
                    setupPen(color, size); tgt.drawLine(l.x, l.y, e.x, e.y, pen); invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (touch.size == 1) { setupPen(color, size); (if (eraser) layers[cur].cv else liveCv!!).drawPoint(touch[0].x, touch[0].y, pen) }
                if (eraser) { liveOn = false; invalidate() } else commit()
            }
        }
        return true
    }
}

object CanvasPainter {
    fun run(v: MikuCanvasView, layers: JSONArray, cancelled: () -> Boolean): Int {
        var done = 0
        val w = v.width.toFloat(); val h = v.height.toFloat()
        for (i in 0 until minOf(layers.length(), 40)) {
            if (cancelled()) break
            val L = layers.optJSONObject(i) ?: continue
            val tool = L.optString("tool", "pen").lowercase()
            if (tool == "undo" || tool == "redo") { repeat(L.optInt("count", 1).coerceIn(1, 10)) { if (tool == "undo") v.undo() else v.redo() }; done++; continue }
            if (L.optBoolean("new_layer", false)) v.newLayer()
            v.eraser = tool == "eraser"
            v.soft = tool == "airbrush" || tool == "watercolor"
            val named = when (L.optString("size").lowercase()) { "small" -> 0.004f; "medium" -> 0.010f; "large" -> 0.024f; else -> -1f }
            val px = if (L.has("size_px")) 0.003f + 0.04f * L.optDouble("size_px").toFloat() else named
            v.size = w * (if (px > 0) px else if (tool == "eraser") 0.006f else if (tool == "fill") 0.004f else 0.006f)
            v.opacity = L.optDouble("opacity", if (tool == "watercolor") 0.55 else 1.0).toFloat().coerceIn(0.05f, 1f)
            L.optString("color").takeIf { it.isNotBlank() }?.let { n -> Painter.colorOf(n)?.let { v.color = it } }
            if (tool == "fill") {
                L.optJSONArray("fill_points")?.let { fp -> for (k in 0 until minOf(fp.length(), 60)) { if (cancelled()) break; val q = fp.optJSONArray(k) ?: continue; v.fill((q.optDouble(0) * w / 1000).toInt(), (q.optDouble(1) * h / 1000).toInt()) } }
            } else {
                val raw = ArrayList<List<Pair<Int, Int>>>()
                L.optJSONArray("strokes")?.let { sa -> for (k in 0 until sa.length()) { val st = sa.optJSONArray(k) ?: continue
                    raw.add((0 until st.length()).mapNotNull { n -> st.optJSONArray(n)?.let { it.optInt(0) to it.optInt(1) } }) } }
                val compiled = DrawCompiler.compile(DrawCompiler.Canvas(0, 0, 1000, 1000), L.optJSONArray("shapes"), raw, true)
                for (s in compiled) {
                    if (cancelled()) break
                    val pts = s.map { PointF(it.first * w / 1000f, it.second * h / 1000f) }
                    var len = 0f; for (q in 1 until pts.size) len += hypot(pts[q].x - pts[q - 1].x, pts[q].y - pts[q - 1].y)
                    v.stroke(pts, (len * (if (tool == "eraser") 1.1f else 0.7f)).toLong().coerceIn(220L, 2400L), cancelled)
                }
            }
            done++
        }
        return done
    }
}
