package com.miku.assistant

import android.view.Choreographer
import android.widget.ImageView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Плавный аниматор пиксельной Мику.
 * Спрайт-кадры меняются по таймингам, а движение (прыжки, наклоны, сжатие) считается
 * процедурно каждый кадр Choreographer'а и сглаживается — поэтому всё идёт плавно.
 */
class MikuAnimator(private val view: ImageView) {

    class Fr(val name: String, val ms: Long)
    class Tf(var dx: Float = 0f, var dy: Float = 0f, var rot: Float = 0f, var sx: Float = 1f, var sy: Float = 1f)

    class Anim(
        val id: String,
        val frames: List<Fr>,
        val loop: Boolean = true,
        val speed: Float = 1f,
        val motion: (t: Float, tf: Tf) -> Unit = { _, _ -> }
    )

    private val d = view.resources.displayMetrics.density
    private val choreographer = Choreographer.getInstance()
    private var running = false
    private var cur: Anim = Registry.get("idle")
    private var startNs = 0L
    private var lastFrameIdx = -1
    private var lastTickNs = 0L
    private var onEnd: (() -> Unit)? = null
    private var overlayUntil = 0L
    private var overlayAnim: Anim? = null
    private var overlayEnd: (() -> Unit)? = null
    private val resCache = HashMap<String, Int>()
    private val bmpCache = HashMap<String, android.graphics.Bitmap>()
    private var lastHat: String? = null

    private fun frameBitmap(nm: String): android.graphics.Bitmap? {
        if (ModelPack.active) return ModelPack.frames[nm] ?: ModelPack.frames["idle"]
        bmpCache[nm]?.let { return it }
        var k = nm
        var r = view.resources.getIdentifier("miku_$k", "drawable", view.context.packageName)
        var n = 0
        while (r == 0 && n++ < 8) { k = ModelPack.fallbackOf(k) ?: "idle"; r = view.resources.getIdentifier("miku_$k", "drawable", view.context.packageName) }
        if (r == 0) return null
        return android.graphics.BitmapFactory.decodeResource(view.resources, r)?.also { bmpCache[nm] = it }
    }
    private var seenPack = 0
    private val tf = Tf()
    private val target = Tf()

    /** 1 — смотрит вправо, -1 — влево */
    var facing = 1
    /** минимальный интервал между обновлениями, мс (экономия батареи) */
    var minFrameMs = 16L
    /** множитель скорости анимации (например, под громкость музыки) */
    var tempo = 1f
    /** дополнительный наклон от перетаскивания, градусы */
    var extraRot = 0f
    /** вызывается каждый кадр: dt в секундах (для ходьбы по экрану) */
    var onTick: ((dtSec: Float) -> Unit)? = null

    val currentId: String get() = overlayAnim?.id ?: cur.id

    private val callback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!running) return
            if (lastTickNs == 0L || (frameTimeNanos - lastTickNs) / 1_000_000L >= minFrameMs) {
                val dt = if (lastTickNs == 0L) 0.016f else ((frameTimeNanos - lastTickNs) / 1e9f).coerceAtMost(0.1f)
                lastTickNs = frameTimeNanos
                step(frameTimeNanos, dt)
            }
            choreographer.postFrameCallback(this)
        }
    }

    fun start() {
        if (running) return
        running = true
        lastTickNs = 0L
        choreographer.postFrameCallback(callback)
    }

    fun stop() {
        running = false
        choreographer.removeFrameCallback(callback)
    }

    /** Зациклить анимацию по имени. */
    fun play(id: String, force: Boolean = false) {
        if (cur.id == id && (overlayAnim == null || !force)) return
        if (overlayAnim != null && !force) { cur = Registry.get(id); onEnd = null; return }
        overlayAnim = null
        cur = Registry.get(id)
        startNs = 0L
        lastFrameIdx = -1
        onEnd = null
    }

    /** Разовая реакция поверх текущего состояния (моргание, помахать, подпрыгнуть). */
    fun react(id: String, then: (() -> Unit)? = null) {
        val a = Registry.get(id)
        overlayAnim = a
        overlayEnd = then
        overlayUntil = 0L
        startNs = 0L
        lastFrameIdx = -1
    }

    val isReacting: Boolean get() = overlayAnim != null

    private fun step(now: Long, dt: Float) {
        if (seenPack != ModelPack.version) { seenPack = ModelPack.version; cur = Registry.get(cur.id); lastFrameIdx = -1 }
        if (startNs == 0L) startNs = now
        val a = overlayAnim ?: cur
        val t = ((now - startNs) / 1e9f) * a.speed * tempo
        val total = a.frames.sumOf { it.ms }.toFloat() / 1000f
        var tt = t
        if (total > 0f) {
            if (a.loop) tt = t % total
            else if (t >= total) {
                if (overlayAnim != null) {
                    val cb = overlayEnd
                    overlayAnim = null; overlayEnd = null
                    startNs = 0L; lastFrameIdx = -1
                    cb?.invoke()
                } else {
                    val cb = onEnd; onEnd = null
                    cb?.invoke()
                }
                return
            }
        }
        // выбор кадра
        var acc = 0f
        var idx = a.frames.size - 1
        for (i in a.frames.indices) {
            acc += a.frames[i].ms / 1000f
            if (tt < acc) { idx = i; break }
        }
        val hat = MikuCal.hatKind(view.context)
        if (hat != lastHat) { lastHat = hat; lastFrameIdx = -1 }
        if (idx != lastFrameIdx) {
            lastFrameIdx = idx
            val nm = a.frames[idx].name
            val hatBmp = if (hat != null) frameBitmap(nm) else null
            if (hatBmp != null) {
                view.setImageDrawable(Hats.drawable(view.context, nm, hatBmp, hat!!))
            } else if (ModelPack.active) {
                ModelPack.drawableFor(view.context, nm)?.let { view.setImageDrawable(it) }
            } else {
                val resId = resCache.getOrPut(nm) {
                    var k = nm
                    var r = view.resources.getIdentifier("miku_$k", "drawable", view.context.packageName)
                    var n = 0
                    while (r == 0 && n++ < 8) { k = ModelPack.fallbackOf(k) ?: "idle"; r = view.resources.getIdentifier("miku_$k", "drawable", view.context.packageName) }
                    r
                }
                if (resId != 0) view.setImageResource(resId)
            }
        }
        // процедурное движение
        target.dx = 0f; target.dy = 0f; target.rot = 0f; target.sx = 1f; target.sy = 1f
        a.motion(t, target)
        target.rot += extraRot
        val k = 1f - exp(-dt * 18f) // экспоненциальное сглаживание, не зависит от fps
        tf.dx += (target.dx - tf.dx) * k
        tf.dy += (target.dy - tf.dy) * k
        tf.rot += (target.rot - tf.rot) * k
        tf.sx += (target.sx - tf.sx) * k
        tf.sy += (target.sy - tf.sy) * k
        view.pivotX = view.width / 2f
        view.pivotY = view.height * 0.92f // качается от «ног»
        view.translationX = tf.dx * d
        view.translationY = tf.dy * d
        view.rotation = tf.rot
        view.scaleX = tf.sx * facing
        view.scaleY = tf.sy
        onTick?.invoke(dt)
    }

    /** Реестр анимаций. */
    object Registry {
        private val map = HashMap<String, Anim>()
        fun isLoop(id: String) = get(id).loop
        fun get(id: String): Anim = ModelPack.anims[id] ?: ModelPack.aliases[id]?.let { ModelPack.anims[it] ?: map[it] } ?: map[id] ?: map["idle"]!!
        val ids: List<String> get() = map.keys.sorted()
        private fun fr(vararg p: Pair<String, Int>) = p.map { Fr(it.first, it.second.toLong()) }
        private fun s(t: Float, hz: Float, ph: Float = 0f) = sin(2f * PI.toFloat() * hz * t + ph)
        private fun reg(a: Anim) { map[a.id] = a }
        private fun pr(t: Float, d: Float) = (t / d).coerceIn(0f, 1f)

        init {
            reg(Anim("idle", fr("idle" to 420, "idle2" to 320, "idle" to 420, "idle3" to 320)) { t, o ->
                o.dy = s(t, 0.5f) * -1.2f; o.sy = 1f + s(t, 0.5f) * 0.012f; o.sx = 1f - s(t, 0.5f) * 0.008f
            })
            reg(Anim("blink", fr("blink" to 110), loop = false) { _, _ -> })
            reg(Anim("look", fr("look_l" to 500, "idle" to 250, "look_r" to 500, "idle" to 250), loop = false) { t, o ->
                o.dy = s(t, 0.5f) * -1f
            })
            reg(Anim("talk", fr("talk1" to 110, "talk3" to 130, "idle" to 90, "talk2" to 120, "talk1" to 100, "idle" to 120)) { t, o ->
                o.dy = abs(s(t, 3.2f)) * -2f; o.rot = s(t, 1.1f) * 1.5f
            })
            reg(Anim("walk", fr("walk1" to 120, "walk2" to 100, "walk3" to 120, "walk4" to 100)) { t, o ->
                o.dy = -abs(s(t, 4.2f)) * 3f; o.rot = s(t, 2.1f) * 3f
            })
            reg(Anim("run", fr("walk1" to 70, "walk2" to 60, "walk3" to 70, "walk4" to 60)) { t, o ->
                o.dy = -abs(s(t, 7f)) * 4f; o.rot = 6f; o.sx = 1.04f; o.sy = 0.97f
            })
            reg(Anim("think", fr("think1" to 450, "think2" to 450, "think3" to 600, "idle" to 250)) { t, o ->
                o.rot = s(t, 0.4f) * 3f; o.dy = s(t, 0.8f) * -1f
            })
            reg(Anim("happy", fr("happy" to 220, "happy2" to 200, "happy" to 220, "laugh2" to 200)) { t, o ->
                o.dy = -abs(s(t, 2.2f)) * 9f; o.sy = 1f + 0.05f * s(t, 4.4f, 1.5f); o.sx = 1f - 0.03f * s(t, 4.4f, 1.5f)
            })
            reg(Anim("hop", fr("happy2" to 260, "happy" to 160, "idle" to 120), loop = false) { t, o ->
                val p = (t / 0.54f).coerceIn(0f, 1f)
                o.dy = -sin(p * PI.toFloat()) * 12f
                o.sy = if (p < 0.12f) 0.88f else if (p > 0.88f) 0.92f else 1.08f
                o.sx = 2f - o.sy
            })
            reg(Anim("cheer", fr("cheer1" to 200, "cheer2" to 200)) { t, o ->
                o.dy = -abs(s(t, 2.5f)) * 8f; o.rot = s(t, 1.25f) * 4f
            })
            reg(Anim("laugh", fr("laugh1" to 130, "laugh2" to 130)) { t, o ->
                o.dy = s(t, 4f) * -3f; o.rot = s(t, 6f) * 2f
            })
            reg(Anim("wave", fr("wave1" to 170, "wave2" to 170, "wave3" to 170, "wave2" to 170, "wave1" to 170, "wave2" to 170, "wave3" to 170, "idle" to 200), loop = false) { t, o ->
                o.rot = s(t, 1.2f) * 2f
            })
            reg(Anim("dance", fr("dance1" to 240, "dance2" to 200, "dance3" to 240, "dance4" to 220)) { t, o ->
                o.dy = -abs(s(t, 2f)) * 6f; o.rot = s(t, 1f) * 7f; o.dx = s(t, 1f) * 3f
                o.sy = 1f + 0.04f * s(t, 4f); o.sx = 1f - 0.03f * s(t, 4f)
            })
            reg(Anim("dance_fast", fr("dance1" to 120, "dance4" to 110, "dance3" to 120, "dance2" to 110, "dance4" to 110)) { t, o ->
                o.dy = -abs(s(t, 4f)) * 8f; o.rot = s(t, 2f) * 9f; o.dx = s(t, 2f) * 4f
            })
            reg(Anim("surprised", fr("surprised" to 200, "surprised2" to 400), loop = false) { t, o ->
                val p = (t / 0.25f).coerceIn(0f, 1f)
                o.dy = -sin(p * PI.toFloat()) * 8f; o.sy = 1.1f - 0.1f * p; o.sx = 0.92f + 0.08f * p
            })
            reg(Anim("held", fr("held" to 300, "surprised2" to 300)) { t, o ->
                o.sy = 1.05f; o.sx = 0.96f; o.rot = s(t, 2f) * 4f
            })
            reg(Anim("sleep", fr("sleep" to 900, "sleep2" to 900, "sleep3" to 900, "sleep2" to 900)) { t, o ->
                o.dy = s(t, 0.28f) * -0.8f; o.sy = 1f + 0.02f * s(t, 0.28f); o.rot = -3f
            })
            reg(Anim("yawn", fr("idle" to 250, "yawn" to 1400, "blink" to 250, "idle" to 200), loop = false) { t, o ->
                val p = (t / 1.5f).coerceIn(0f, 1f)
                o.sy = 1f + 0.05f * sin(p * PI.toFloat()); o.dy = -2f * sin(p * PI.toFloat())
            })
            reg(Anim("love", fr("love1" to 380, "love2" to 380)) { t, o ->
                o.dy = s(t, 1.3f) * -3f; o.rot = s(t, 0.65f) * 4f
                o.sx = 1f + 0.03f * s(t, 2.6f); o.sy = 1f + 0.03f * s(t, 2.6f)
            })
            reg(Anim("pet", fr("love1" to 260, "love2" to 260, "love1" to 260, "happy" to 200), loop = false) { t, o ->
                o.dy = -abs(s(t, 1.7f)) * 5f; o.rot = s(t, 2f) * 5f
            })
            reg(Anim("shy", fr("shy" to 600, "idle" to 200, "shy" to 600), loop = false) { t, o ->
                o.rot = s(t, 1.2f) * 3f; o.dx = s(t, 1.2f) * 1.5f
            })
            reg(Anim("wink", fr("wink" to 650, "idle" to 150), loop = false) { _, o -> o.rot = 2f })
            reg(Anim("sparkle", fr("sparkle" to 280, "happy" to 200, "sparkle" to 280, "happy2" to 200)) { t, o ->
                o.dy = -abs(s(t, 1.6f)) * 5f; o.rot = s(t, 0.8f) * 3f
            })
            reg(Anim("sad", fr("sad" to 700, "sad2" to 700)) { t, o ->
                o.dy = 2f + s(t, 0.5f) * -0.8f; o.sy = 0.97f; o.rot = s(t, 0.3f) * 1.5f
            })
            reg(Anim("angry", fr("angry" to 150, "idle" to 90)) { t, o ->
                o.dx = s(t, 9f) * 2f; o.sy = 1f + 0.03f * s(t, 4.5f)
            })
            reg(Anim("excited", fr("excited" to 160, "happy2" to 140, "excited" to 160, "cheer2" to 140)) { t, o ->
                o.dy = -abs(s(t, 3f)) * 11f; o.rot = s(t, 1.5f) * 6f; o.sy = 1f + 0.06f * s(t, 6f, 1.5f); o.sx = 1f - 0.04f * s(t, 6f, 1.5f)
            })
            reg(Anim("proud", fr("proud" to 600, "happy" to 500), loop = false) { t, o ->
                val k = sin(pr(t, 1.1f) * PI.toFloat()); o.dy = -4f * k; o.sy = 1f + 0.05f * k; o.sx = 1f - 0.02f * k
            })
            reg(Anim("sleepy", fr("sleepy" to 700, "yawn" to 1000, "sleepy" to 600), loop = false) { t, o ->
                val k = sin(pr(t, 2.3f) * PI.toFloat()); o.rot = -4f * k; o.dy = 2f * k; o.sy = 0.98f
            })
            reg(Anim("confused", fr("confused" to 450, "think2" to 450, "confused" to 450), loop = false) { t, o ->
                o.rot = s(t, 1.4f) * 6f; o.dx = s(t, 0.7f) * 2f
            })
            reg(Anim("scared", fr("scared" to 90, "surprised" to 90)) { t, o ->
                o.dx = s(t, 14f) * 2.5f; o.sy = 1.06f; o.sx = 0.96f
            })
            reg(Anim("annoyed", fr("annoyed" to 300, "angry" to 200, "annoyed" to 300), loop = false) { t, o ->
                o.dx = s(t, 7f) * 1.5f; o.sy = 1f + 0.03f * s(t, 3f)
            })
            reg(Anim("dizzy", fr("dizzy" to 220, "surprised2" to 220, "dizzy" to 220, "surprised2" to 220, "dizzy" to 220, "surprised2" to 220), loop = false) { t, o ->
                o.rot = s(t, 2.2f) * 14f; o.dx = s(t, 1.1f) * 5f; o.dy = abs(s(t, 1.1f)) * -2f
            })
            reg(Anim("bored", fr("bored" to 900, "look_l" to 600, "bored" to 900, "look_r" to 600), loop = false) { t, o ->
                o.rot = s(t, 0.3f) * 3f; o.dy = 1.5f
            })
            reg(Anim("nod", fr("idle" to 140, "happy" to 160, "idle" to 140, "happy" to 160), loop = false) { t, o ->
                val k = abs(s(t, 1.7f)); o.dy = 3f * k; o.sy = 1f - 0.05f * k
            })
            reg(Anim("shake_no", fr("idle" to 100, "annoyed" to 120, "idle" to 100, "annoyed" to 120, "idle" to 100), loop = false) { t, o ->
                o.dx = s(t, 4.5f) * 5f; o.rot = s(t, 4.5f) * 7f
            })
            reg(Anim("spin", fr("surprised" to 350, "happy2" to 350), loop = false) { t, o ->
                val p = pr(t, 0.7f); o.sx = kotlin.math.cos(2f * PI.toFloat() * p); o.dy = -sin(p * PI.toFloat()) * 14f
            })
            reg(Anim("bow", fr("shy" to 400, "idle" to 300), loop = false) { t, o ->
                val k = sin(pr(t, 0.7f) * PI.toFloat()); o.rot = 12f * k; o.dy = 2f * k
            })
            reg(Anim("clap", fr("happy" to 140, "happy2" to 140)) { t, o ->
                o.sy = 1f + 0.05f * abs(s(t, 5f)); o.dy = -abs(s(t, 3.5f)) * 3f
            })
            reg(Anim("giggle", fr("giggle" to 120, "laugh2" to 120, "giggle" to 120, "laugh2" to 120, "giggle" to 120, "idle" to 120), loop = false) { t, o ->
                o.dy = s(t, 6f) * -2.5f; o.rot = s(t, 8f) * 2.5f
            })
            reg(Anim("cry", fr("cry" to 400, "sad2" to 400)) { t, o ->
                o.dy = 2f; o.dx = s(t, 8f) * 0.8f; o.sy = 0.96f
            })
            reg(Anim("hug", fr("hug" to 500, "love2" to 400, "hug" to 500), loop = false) { t, o ->
                val k = sin(pr(t, 1.4f) * PI.toFloat()); o.sx = 1f + 0.08f * k; o.sy = 1f + 0.04f * k; o.dy = -2f * k
            })
            reg(Anim("stretch", fr("idle" to 200, "yawn" to 700, "happy" to 250), loop = false) { t, o ->
                val k = sin(pr(t, 1.15f) * PI.toFloat()); o.sy = 1f + 0.12f * k; o.sx = 1f - 0.06f * k
            })
            reg(Anim("peek", fr("look_l" to 500, "look_r" to 500, "surprised" to 300), loop = false) { t, o ->
                o.dx = s(t, 0.8f) * 3f; o.rot = s(t, 0.8f) * 3f
            })
            reg(Anim("sigh", fr("sad" to 500, "sad2" to 500, "idle" to 250), loop = false) { t, o ->
                val k = sin(pr(t, 1.25f) * PI.toFloat()); o.sy = 1f - 0.04f * k; o.dy = 2.5f * k
            })
            reg(Anim("wiggle", fr("happy" to 120, "happy2" to 120, "happy" to 120, "happy2" to 120), loop = false) { t, o ->
                val d = 1f - pr(t, 0.5f); o.rot = s(t, 6f) * 8f * d; o.dx = s(t, 6f) * 3f * d
            })
            reg(Anim("poke", fr("surprised" to 120, "idle" to 160), loop = false) { t, o ->
                val k = sin(pr(t, 0.28f) * PI.toFloat()); o.sx = 1f + 0.12f * k; o.sy = 1f - 0.12f * k
            })
            reg(Anim("land", fr("surprised2" to 120, "idle" to 160), loop = false) { t, o ->
                val p = (t / 0.28f).coerceIn(0f, 1f)
                o.sy = 0.84f + 0.16f * p * p; o.sx = 2f - o.sy - 0.0f
            })
        }
    }
}
