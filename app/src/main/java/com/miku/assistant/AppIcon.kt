package com.miku.assistant

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.*
import android.graphics.drawable.Icon
import android.widget.Toast

/**
 * Иконка приложения под текущую модель: цвет берётся из гаммы маскота (как тема приложения),
 * а сам маскот стоит в правом нижнем уголке, чуть наклонённый, рядом с сердечком.
 * Лаунчер Android не даёт приложению молча менять свою иконку, поэтому живая иконка показывается:
 *  • в списке недавних приложений, • в уведомлении Мику, • как закрепляемый ярлык (кнопка «Иконка модели на рабочий стол»).
 */
object AppIcon {
    private fun hsv(h: Float, s: Float, v: Float) = Color.HSVToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))

    private fun idleBitmap(ctx: Context): Bitmap? =
        ModelPack.frames["idle"] ?: try { BitmapFactory.decodeResource(ctx.resources, R.drawable.miku_idle) } catch (_: Exception) { null }

    fun render(ctx: Context, size: Int = 256): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val g = 32f; val sc = size / g
        val base = ModelPack.dominantColor() ?: Color.parseColor("#30F0D0")
        val hh = FloatArray(3); Color.colorToHSV(base, hh); val h = hh[0]
        val cool = h > 110f && h < 270f
        val top = hsv(h, 0.62f, 0.23f); val bot = hsv(h, 0.62f, 0.09f)
        val edge = hsv(h, 0.55f, 1f); val edge2 = hsv(h, 0.8f, 0.42f)
        val bubble = hsv(h, 0.06f, 1f); val bar = hsv(h, 0.9f, 0.62f)
        val acc2 = if (cool) hsv(h + 160f, 0.55f, 1f) else hsv(h - 28f, 0.45f, 1f)
        val spark = Color.rgb(255, 214, 102)
        val p = Paint().apply { isAntiAlias = false; style = Paint.Style.FILL }
        fun cell(x: Int, y: Int, col: Int) { p.color = col; c.drawRect(x * sc, y * sc, (x + 1) * sc, (y + 1) * sc, p) }
        fun inside(x: Int, y: Int, r: Int): Boolean {
            val cx = if (x < r) r else if (x > 31 - r) 31 - r else x
            val cy = if (y < r) r else if (y > 31 - r) 31 - r else y
            return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= (r + 0.5f) * (r + 0.5f)
        }
        for (y in 0 until 32) for (x in 0 until 32) {
            if (!inside(x, y, 7)) continue
            val e1 = !inside(x - 1, y, 7) || !inside(x + 1, y, 7) || !inside(x, y - 1, 7) || !inside(x, y + 1, 7)
            val e2 = !inside(x - 2, y, 6) || !inside(x + 2, y, 6) || !inside(x, y - 2, 6) || !inside(x, y + 2, 6)
            cell(x, y, if (e1) edge else if (e2) edge2 else Theme.mix(top, bot, y / 31f))
        }
        // речевой пузырь
        for (y in 6..21) for (x in 5..26) {
            val dx = if (x < 8) 8 - x else if (x > 23) x - 23 else 0
            val dy = if (y < 9) 9 - y else if (y > 18) y - 18 else 0
            if (dx + dy <= 3) cell(x, y, bubble)
        }
        for ((x, y) in listOf(10 to 22, 10 to 23, 10 to 24, 10 to 25, 11 to 22, 11 to 23, 11 to 24, 12 to 22, 12 to 23, 13 to 22)) cell(x, y, bubble)
        // эквалайзер
        for ((bx, bh) in listOf(8 to 4, 11 to 8, 14 to 5, 17 to 9, 20 to 6, 23 to 3)) {
            for (y in 18 - bh..18) { cell(bx, y, bar); cell(bx + 1, y, bar) }
            cell(bx, 18 - bh, acc2); cell(bx + 1, 18 - bh, acc2)
        }
        for ((dx, dy) in listOf(0 to 0, 1 to 0, -1 to 0, 0 to 1, 0 to -1)) cell(24 + dx, 3 + dy, spark)
        // сердечко
        for ((x, y) in listOf(4 to 24, 5 to 23, 6 to 24, 7 to 23, 8 to 24, 4 to 25, 5 to 26, 6 to 27, 7 to 26, 8 to 25, 5 to 25, 6 to 25, 7 to 25, 6 to 26)) cell(x, y + 1, acc2)
        // маскот в уголке: чуть больше сердечка, наклонён
        val sp = idleBitmap(ctx)
        if (sp != null && sp.width > 0 && sp.height > 0) {
            val px = IntArray(sp.width * sp.height); sp.getPixels(px, 0, sp.width, 0, 0, sp.width, sp.height)
            var x0 = sp.width; var y0 = sp.height; var x1 = -1; var y1 = -1
            for (y in 0 until sp.height) for (x in 0 until sp.width) if (Color.alpha(px[y * sp.width + x]) > 40) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
            if (x1 >= x0) {
                val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
                val k = 9.5f * sc / maxOf(bw, bh)
                val src = Rect(x0, y0, x1 + 1, y1 + 1)
                val dst = RectF(-bw * k / 2f, -bh * k / 2f, bw * k / 2f, bh * k / 2f)
                c.save(); c.translate(24.6f * sc, 24.6f * sc); c.rotate(-17f)
                val ol = maxOf(1f, sc * 0.55f)
                val outline = Paint().apply { isFilterBitmap = true; colorFilter = PorterDuffColorFilter(Theme.mix(edge, bubble, 0.5f), PorterDuff.Mode.SRC_IN); alpha = 235 }
                for (a in 0 until 12) { val r = Math.toRadians(a * 30.0); c.save(); c.translate((Math.cos(r) * ol).toFloat(), (Math.sin(r) * ol).toFloat()); c.drawBitmap(sp, src, dst, outline); c.restore() }
                c.drawBitmap(sp, src, dst, Paint().apply { isFilterBitmap = true })
                c.restore()
            }
        }
        return out
    }

    /** Иконка в списке недавних приложений. */
    fun applyTask(a: Activity) {
        try {
            @Suppress("DEPRECATION")
            a.setTaskDescription(ActivityManager.TaskDescription(Theme.agentName(), render(a, 192)))
        } catch (_: Exception) {}
    }

    /** Закрепляет на рабочем столе ярлык приложения с иконкой текущей модели (нужно подтверждение в лаунчере). */
    fun pin(ctx: Context) {
        try {
            val sm = ctx.getSystemService(ShortcutManager::class.java)
            if (sm == null || !sm.isRequestPinShortcutSupported) { Toast.makeText(ctx, "Лаунчер не поддерживает закрепление ярлыков", Toast.LENGTH_LONG).show(); return }
            val intent = Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_MAIN)
            val info = ShortcutInfo.Builder(ctx, "miku_model_" + System.currentTimeMillis())
                .setShortLabel(Theme.agentName()).setLongLabel(Theme.agentName() + " — ассистент")
                .setIcon(Icon.createWithBitmap(render(ctx, 192))).setIntent(intent).build()
            sm.requestPinShortcut(info, null)
        } catch (e: Exception) { Toast.makeText(ctx, "Не получилось: ${e.message?.take(60)}", Toast.LENGTH_LONG).show() }
    }
}
