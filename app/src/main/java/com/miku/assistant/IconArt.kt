package com.miku.assistant

import android.graphics.*
import kotlin.math.*

enum class Ic { PLAY, MIC, TORCH, TIMER, SCAN, CAMERA, SOUND, NOTE, CLIP, HISTORY, DANCE, MASK, BELL, STOP, CLOSE, USER, KEY, SAVE, TRASH, SPARK, MOON, FOLDER, COPY, CHECK, WARN, BULB, FILM, GEAR, SWAP, PLUG, HEART, HOME, GRID, CAL, NEXT, PREV, PLUS }

object IconArt {
    private val tmp = Path()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 0.15f; color = Color.WHITE }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }

    private fun path(c: Canvas, vararg pts: Float, close: Boolean = false) {
        tmp.reset(); tmp.moveTo(pts[0], pts[1])
        var i = 2
        while (i < pts.size) { tmp.lineTo(pts[i], pts[i + 1]); i += 2 }
        if (close) tmp.close()
        c.drawPath(tmp, ink)
    }
    private fun ln(c: Canvas, a: Float, b: Float, x: Float, y: Float) = c.drawLine(a, b, x, y, ink)
    private fun rr(c: Canvas, l: Float, t: Float, r: Float, b: Float, rad: Float) = c.drawRoundRect(l, t, r, b, rad, rad, ink)
    private fun arc(c: Canvas, cx: Float, cy: Float, r: Float, s: Float, sw: Float) { tmp.reset(); tmp.addArc(RectF(cx - r, cy - r, cx + r, cy + r), s, sw); c.drawPath(tmp, ink) }

    fun draw(c: Canvas, i: Ic, p: Float, t: Float, color: Int) {
        ink.color = color; dot.color = color
        draw(c, i, p, t)
        ink.color = Color.WHITE; dot.color = Color.WHITE
    }

    fun draw(c: Canvas, i: Ic, p: Float, t: Float) {
        val s = 1f - 0.08f * sin(p * PI.toFloat())
        c.scale(s, s)
        when (i) {
            Ic.PLAY -> path(c, -0.45f, -0.75f, 0.7f, 0f, -0.45f, 0.75f, close = true)
            Ic.MIC -> { rr(c, -0.3f, -0.85f, 0.3f, 0.15f, 0.3f); arc(c, 0f, 0.05f, 0.62f, 0f, 180f); ln(c, 0f, 0.67f, 0f, 0.88f); ln(c, -0.3f, 0.88f, 0.3f, 0.88f) }
            Ic.TORCH -> { path(c, -0.45f, -0.85f, 0.45f, -0.85f, 0.28f, -0.2f, -0.28f, -0.2f, close = true); rr(c, -0.28f, -0.2f, 0.28f, 0.85f, 0.12f); ln(c, 0f, 0.1f, 0f, 0.35f) }
            Ic.TIMER -> { c.drawCircle(0f, 0.12f, 0.7f, ink); ln(c, -0.2f, -0.85f, 0.2f, -0.85f); path(c, 0f, -0.32f, 0f, 0.12f, 0.3f, 0.12f) }
            Ic.SCAN -> { val a = 0.78f; val b = 0.35f
                path(c, -a, -a + b, -a, -a, -a + b, -a); path(c, a - b, -a, a, -a, a, -a + b)
                path(c, a, a - b, a, a, a - b, a); path(c, -a + b, a, -a, a, -a, a - b); ln(c, -0.5f, 0f, 0.5f, 0f) }
            Ic.CAMERA -> { rr(c, -0.85f, -0.5f, 0.85f, 0.72f, 0.2f); path(c, -0.38f, -0.5f, -0.22f, -0.8f, 0.22f, -0.8f, 0.38f, -0.5f); c.drawCircle(0f, 0.11f, 0.3f, ink) }
            Ic.SOUND -> { path(c, -0.85f, -0.3f, -0.45f, -0.3f, 0f, -0.7f, 0f, 0.7f, -0.45f, 0.3f, -0.85f, 0.3f, close = true); arc(c, 0.05f, 0f, 0.4f, -50f, 100f); arc(c, 0.05f, 0f, 0.78f, -50f, 100f) }
            Ic.NOTE -> { rr(c, -0.65f, -0.85f, 0.65f, 0.85f, 0.15f); ln(c, -0.33f, -0.35f, 0.33f, -0.35f); ln(c, -0.33f, 0f, 0.33f, 0f); ln(c, -0.33f, 0.35f, 0.05f, 0.35f) }
            Ic.CLIP -> { rr(c, -0.65f, -0.65f, 0.65f, 0.88f, 0.15f); rr(c, -0.3f, -0.9f, 0.3f, -0.45f, 0.12f); ln(c, -0.35f, 0.05f, 0.35f, 0.05f); ln(c, -0.35f, 0.45f, 0.15f, 0.45f) }
            Ic.HISTORY -> { c.drawCircle(0f, 0f, 0.75f, ink); path(c, 0f, -0.4f, 0f, 0f, 0.3f, 0.2f) }
            Ic.DANCE -> { c.drawCircle(-0.1f, 0.5f, 0.3f, ink); ln(c, 0.2f, 0.5f, 0.2f, -0.8f); tmp.reset(); tmp.moveTo(0.2f, -0.8f); tmp.quadTo(0.2f, -0.35f, 0.7f, -0.3f); c.drawPath(tmp, ink) }
            Ic.MASK -> { c.drawCircle(0f, 0f, 0.8f, ink); c.drawCircle(-0.3f, -0.18f, 0.07f, dot); c.drawCircle(0.3f, -0.18f, 0.07f, dot); arc(c, 0f, 0.05f, 0.42f, 25f, 130f) }
            Ic.BELL -> { tmp.reset(); tmp.moveTo(-0.6f, 0.45f); tmp.lineTo(0.6f, 0.45f); tmp.lineTo(0.42f, 0.3f); tmp.cubicTo(0.42f, 0.3f, 0.45f, -0.7f, 0f, -0.7f); tmp.cubicTo(-0.45f, -0.7f, -0.42f, 0.3f, -0.42f, 0.3f); tmp.close(); c.drawPath(tmp, ink); ln(c, -0.15f, 0.72f, 0.15f, 0.72f) }
            Ic.STOP -> rr(c, -0.6f, -0.6f, 0.6f, 0.6f, 0.15f)
            Ic.CLOSE -> { ln(c, -0.55f, -0.55f, 0.55f, 0.55f); ln(c, 0.55f, -0.55f, -0.55f, 0.55f) }
            Ic.USER -> { c.drawCircle(0f, -0.35f, 0.36f, ink); arc(c, 0f, 1.05f, 0.85f, 205f, 130f) }
            Ic.KEY -> { c.drawCircle(-0.4f, 0f, 0.35f, ink); ln(c, -0.05f, 0f, 0.85f, 0f); ln(c, 0.55f, 0f, 0.55f, 0.3f); ln(c, 0.82f, 0f, 0.82f, 0.25f) }
            Ic.SAVE -> { rr(c, -0.8f, -0.8f, 0.8f, 0.8f, 0.15f); path(c, -0.4f, -0.8f, -0.4f, -0.35f, 0.3f, -0.35f, 0.3f, -0.8f); rr(c, -0.45f, 0.05f, 0.45f, 0.8f, 0.08f) }
            Ic.TRASH -> { ln(c, -0.75f, -0.5f, 0.75f, -0.5f); path(c, -0.25f, -0.5f, -0.25f, -0.8f, 0.25f, -0.8f, 0.25f, -0.5f); path(c, -0.55f, -0.25f, -0.45f, 0.85f, 0.45f, 0.85f, 0.55f, -0.25f); ln(c, -0.2f, -0.05f, -0.2f, 0.6f); ln(c, 0.2f, -0.05f, 0.2f, 0.6f) }
            Ic.SPARK -> path(c, 0.15f, -0.85f, -0.5f, 0.1f, 0f, 0.1f, -0.15f, 0.85f, 0.5f, -0.15f, 0f, -0.15f, close = true)
            Ic.MOON -> { tmp.reset(); tmp.addCircle(-0.05f, 0f, 0.8f, Path.Direction.CW); val cut = Path().apply { addCircle(0.4f, -0.2f, 0.7f, Path.Direction.CW) }; tmp.op(cut, Path.Op.DIFFERENCE); c.drawPath(tmp, ink) }
            Ic.FOLDER -> path(c, -0.85f, -0.5f, -0.3f, -0.5f, -0.1f, -0.7f, 0.85f, -0.7f, 0.85f, 0.7f, -0.85f, 0.7f, close = true)
            Ic.COPY -> { rr(c, -0.3f, -0.3f, 0.8f, 0.8f, 0.14f); path(c, -0.55f, 0.35f, -0.8f, 0.35f, -0.8f, -0.8f, 0.35f, -0.8f, 0.35f, -0.55f) }
            Ic.CHECK -> path(c, -0.7f, 0.05f, -0.2f, 0.55f, 0.75f, -0.5f)
            Ic.WARN -> { path(c, 0f, -0.85f, 0.88f, 0.7f, -0.88f, 0.7f, close = true); ln(c, 0f, -0.25f, 0f, 0.15f); c.drawCircle(0f, 0.45f, 0.06f, dot) }
            Ic.BULB -> { c.drawCircle(0f, -0.25f, 0.55f, ink); ln(c, -0.25f, 0.5f, 0.25f, 0.5f); ln(c, -0.17f, 0.8f, 0.17f, 0.8f) }
            Ic.FILM -> { rr(c, -0.85f, -0.6f, 0.85f, 0.6f, 0.12f); ln(c, -0.45f, -0.6f, -0.45f, 0.6f); ln(c, 0.45f, -0.6f, 0.45f, 0.6f) }
            Ic.GEAR -> { c.drawCircle(0f, 0f, 0.5f, ink); c.drawCircle(0f, 0f, 0.18f, ink)
                for (n in 0 until 8) { val a = n * PI.toFloat() / 4f; ln(c, cos(a) * 0.5f, sin(a) * 0.5f, cos(a) * 0.82f, sin(a) * 0.82f) } }
            Ic.SWAP -> { path(c, -0.7f, -0.3f, 0.7f, -0.3f); path(c, 0.4f, -0.6f, 0.7f, -0.3f, 0.4f, 0f); path(c, 0.7f, 0.3f, -0.7f, 0.3f); path(c, -0.4f, 0f, -0.7f, 0.3f, -0.4f, 0.6f) }
            Ic.PLUG -> { ln(c, -0.25f, -0.85f, -0.25f, -0.35f); ln(c, 0.25f, -0.85f, 0.25f, -0.35f); rr(c, -0.5f, -0.35f, 0.5f, 0.3f, 0.2f); ln(c, 0f, 0.3f, 0f, 0.85f) }
            Ic.HEART -> { tmp.reset(); tmp.moveTo(0f, 0.8f); tmp.cubicTo(-1.1f, -0.1f, -0.7f, -0.9f, 0f, -0.3f); tmp.cubicTo(0.7f, -0.9f, 1.1f, -0.1f, 0f, 0.8f); tmp.close(); c.drawPath(tmp, ink) }
            Ic.HOME -> { path(c, -0.85f, 0f, 0f, -0.8f, 0.85f, 0f); path(c, -0.6f, -0.25f, -0.6f, 0.8f, 0.6f, 0.8f, 0.6f, -0.25f); path(c, -0.15f, 0.8f, -0.15f, 0.3f, 0.15f, 0.3f, 0.15f, 0.8f) }
            Ic.GRID -> { rr(c, -0.78f, -0.78f, -0.08f, -0.08f, 0.14f); rr(c, 0.08f, -0.78f, 0.78f, -0.08f, 0.14f); rr(c, -0.78f, 0.08f, -0.08f, 0.78f, 0.14f); rr(c, 0.08f, 0.08f, 0.78f, 0.78f, 0.14f) }
            Ic.CAL -> { rr(c, -0.8f, -0.62f, 0.8f, 0.8f, 0.15f); ln(c, -0.8f, -0.17f, 0.8f, -0.17f); ln(c, -0.4f, -0.88f, -0.4f, -0.42f); ln(c, 0.4f, -0.88f, 0.4f, -0.42f) }
            Ic.NEXT -> path(c, -0.25f, -0.65f, 0.35f, 0f, -0.25f, 0.65f)
            Ic.PREV -> path(c, 0.25f, -0.65f, -0.35f, 0f, 0.25f, 0.65f)
            Ic.PLUS -> { ln(c, 0f, -0.6f, 0f, 0.6f); ln(c, -0.6f, 0f, 0.6f, 0f) }
        }
    }
}
