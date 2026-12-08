package com.miku.assistant

import android.graphics.*
import kotlin.math.*

enum class Ic { PLAY, MIC, TORCH, TIMER, SCAN, CAMERA, SOUND, NOTE, CLIP, HISTORY, DANCE, MASK, BELL, STOP, CLOSE, USER, KEY, SAVE, TRASH, SPARK, MOON, FOLDER, COPY, CHECK, WARN, BULB, FILM, GEAR, SWAP, PLUG, HEART }


/** Нарисованные иконки (единичный квадрат -1..1) со своей анимацией: p — реакция на клик 0..1, t — время для «жизни» в покое. */
object IconArt {
    private val tmp = Path()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 0.16f; color = Color.WHITE }
    private val inkFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    // ───────── иконки: единичный квадрат [-1..1], p — реакция на клик (0..1), t — время для «жизни» в покое ─────────
    private fun st(c: Canvas, path: Path) { c.drawPath(path, ink) }
    private fun line(c: Canvas, a: Float, b: Float, x: Float, y: Float) { c.drawLine(a, b, x, y, ink) }
    fun draw(c: Canvas, i: Ic, p: Float, t: Float) {
        val k = sin(p * PI.toFloat())              // 0→1→0 за время реакции
        val sw = sin(t * 2f)
        ink.style = Paint.Style.STROKE; inkFill.alpha = 255
        when (i) {
            Ic.PLAY -> { c.translate(k * 0.45f, 0f); val s = 1f + 0.05f * sw; c.scale(s, s)
                tmp.reset(); tmp.moveTo(-0.55f, -0.8f); tmp.lineTo(0.8f, 0f); tmp.lineTo(-0.55f, 0.8f); tmp.close(); c.drawPath(tmp, inkFill) }
            Ic.MIC -> { c.drawRoundRect(-0.32f, -0.85f, 0.32f, 0.2f, 0.32f, 0.32f, inkFill)
                tmp.reset(); tmp.addArc(RectF(-0.6f, -0.45f, 0.6f, 0.65f), 0f, 180f); st(c, tmp); line(c, 0f, 0.65f, 0f, 0.95f)
                for (n in 0..1) { val a = ((t * 1.2f + n * 0.5f) % 1f).let { if (p > 0f) max(it, p) else it }; ink.alpha = ((1f - a) * 200).toInt(); val rr = 0.7f + a * 0.5f
                    tmp.reset(); tmp.addArc(RectF(-rr, -rr - 0.1f, rr, rr - 0.1f), -40f, 80f); st(c, tmp); tmp.reset(); tmp.addArc(RectF(-rr, -rr - 0.1f, rr, rr - 0.1f), 140f, 80f); st(c, tmp) }; ink.alpha = 255 }
            Ic.TORCH -> { c.drawRoundRect(-0.35f, -0.9f, 0.35f, -0.2f, 0.12f, 0.12f, inkFill)
                tmp.reset(); tmp.moveTo(-0.3f, -0.1f); tmp.lineTo(0.3f, -0.1f); tmp.lineTo(0.3f + 0.45f * (0.4f + k), 0.95f); tmp.lineTo(-0.3f - 0.45f * (0.4f + k), 0.95f); tmp.close()
                inkFill.alpha = (110 + 90 * abs(sin(t * 7f)) + 55 * k).toInt().coerceAtMost(255); c.drawPath(tmp, inkFill); inkFill.alpha = 255 }
            Ic.TIMER -> { c.drawCircle(0f, 0.1f, 0.78f, ink); line(c, -0.2f, -0.95f, 0.2f, -0.95f)
                c.save(); c.rotate(p * 360f + t * 20f % 360f * 0f, 0f, 0.1f); line(c, 0f, 0.1f, 0f, -0.5f); c.restore(); inkFill.alpha = 255; c.drawCircle(0f, 0.1f, 0.1f, inkFill) }
            Ic.SCAN -> { c.drawCircle(0f, 0f, 0.9f, ink); val sh = ((t * 0.6f + p) % 1f) * 1.2f
                tmp.reset(); tmp.moveTo(-0.8f, 0.1f); tmp.lineTo(-0.35f, 0.1f); tmp.lineTo(-0.2f, -0.45f); tmp.lineTo(0.05f, 0.5f); tmp.lineTo(0.2f, 0.1f); tmp.lineTo(0.8f, 0.1f)
                c.save(); c.clipRect(-1f, -1f, -0.9f + sh * 1.8f, 1f); st(c, tmp); c.restore() }
            Ic.CAMERA -> { c.drawRoundRect(-0.9f, -0.5f, 0.9f, 0.7f, 0.2f, 0.2f, ink); c.drawRect(-0.35f, -0.78f, 0.25f, -0.5f, inkFill)
                c.drawCircle(0f, 0.1f, 0.38f * (1f - 0.45f * k), ink); if (k > 0.2f) { inkFill.alpha = (k * 200).toInt(); c.drawCircle(0f, 0.1f, 1.2f * k, inkFill); inkFill.alpha = 255 } else c.drawCircle(0.62f, -0.2f, 0.08f, inkFill) }
            Ic.SOUND -> { tmp.reset(); tmp.moveTo(-0.9f, -0.3f); tmp.lineTo(-0.5f, -0.3f); tmp.lineTo(-0.05f, -0.75f); tmp.lineTo(-0.05f, 0.75f); tmp.lineTo(-0.5f, 0.3f); tmp.lineTo(-0.9f, 0.3f); tmp.close(); c.drawPath(tmp, inkFill)
                for (n in 1..2) { val a = ((t * 1.5f - n * 0.25f) % 1f); ink.alpha = (255 * (0.35f + 0.65f * (1f - a))).toInt(); val rr = 0.3f + n * 0.3f + 0.1f * k
                    tmp.reset(); tmp.addArc(RectF(0.1f - rr, -rr, 0.1f + rr, rr), -45f, 90f); st(c, tmp) }; ink.alpha = 255 }
            Ic.NOTE -> { c.drawRoundRect(-0.7f, -0.85f, 0.45f, 0.85f, 0.15f, 0.15f, ink); line(c, -0.4f, -0.4f, 0.2f, -0.4f); line(c, -0.4f, 0f, 0.2f, 0f)
                c.save(); c.translate(0.35f + 0.1f * sin(t * 4f) * 0.3f - 0.2f * k, 0.35f - 0.3f * k); c.rotate(45f); c.drawRect(-0.1f, -0.6f, 0.1f, 0.5f, inkFill); c.restore() }
            Ic.CLIP -> { c.drawRoundRect(-0.65f, -0.7f, 0.65f, 0.9f, 0.15f, 0.15f, ink); c.drawRoundRect(-0.3f, -0.95f, 0.3f, -0.45f, 0.12f, 0.12f, inkFill)
                val w = 0.4f + 0.3f * k; line(c, -w, 0.1f, w, 0.1f); line(c, -w, 0.5f, w * 0.6f, 0.5f) }
            Ic.HISTORY -> { c.drawCircle(0f, 0f, 0.8f, ink); c.save(); c.rotate(-p * 360f); line(c, 0f, 0f, 0f, -0.5f); line(c, 0f, 0f, 0.35f, 0.15f); c.restore()
                tmp.reset(); tmp.moveTo(-0.95f, -0.25f); tmp.lineTo(-0.78f, -0.02f); tmp.lineTo(-0.5f, -0.28f); st(c, tmp) }
            Ic.DANCE -> { c.translate(0f, -abs(sin(t * 4f)) * 0.18f - k * 0.2f); c.rotate(sin(t * 3f) * 10f + k * 25f)
                c.drawOval(-0.7f, 0.25f, -0.05f, 0.8f, inkFill); line(c, -0.08f, 0.5f, -0.08f, -0.8f); tmp.reset(); tmp.moveTo(-0.08f, -0.8f); tmp.quadTo(0.55f, -0.7f, 0.55f, -0.1f); st(c, tmp) }
            Ic.MASK -> { c.drawCircle(0f, 0f, 0.85f, ink); c.drawCircle(-0.3f, -0.25f, 0.1f, inkFill); c.drawCircle(0.3f, -0.25f, 0.1f, inkFill)
                tmp.reset(); val m = 0.32f * (1f - 2f * k); tmp.moveTo(-0.4f, 0.3f); tmp.quadTo(0f, 0.3f + m * 1.6f, 0.4f, 0.3f); st(c, tmp) }
            Ic.BELL -> { c.save(); c.rotate(sin(p * 18f) * 24f * (1f - p) + sin(t * 1.5f) * 4f, 0f, -0.9f)
                tmp.reset(); tmp.moveTo(-0.7f, 0.5f); tmp.quadTo(-0.6f, 0.4f, -0.55f, -0.1f); tmp.quadTo(-0.5f, -0.8f, 0f, -0.8f); tmp.quadTo(0.5f, -0.8f, 0.55f, -0.1f); tmp.quadTo(0.6f, 0.4f, 0.7f, 0.5f); tmp.close(); c.drawPath(tmp, inkFill)
                c.drawCircle(0f, 0.75f, 0.14f, inkFill); c.restore() }
            Ic.STOP -> { val s = 1f - 0.22f * k + 0.04f * sw; c.drawRoundRect(-0.6f * s, -0.6f * s, 0.6f * s, 0.6f * s, 0.15f, 0.15f, inkFill) }
            Ic.CLOSE -> { c.rotate(p * 180f); line(c, -0.6f, -0.6f, 0.6f, 0.6f); line(c, 0.6f, -0.6f, -0.6f, 0.6f) }
            Ic.USER -> { c.drawCircle(0f, -0.4f, 0.36f, inkFill); tmp.reset(); tmp.addArc(RectF(-0.75f, 0.1f, 0.75f, 1.5f), 180f, 180f); c.drawPath(tmp, inkFill)
                if (k > 0.05f) { c.save(); c.translate(0.6f, -0.7f - 0.5f * k); c.scale(0.4f, 0.4f); inkFill.alpha = (255 * (1f - p)).toInt(); heart(c); inkFill.alpha = 255; c.restore() } }
            Ic.KEY -> { c.rotate(p * 360f * 0f + sin(p * PI.toFloat() * 2f) * 25f); c.drawCircle(-0.4f, 0f, 0.4f, ink); line(c, 0f, 0f, 0.9f, 0f); line(c, 0.55f, 0f, 0.55f, 0.3f); line(c, 0.85f, 0f, 0.85f, 0.25f) }
            Ic.SAVE -> { c.drawRoundRect(-0.8f, -0.8f, 0.8f, 0.8f, 0.15f, 0.15f, ink); c.drawRect(-0.45f, -0.8f, 0.4f, -0.3f, inkFill)
                val dy = k * 0.2f; line(c, 0f, 0.0f + dy, 0f, 0.5f + dy); tmp.reset(); tmp.moveTo(-0.25f, 0.3f + dy); tmp.lineTo(0f, 0.55f + dy); tmp.lineTo(0.25f, 0.3f + dy); st(c, tmp) }
            Ic.TRASH -> { c.save(); c.rotate(-k * 35f, -0.6f, -0.5f); line(c, -0.75f, -0.5f, 0.75f, -0.5f); line(c, -0.2f, -0.5f, -0.2f, -0.75f); line(c, -0.2f, -0.75f, 0.2f, -0.75f); c.restore()
                tmp.reset(); tmp.moveTo(-0.6f, -0.3f); tmp.lineTo(-0.5f, 0.85f); tmp.lineTo(0.5f, 0.85f); tmp.lineTo(0.6f, -0.3f); st(c, tmp); line(c, -0.2f, -0.1f, -0.2f, 0.6f); line(c, 0.2f, -0.1f, 0.2f, 0.6f) }
            Ic.SPARK -> { c.rotate(p * 120f); star(c, 0f, 0f, 0.85f * (1f + 0.12f * sw)); star(c, 0.75f, -0.7f, 0.28f * (1f + sin(t * 5f) * 0.4f)); star(c, -0.8f, 0.7f, 0.2f * (1f + sin(t * 4f + 1f) * 0.5f)) }
            Ic.MOON -> { tmp.reset(); tmp.addCircle(-0.05f, 0f, 0.8f, Path.Direction.CW); val cut = Path().apply { addCircle(0.35f, -0.2f, 0.7f, Path.Direction.CW) }; tmp.op(cut, Path.Op.DIFFERENCE); c.drawPath(tmp, inkFill)
                val z = (t * 0.5f + p) % 1f; inkFill.alpha = (255 * (1f - z)).toInt(); c.drawText("z", 0.5f + z * 0.3f, -0.3f - z * 0.6f, Paint(inkFill).apply { textSize = 0.7f; typeface = Typeface.DEFAULT_BOLD }); inkFill.alpha = 255 }
            Ic.FOLDER -> { tmp.reset(); tmp.moveTo(-0.9f, -0.5f); tmp.lineTo(-0.3f, -0.5f); tmp.lineTo(-0.1f, -0.7f); tmp.lineTo(0.9f, -0.7f); tmp.lineTo(0.9f, 0.7f); tmp.lineTo(-0.9f, 0.7f); tmp.close(); st(c, tmp)
                val dy = -0.3f + 0.35f * ((t * 0.8f + p) % 1f); ink.alpha = 220; line(c, 0f, dy - 0.2f, 0f, dy + 0.3f); line(c, -0.2f, dy + 0.1f, 0f, dy + 0.3f); line(c, 0.2f, dy + 0.1f, 0f, dy + 0.3f); ink.alpha = 255 }
            Ic.COPY -> { c.drawRoundRect(-0.35f + k * 0.2f, -0.35f + k * 0.2f, 0.85f + k * 0.2f, 0.85f + k * 0.2f, 0.15f, 0.15f, ink); c.drawRoundRect(-0.85f, -0.85f, 0.35f, 0.35f, 0.15f, 0.15f, ink) }
            Ic.CHECK -> { tmp.reset(); tmp.moveTo(-0.7f, 0.05f); tmp.lineTo(-0.2f, 0.55f); tmp.lineTo(0.75f, -0.5f)
                val pm = PathMeasure(tmp, false); val seg = Path(); val f = if (p in 0.01f..0.99f) p else 1f; pm.getSegment(0f, pm.length * f, seg, true); ink.strokeWidth = 0.24f; c.drawPath(seg, ink); ink.strokeWidth = 0.16f }
            Ic.WARN -> { c.rotate(sin(t * 9f) * 3f * (if (p > 0f) 3f else 1f)); tmp.reset(); tmp.moveTo(0f, -0.85f); tmp.lineTo(0.9f, 0.75f); tmp.lineTo(-0.9f, 0.75f); tmp.close(); st(c, tmp); line(c, 0f, -0.25f, 0f, 0.25f); c.drawCircle(0f, 0.5f, 0.07f, inkFill) }
            Ic.BULB -> { c.drawCircle(0f, -0.2f, 0.55f, if (abs(sin(t * 1.3f)) > 0.2f || k > 0f) inkFill else ink); line(c, -0.25f, 0.55f, 0.25f, 0.55f); line(c, -0.18f, 0.8f, 0.18f, 0.8f)
                val a = 0.5f + 0.5f * sw + k; ink.alpha = (255 * a.coerceIn(0f, 1f)).toInt(); for (n in 0..4) { val an = Math.toRadians((-180.0 + n * 45.0)); line(c, cos(an).toFloat() * 0.75f, -0.2f + sin(an).toFloat() * 0.75f, cos(an).toFloat() * 0.98f, -0.2f + sin(an).toFloat() * 0.98f) }; ink.alpha = 255 }
            Ic.FILM -> { c.drawRoundRect(-0.85f, -0.3f, 0.85f, 0.8f, 0.12f, 0.12f, ink); c.save(); c.rotate(-k * 28f - 6f, -0.85f, -0.3f); c.drawRoundRect(-0.85f, -0.75f, 0.85f, -0.35f, 0.08f, 0.08f, inkFill); c.restore() }
            Ic.GEAR -> { c.rotate(p * 120f + t * 25f); for (n in 0 until 8) { c.save(); c.rotate(n * 45f); c.drawRoundRect(-0.12f, -0.95f, 0.12f, -0.6f, 0.05f, 0.05f, inkFill); c.restore() }; c.drawCircle(0f, 0f, 0.62f, ink); c.drawCircle(0f, 0f, 0.2f, inkFill) }
            Ic.SWAP -> { c.rotate(p * 180f); tmp.reset(); tmp.addArc(RectF(-0.7f, -0.7f, 0.7f, 0.7f), 200f, 130f); st(c, tmp); tmp.reset(); tmp.addArc(RectF(-0.7f, -0.7f, 0.7f, 0.7f), 20f, 130f); st(c, tmp)
                tmp.reset(); tmp.moveTo(0.35f, -0.85f); tmp.lineTo(0.62f, -0.5f); tmp.lineTo(0.2f, -0.45f); tmp.close(); c.drawPath(tmp, inkFill); tmp.reset(); tmp.moveTo(-0.35f, 0.85f); tmp.lineTo(-0.62f, 0.5f); tmp.lineTo(-0.2f, 0.45f); tmp.close(); c.drawPath(tmp, inkFill) }
            Ic.PLUG -> { val gap = 0.35f * (1f - k) + 0.1f * sw; c.drawRoundRect(-0.5f, -0.2f + gap, 0.5f, 0.5f + gap, 0.2f, 0.2f, inkFill); line(c, -0.25f, -0.2f + gap, -0.25f, -0.6f + gap); line(c, 0.25f, -0.2f + gap, 0.25f, -0.6f + gap); line(c, 0f, 0.5f + gap, 0f, 0.95f)
                line(c, -0.5f, -0.75f, 0.5f, -0.75f) }
            Ic.HEART -> { val s = 1f + 0.12f * abs(sin(t * 3f)) + 0.3f * k; c.scale(s, s); heart(c) }
        }
        ink.alpha = 255
    }
    private fun heart(c: Canvas) { tmp.reset(); tmp.moveTo(0f, 0.85f); tmp.cubicTo(-1.2f, -0.1f, -0.7f, -0.95f, 0f, -0.3f); tmp.cubicTo(0.7f, -0.95f, 1.2f, -0.1f, 0f, 0.85f); tmp.close(); c.drawPath(tmp, inkFill) }
    private fun star(c: Canvas, x: Float, y: Float, r: Float) { tmp.reset(); tmp.moveTo(x, y - r); tmp.quadTo(x, y, x + r, y); tmp.quadTo(x, y, x, y + r); tmp.quadTo(x, y, x - r, y); tmp.quadTo(x, y, x, y - r); tmp.close(); c.drawPath(tmp, inkFill) }
}
