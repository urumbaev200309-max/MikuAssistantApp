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
    fun state(): String = if (view == null) "" else "ОТКРЫТ ХОЛСТ МИКУ — рисуй прямо в нём: paint, trace, gen_art. НЕ используй click/swipe и не отказывайся нажимать на своё приложение. Референс: " + (if (ref != null) "ЗАГРУЖЕН — вызови trace(setup={\"detail\":4,\"colors\":12})." else "не загружен.")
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
        undo.add(cur to l.bmp.copy(Bitmap.Config.ARGB_8888, false)); if (undo.size > 6) undo.removeAt(0)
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
        val l = layers[cur]
        val px2 = IntArray(w * h); l.bmp.getPixels(px2, 0, w, 0, 0, w, h)
        val col = if (eraser) 0 else Color.argb((opacity * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))
        for (y in 0 until h) for (x in 0 until w) {
            var hit = mask[y * w + x]
            if (!hit) { if (x > 0 && mask[y * w + x - 1]) hit = true else if (x < w - 1 && mask[y * w + x + 1]) hit = true else if (y > 0 && mask[(y - 1) * w + x]) hit = true else if (y < h - 1 && mask[(y + 1) * w + x]) hit = true }
            if (hit) px2[y * w + x] = col
        }
        val lat = CountDownLatch(1)
        ui.post { snap(); l.bmp.setPixels(px2, 0, w, 0, 0, w, h); invalidate(); lat.countDown() }
        lat.await()
    }

    fun paintReference(src: Bitmap, colors: Int, detail: Int, cancelled: () -> Boolean): Int {
        if (width == 0) return 0
        val W = (140 + detail * 60).coerceAtMost(src.width).coerceAtLeast(40)
        val H = (src.height.toDouble() / src.width * W).toInt().coerceAtLeast(8)
        val px = IntArray(W * H)
        Bitmap.createScaledBitmap(src, W, H, true).getPixels(px, 0, W, 0, 0, W, H)
        val K = (if (colors > 0) colors else 6 + detail * 2).coerceIn(4, 18)
        val cr = FloatArray(K); val cg = FloatArray(K); val cb = FloatArray(K)
        fun d2(c: Int, k: Int): Float { val r = Color.red(c) - cr[k]; val g = Color.green(c) - cg[k]; val b = Color.blue(c) - cb[k]; return r * r + g * g + b * b }
        val stride = maxOf(1, W * H / 6000)
        val first = px[W * H / 2]; cr[0] = Color.red(first).toFloat(); cg[0] = Color.green(first).toFloat(); cb[0] = Color.blue(first).toFloat()
        for (k in 1 until K) {
            var best = -1f; var bi = 0
            var i = 0
            while (i < W * H) { var m = Float.MAX_VALUE; for (j in 0 until k) m = minOf(m, d2(px[i], j)); if (m > best) { best = m; bi = i }; i += stride }
            cr[k] = Color.red(px[bi]).toFloat(); cg[k] = Color.green(px[bi]).toFloat(); cb[k] = Color.blue(px[bi]).toFloat()
        }
        val lab = IntArray(W * H)
        fun assign(step: Int) {
            var i = 0
            while (i < W * H) { var bk = 0; var bd = Float.MAX_VALUE; for (k in 0 until K) { val d = d2(px[i], k); if (d < bd) { bd = d; bk = k } }; lab[i] = bk; i += step }
        }
        repeat(6) {
            assign(3)
            val sr = FloatArray(K); val sg = FloatArray(K); val sb = FloatArray(K); val n = IntArray(K)
            var i = 0
            while (i < W * H) { val k = lab[i]; sr[k] += Color.red(px[i]).toFloat(); sg[k] += Color.green(px[i]).toFloat(); sb[k] += Color.blue(px[i]).toFloat(); n[k]++; i += 3 }
            for (k in 0 until K) if (n[k] > 0) { cr[k] = sr[k] / n[k]; cg[k] = sg[k] / n[k]; cb[k] = sb[k] / n[k] }
        }
        assign(1)
        if (detail <= 2) {
            val l2 = lab.copyOf()
            for (y in 1 until H - 1) for (x in 1 until W - 1) {
                val cnt = IntArray(K)
                for (dy in -1..1) for (dx in -1..1) cnt[lab[(y + dy) * W + x + dx]]++
                var bk = lab[y * W + x]; for (k in 0 until K) if (cnt[k] > cnt[bk]) bk = k
                l2[y * W + x] = bk
            }
            System.arraycopy(l2, 0, lab, 0, lab.size)
        }
        val used = (0 until K).filter { k -> lab.any { it == k } }.sortedByDescending { 0.299f * cr[it] + 0.587f * cg[it] + 0.114f * cb[it] }
        val sc = minOf(width.toFloat() / W, height.toFloat() / H)
        val dw = W * sc; val dh = H * sc
        val dst = android.graphics.RectF((width - dw) / 2f, (height - dh) / 2f, (width + dw) / 2f, (height + dh) / 2f)
        val cm = android.graphics.ColorMatrix(floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 0f, 10f, -1100f))
        val pt = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = android.graphics.ColorMatrixColorFilter(cm) }
        val setup = CountDownLatch(1)
        ui.post { newLayer(); snap(); setup.countDown() }
        setup.await()
        var done = 0
        for (k in used) {
            if (cancelled()) break
            val bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val col = Color.rgb(cr[k].toInt(), cg[k].toInt(), cb[k].toInt())
            bm.setPixels(IntArray(W * H) { if (lab[it] == k) col else 0 }, 0, W, 0, 0, W, H)
            val lat = CountDownLatch(1)
            val base = done == 0
            ui.post {
                val c = layers[cur].cv
                if (base) { val bp = Paint().apply { color = col }; c.drawRect(dst, bp) }
                c.drawBitmap(bm, null, dst, pt); invalidate(); lat.countDown()
            }
            lat.await(); bm.recycle(); done++
            Thread.sleep(200)
        }
        return done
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
                L.optJSONArray("fill_points")?.let { fp -> for (k in 0 until minOf(fp.length(), 15)) { if (cancelled()) break; val q = fp.optJSONArray(k) ?: continue; v.fill((q.optDouble(0) * w / 1000).toInt(), (q.optDouble(1) * h / 1000).toInt()) } }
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
