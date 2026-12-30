package com.miku.assistant

import android.accessibilityservice.AccessibilityService
import android.provider.MediaStore
import android.content.ContentValues
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class AssistantAccessibilityService : AccessibilityService() {

    companion object {
        var instance: AssistantAccessibilityService? = null
        /** последнее приложение на экране (без SystemUI, клавиатуры и самой Мику) */
        @Volatile var currentPkg: String = ""
        var onAppChanged: ((String) -> Unit)? = null
        @Volatile var screenOnAt = 0L
    }

    private val lastElementCoords = mutableMapOf<Int, Point>()
    /** Реальный размер последнего скриншота = система координат жестов. */
    @Volatile var lastShotW = 0
    @Volatile var lastShotH = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        registerReceiver(object : android.content.BroadcastReceiver() {
            override fun onReceive(c: android.content.Context?, i: android.content.Intent?) { screenOnAt = android.os.SystemClock.elapsedRealtime() }
        }, android.content.IntentFilter(android.content.Intent.ACTION_SCREEN_ON), android.content.Context.RECEIVER_NOT_EXPORTED)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        val pl = pkg.lowercase()
        val dedicated = listOf("screenshot", "screenrecord", "smartcapture").any { it in pl }
        val cls = event.className?.toString().orEmpty().lowercase()
        val sysShot = "systemui" in pl && (event.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED || "screenshot" in cls || "screenrecord" in cls)
        if (dedicated || sysShot) {
            val txt = event.text.joinToString(" ")
            if (txt.isNotBlank()) NotifStore.classify(txt)?.let { NotifStore.fireSystem(it) }
        }
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (pkg.isEmpty() || pkg == packageName || pkg.startsWith("com.android.systemui") || pkg.contains("inputmethod") || pkg.contains("keyboard")) return
        if (pkg != currentPkg) { currentPkg = pkg; onAppChanged?.invoke(pkg) }
    }

    override fun onInterrupt() {}

    private var volDownTime = 0L
    private var volTriggered = false

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN && PrefsManager(this).volumeButtonSummon && !PrefsManager(this).mascotDismissed) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0) {
                        volDownTime = System.currentTimeMillis()
                        volTriggered = false
                    } else if (!volTriggered && System.currentTimeMillis() - volDownTime >= 600L) {
                        volTriggered = true
                        val svc = Intent(this, FloatingMascotService::class.java).apply {
                            putExtra("start_voice", true)
                        }
                        startForegroundService(svc)
                        return true
                    }
                }
                KeyEvent.ACTION_UP -> {
                    if (volTriggered) {
                        volTriggered = false
                        return true
                    }
                }
            }
        }
        return super.onKeyEvent(event)
    }


    override fun onDestroy() {
        super.onDestroy()
        instance = null
    }

    private fun getActiveAppRoot(): AccessibilityNodeInfo? {
        val appWindow = windows?.firstOrNull { win ->
            val pkg = win.root?.packageName?.toString().orEmpty()
            win.type == AccessibilityWindowInfo.TYPE_APPLICATION && pkg != packageName
        }
        return appWindow?.root ?: rootInActiveWindow
    }

    fun dumpScreenElements(): String {
        val root = getActiveAppRoot() ?: return "[]"
        val arr = JSONArray()
        collectNodes(root, arr, 0)
        return arr.toString()
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, arr: JSONArray, depth: Int) {
        if (node == null || depth > 18 || arr.length() >= 160) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val resId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()

        val isInteractive = node.isClickable || node.isEditable || node.isCheckable
        // кнопки БЕЗ подписи тоже попадают в список (их читают по иконке на скриншоте)
        if (rect.width() > 6 && rect.height() > 6 && (isInteractive || text.isNotEmpty() || desc.isNotEmpty())) {
            val obj = JSONObject()
            if (text.isNotEmpty()) obj.put("text", text.take(60))
            if (desc.isNotEmpty()) obj.put("desc", desc.take(60))
            if (resId.isNotEmpty() && text.isEmpty() && desc.isEmpty()) obj.put("id", resId.take(40))
            if (text.isEmpty() && desc.isEmpty()) {
                val dm = resources.displayMetrics
                val v = when { rect.centerY() < dm.heightPixels / 3 -> "верх"; rect.centerY() > dm.heightPixels * 2 / 3 -> "низ"; else -> "середина" }
                val h = when { rect.centerX() < dm.widthPixels / 3 -> "лево"; rect.centerX() > dm.widthPixels * 2 / 3 -> "право"; else -> "центр" }
                obj.put("icon", true)
                obj.put("cls", node.className?.toString()?.substringAfterLast('.').orEmpty().take(20))
                obj.put("pos", "$v-$h")
            }
            obj.put("x", rect.centerX())
            obj.put("y", rect.centerY())
            obj.put("l", rect.left); obj.put("t", rect.top); obj.put("r", rect.right); obj.put("b", rect.bottom)
            if (node.isChecked) obj.put("checked", true)
            if (node.isSelected) obj.put("selected", true)
            if (!node.isEnabled) obj.put("disabled", true)
            if (node.isScrollable) obj.put("scroll", true)
            if (node.isClickable) obj.put("click", true)
            if (node.isEditable) obj.put("edit", true)
            arr.put(obj)
        }
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), arr, depth + 1)
        }
    }


    fun getCoordsById(id: Int): Point? = lastElementCoords[id]

    fun captureAnnotatedScreenBase64(fast: Boolean = false, marks: List<Point> = emptyList()): Pair<String?, String> {
        val root = getActiveAppRoot()
        val boxes = mutableListOf<Triple<Int, Rect, String>>()
        lastElementCoords.clear()
        if (root != null && !fast) {
            val rawNodes = JSONArray()
            collectNodes(root, rawNodes, 0)
            var nextId = 1
            for (i in 0 until rawNodes.length()) {
                val o = rawNodes.getJSONObject(i)
                val cx = o.optInt("x", -1)
                val cy = o.optInt("y", -1)
                val isClick = o.optBoolean("click", false) || o.optBoolean("edit", false)
                if (cx > 0 && cy > 0 && (isClick || nextId <= 70)) {
                    val id = nextId++
                    lastElementCoords[id] = Point(cx, cy)
                    val label = o.optString("text", o.optString("desc", o.optString("id", ""))).take(28).ifBlank { "значок ${o.optString("cls")} ${o.optString("pos")}" }
                    val r = if (o.has("l") && o.optInt("r") - o.optInt("l") in 8..700 && o.optInt("b") - o.optInt("t") in 8..500)
                        Rect(o.optInt("l"), o.optInt("t"), o.optInt("r"), o.optInt("b")) else Rect(cx - 28, cy - 18, cx + 28, cy + 18)
                    boxes.add(Triple(id, r, label))
                    if (nextId > 70) break
                }
            }
        }
        val elementsSummary = boxes.joinToString("; ") { (id, r, lbl) ->
            "#$id[$lbl]@(${lastElementCoords[id]?.x},${lastElementCoords[id]?.y})"
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null to elementsSummary

        var resultB64: String? = null
        val latch = CountDownLatch(1)
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hwBuf = screenshot.hardwareBuffer
                            val bmp = Bitmap.wrapHardwareBuffer(hwBuf, screenshot.colorSpace)
                            if (bmp != null) {
                                val soft = bmp.copy(Bitmap.Config.ARGB_8888, true)
                                val sw = soft.width.toFloat()
                                val sh = soft.height.toFloat()
                                lastShotW = soft.width; lastShotH = soft.height
                                val targetW = if (fast) 640 else 960
                                val targetH = (sh * (targetW / sw)).toInt().coerceAtLeast(1)
                                val scaled = Bitmap.createScaledBitmap(soft, targetW, targetH, true)
                                val canvas = Canvas(scaled)
                                val sx = targetW / sw
                                val sy = targetH / sh

                                val gridPaint = Paint().apply {
                                    color = Color.argb(95, 0, 229, 204)
                                    strokeWidth = 1.5f
                                    textSize = 18f
                                }
                                for (step in 1..9) {
                                    val gx = (targetW * step / 10f)
                                    val gy = (targetH * step / 10f)
                                    canvas.drawLine(gx, 0f, gx, targetH.toFloat(), gridPaint)
                                    canvas.drawLine(0f, gy, targetW.toFloat(), gy, gridPaint)
                                    canvas.drawText("x=${step * 100}", gx + 4f, 22f, gridPaint)
                                    canvas.drawText("y=${step * 100}", 6f, gy - 4f, gridPaint)
                                }

                                val boxPaint = Paint().apply {
                                    color = Color.argb(200, 255, 77, 141)
                                    style = Paint.Style.STROKE
                                    strokeWidth = 2.5f
                                }
                                val tagBg = Paint().apply {
                                    color = Color.argb(215, 11, 45, 50)
                                    style = Paint.Style.FILL
                                }
                                val tagTxt = Paint().apply {
                                    color = Color.WHITE
                                    textSize = 17f
                                    isFakeBoldText = true
                                }
                                for ((id, rect, _) in boxes) {
                                    val l0 = rect.left * sx; val t0 = rect.top * sy
                                    canvas.drawRect(l0, t0, rect.right * sx, rect.bottom * sy, boxPaint)
                                    canvas.drawRect(l0, t0 - 16f, l0 + 40f, t0, tagBg)
                                    canvas.drawText("#$id", l0 + 2f, t0 - 3f, tagTxt)
                                    val cxp = rect.centerX() * sx; val cyp = rect.centerY() * sy
                                    canvas.drawCircle(cxp, cyp, 3f, boxPaint)
                                }

                                // красные крестики — куда нажимала на прошлом шаге
                                val markPaint = Paint().apply { color = Color.RED; style = Paint.Style.STROKE; strokeWidth = 3f }
                                for (m in marks.take(12)) {
                                    val mx = m.x * sx; val my = m.y * sy
                                    canvas.drawCircle(mx, my, 13f, markPaint)
                                    canvas.drawLine(mx - 20f, my, mx + 20f, my, markPaint)
                                    canvas.drawLine(mx, my - 20f, mx, my + 20f, markPaint)
                                }
                                val baos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, if (fast) 74 else 88, baos)
                                resultB64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                                scaled.recycle()
                                soft.recycle()
                                bmp.recycle()
                            }
                            hwBuf.close()
                        } catch (_: Exception) {
                        } finally {
                            latch.countDown()
                        }
                    }
                    override fun onFailure(errorCode: Int) { latch.countDown() }
                }
            )
            latch.await(1800, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {}
        return resultB64 to elementsSummary
    }

    fun captureScreenBase64(targetW: Int = 720): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        var resultB64: String? = null
        val latch = CountDownLatch(1)
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        try {
                            val hwBuf = screenshot.hardwareBuffer
                            val bmp = Bitmap.wrapHardwareBuffer(hwBuf, screenshot.colorSpace)
                            if (bmp != null) {
                                val soft = bmp.copy(Bitmap.Config.ARGB_8888, false)
                                val targetH = (soft.height * (targetW.toFloat() / soft.width)).toInt().coerceAtLeast(1)
                                val scaled = Bitmap.createScaledBitmap(soft, targetW, targetH, true)
                                val baos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                                resultB64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                                scaled.recycle()
                                soft.recycle()
                                bmp.recycle()
                            }
                            hwBuf.close()
                        } catch (_: Exception) {
                        } finally {
                            latch.countDown()
                        }
                    }

                    override fun onFailure(errorCode: Int) {
                        latch.countDown()
                    }
                }
            )
            latch.await(1500, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
        }
        return resultB64
    }


    /** Saves a user-opted-in snapshot to Pictures/Miku Moments. Android's system capture callback
     * is used; this does not start a recording or silently capture video. */
    fun saveCurrentScreenshotToGallery(title: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        var saved = false
        val latch = CountDownLatch(1)
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hw = screenshot.hardwareBuffer
                        val wrapped = Bitmap.wrapHardwareBuffer(hw, screenshot.colorSpace)
                        val bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                        if (bitmap != null) {
                            val values = ContentValues().apply {
                                put(MediaStore.Images.Media.DISPLAY_NAME, "Miku_${System.currentTimeMillis()}.jpg")
                                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Miku Moments")
                                put(MediaStore.Images.Media.TITLE, title)
                            }
                            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                            if (uri != null) contentResolver.openOutputStream(uri)?.use { out ->
                                saved = bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
                            }
                            bitmap.recycle()
                            wrapped.recycle()
                        }
                        hw.close()
                    } catch (_: Exception) { saved = false } finally { latch.countDown() }
                }
                override fun onFailure(errorCode: Int) { latch.countDown() }
            })
            latch.await(1800, TimeUnit.MILLISECONDS)
        } catch (_: Exception) { return false }
        return saved
    }

    fun findCoordsByText(query: String): Point? {
        val q = query.lowercase().trim()
        if (q.isEmpty()) return null
        val root = getActiveAppRoot() ?: return null
        val node = findNodeByTextOrId(root, q) ?: return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return if (rect.centerX() > 0 && rect.centerY() > 0) Point(rect.centerX(), rect.centerY()) else null
    }

    fun findEditableCoords(query: String): Point? {
        val root = getActiveAppRoot() ?: return null
        val node = if (query.isNotBlank()) {
            findNodeByTextOrId(root, query.lowercase()) ?: findFirstEditable(root)
        } else {
            findFirstEditable(root)
        } ?: return null
        val rect = Rect()
        node.getBoundsInScreen(rect)
        return Point(rect.centerX(), rect.centerY())
    }

    /** Притягивает точку к ближайшей кликабельной кнопке: тап не «мажет» по краю/пустому месту. */
    fun snapToClickable(x: Int, y: Int): Point {
        val root = getActiveAppRoot() ?: return Point(x, y)
        val dm = resources.displayMetrics
        val maxArea = dm.widthPixels.toLong() * dm.heightPixels * 22 / 100
        val reach = 38f * dm.density
        var inside: Rect? = null; var insideArea = Long.MAX_VALUE
        var near: Rect? = null; var nearDist = Double.MAX_VALUE
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 18) return
            if (n.isClickable && n.isEnabled && n.isVisibleToUser) {
                val r = Rect(); n.getBoundsInScreen(r)
                val a = r.width().toLong() * r.height()
                if (a in 100..maxArea) {
                    if (r.contains(x, y)) { if (a < insideArea) { inside = Rect(r); insideArea = a } }
                    else {
                        val dist = Math.hypot((r.centerX() - x).toDouble(), (r.centerY() - y).toDouble())
                        if (dist < reach && dist < nearDist) { near = Rect(r); nearDist = dist }
                    }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        walk(root, 0)
        val pick = inside ?: near
        return if (pick != null) Point(pick.centerX(), pick.centerY()) else Point(x, y)
    }

    /** Крупные области экрана (холст, игровое поле, WebView) — чтобы модель знала границы. */
    fun largestAreas(): String {
        val root = getActiveAppRoot() ?: return ""
        val dm = resources.displayMetrics
        val screenArea = dm.widthPixels.toLong() * dm.heightPixels
        val found = ArrayList<Triple<Long, Rect, String>>()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 18) return
            val r = Rect(); n.getBoundsInScreen(r)
            val a = r.width().toLong() * r.height()
            if (a >= screenArea * 12 / 100 && a < screenArea * 98 / 100 && n.isVisibleToUser) found.add(Triple(a, Rect(r), n.className?.toString()?.substringAfterLast('.').orEmpty()))
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        walk(root, 0)
        return found.sortedByDescending { it.first }.distinctBy { it.second.flattenToString() }.take(4)
            .joinToString("; ") { "[${it.second.left},${it.second.top},${it.second.right},${it.second.bottom}] ${it.third}" }
    }

    fun runTouchSequence(steps: List<TouchStep>, cancelled: () -> Boolean): Int {
        var n = 0
        val t0 = System.currentTimeMillis()
        for (s in steps.take(40)) {
            if (cancelled() || System.currentTimeMillis() - t0 > 25000L) break
            val ok = when (s.t) {
                "tap" -> dispatchAndWait(strokeOf(listOf(s), 55L), 450L)
                "hold" -> longPress(s.x, s.y, if (s.ms > 0) s.ms else 600L)
                "swipe", "drag" -> dispatchAndWait(strokeOf(listOf(s), if (s.ms > 0) s.ms else 220L), 1200L)
                "multi" -> {
                    val g = GestureDescription.Builder()
                    for (f in s.fingers.take(6)) {
                        if (f.size < 2) continue
                        val p = Path().apply { moveTo(f[0].toFloat(), f[1].toFloat()); if (f.size >= 4 && (f[2] > 0 || f[3] > 0)) lineTo(f[2].toFloat(), f[3].toFloat()) }
                        g.addStroke(GestureDescription.StrokeDescription(p, 0, (if (s.ms > 0) s.ms else 250L).coerceIn(40L, 3000L)))
                    }
                    dispatchAndWait(g.build(), (s.ms.coerceAtLeast(250L)) + 500L)
                }
                "wait" -> { Thread.sleep(s.ms.coerceIn(30L, 3000L)); true }
                "move" -> {
                    val j = GameControls.joystick
                    if (j == null) false else {
                        val (vx, vy) = GameControls.vec(s.dir)
                        holdDrag(j.x, j.y, (j.x + vx * GameControls.radius).toInt(), (j.y + vy * GameControls.radius).toInt(), if (s.ms > 0) s.ms else 800L)
                    }
                }
                "press" -> {
                    val p = GameControls.buttons[s.name.lowercase()] ?: if (s.x > 0 && s.y > 0) Point(s.x, s.y) else null
                    if (p == null) false else longPress(p.x, p.y, if (s.ms > 0) s.ms else 120L)
                }
                "timeline" -> timeline(s.fingers)
                else -> false
            }
            if (ok) n++
            Thread.sleep(20)
        }
        return n
    }

    /** Удержание стика: сначала тянем к цели, затем продолжаем тот же «палец» и держим до ms (до 10 с). */
    fun holdDrag(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean {
        val p1 = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
        val s1 = GestureDescription.StrokeDescription(p1, 0, 90, true)
        if (!dispatchAndWait(GestureDescription.Builder().addStroke(s1).build(), 600)) return false
        val p2 = Path().apply { moveTo(x2.toFloat(), y2.toFloat()) }
        val s2 = s1.continueStroke(p2, 0, ms.coerceIn(60L, 10000L), false)
        return dispatchAndWait(GestureDescription.Builder().addStroke(s2).build(), ms.coerceIn(60L, 10000L) + 700)
    }

    /** Несколько пальцев одновременно, у каждого своё время старта и длительность: [x,y,x2,y2,startMs,durMs]. */
    fun timeline(fingers: List<List<Int>>): Boolean {
        val g = GestureDescription.Builder()
        var end = 0L; var n = 0
        for (f in fingers.take(minOf(10, GestureDescription.getMaxStrokeCount()))) {
            if (f.size < 2 || f[0] <= 0 || f[1] <= 0) continue
            val st = (f.getOrElse(4) { 0 }).toLong().coerceIn(0L, 9000L)
            val du = (f.getOrElse(5) { 250 }).toLong().coerceIn(30L, 10000L)
            val p = Path().apply { moveTo(f[0].toFloat(), f[1].toFloat()); if (f.getOrElse(2) { 0 } > 0 || f.getOrElse(3) { 0 } > 0) lineTo(f[2].toFloat(), f[3].toFloat()) }
            g.addStroke(GestureDescription.StrokeDescription(p, st, du)); n++
            end = maxOf(end, st + du)
        }
        if (n == 0) return false
        return dispatchAndWait(g.build(), end + 700)
    }

    private fun strokeOf(l: List<TouchStep>, dur: Long): GestureDescription {
        val s = l[0]
        val p = Path().apply { moveTo(s.x.toFloat(), s.y.toFloat()); if (s.x2 > 0 || s.y2 > 0) lineTo(s.x2.toFloat(), s.y2.toFloat()) }
        return GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, dur.coerceIn(30L, 3000L))).build()
    }

    fun tapAt(x0: Int, y0: Int): Boolean {
        if (x0 <= 0 || y0 <= 0) return false
        val sp = snapToClickable(x0, y0); val x = sp.x; val y = sp.y
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 65)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    /** Точное нажатие БЕЗ притягивания к ближайшей кнопке (для холста и палитры). */
    fun tapRaw(x: Int, y: Int, ms: Long = 70L): Boolean {
        if (x <= 0 || y <= 0) return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build(), null, null)
    }

    fun swipeOrDrag(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 280L): Boolean {
        if (x1 <= 0 || y1 <= 0 || x2 <= 0 || y2 <= 0) return false
        val path = Path().apply {
            moveTo(x1.toFloat(), y1.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(100L, 1200L))
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun drawPath(points: List<Pair<Int, Int>>): Boolean {
        if (points.size < 2) return false
        val path = Path().apply {
            moveTo(points[0].first.toFloat(), points[0].second.toFloat())
            for (i in 1 until points.size) {
                lineTo(points[i].first.toFloat(), points[i].second.toFloat())
            }
        }
        val dur = (points.size * 75L).coerceIn(250L, 2200L)
        val stroke = GestureDescription.StrokeDescription(path, 0, dur)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    fun drawStrokes(strokes: List<List<Pair<Int, Int>>>, cancelled: () -> Boolean = { false }): Boolean {
        if (strokes.isEmpty()) return false
        var anyOk = false
        for (pts in strokes) {
            if (cancelled()) break
            if (pts.size < 2) continue
            val path = Path().apply {
                moveTo(pts[0].first.toFloat(), pts[0].second.toFloat())
                for (i in 1 until pts.size - 1) {
                    val mx = (pts[i].first + pts[i + 1].first) / 2f
                    val my = (pts[i].second + pts[i + 1].second) / 2f
                    quadTo(pts[i].first.toFloat(), pts[i].second.toFloat(), mx, my)
                }
                lineTo(pts.last().first.toFloat(), pts.last().second.toFloat())
            }
            var len = 0.0
            for (k in 1 until pts.size) len += Math.hypot((pts[k].first - pts[k - 1].first).toDouble(), (pts[k].second - pts[k - 1].second).toDouble())
            val dur = (len / 1.15).toLong().coerceIn(160L, 2600L)
            val latch = CountDownLatch(1)
            val stroke = GestureDescription.StrokeDescription(path, 0, dur)
            val dispatched = dispatchGesture(
                GestureDescription.Builder().addStroke(stroke).build(),
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) { latch.countDown() }
                    override fun onCancelled(gestureDescription: GestureDescription?) { latch.countDown() }
                },
                null
            )
            if (dispatched) {
                anyOk = true
                latch.await(dur + 400L, TimeUnit.MILLISECONDS)
                Thread.sleep(60)
            }
        }
        return anyOk
    }

    private fun dispatchAndWait(g: GestureDescription, timeoutMs: Long): Boolean {
        val latch = CountDownLatch(1)
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) { latch.countDown() }
            override fun onCancelled(gestureDescription: GestureDescription?) { latch.countDown() }
        }, null)
        if (ok) latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        return ok
    }

    fun longPress(x: Int, y: Int, ms: Long = 650L): Boolean {
        if (x <= 0 || y <= 0) return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return dispatchAndWait(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms.coerceIn(300L, 3000L))).build(), ms + 400)
    }

    fun doubleTap(x: Int, y: Int): Boolean {
        if (x <= 0 || y <= 0) return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .addStroke(GestureDescription.StrokeDescription(path, 140, 50)).build()
        return dispatchAndWait(g, 700)
    }

    /** Последовательные нажатия — для шахмат (откуда → куда), клавиатур, кодов и игр. */
    fun tapSequence(points: List<Pair<Int, Int>>, gapMs: Long = 380L): Boolean {
        var ok = false
        for ((x, y) in points) {
            if (x <= 0 || y <= 0) continue
            val sp = snapToClickable(x, y)
            val path = Path().apply { moveTo(sp.x.toFloat(), sp.y.toFloat()) }
            if (dispatchAndWait(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 60)).build(), 500)) ok = true
            Thread.sleep(gapMs)
        }
        return ok
    }

    /** Перетаскивание с настраиваемой скоростью (фигуры, ползунки, карточки). */
    fun drag(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long): Boolean {
        if (x1 <= 0 || y1 <= 0 || x2 <= 0 || y2 <= 0) return false
        val path = Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }
        val d = ms.coerceIn(150L, 2500L)
        return dispatchAndWait(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, d)).build(), d + 400)
    }

    /** Масштабирование двумя пальцами (карты, фото). */
    fun pinch(cx: Int, cy: Int, zoomIn: Boolean): Boolean {
        if (cx <= 0 || cy <= 0) return false
        val near = 60f; val far = 280f
        val (a, b) = if (zoomIn) near to far else far to near
        val p1 = Path().apply { moveTo(cx - a, cy.toFloat()); lineTo(cx - b, cy.toFloat()) }
        val p2 = Path().apply { moveTo(cx + a, cy.toFloat()); lineTo(cx + b, cy.toFloat()) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0, 400))
            .addStroke(GestureDescription.StrokeDescription(p2, 0, 400)).build()
        return dispatchAndWait(g, 900)
    }

    fun clickByText(query: String): Boolean {
        val root = getActiveAppRoot() ?: return false
        val target = findNodeByTextOrId(root, query.lowercase()) ?: return false
        var clickable: AccessibilityNodeInfo? = target
        while (clickable != null && !clickable.isClickable) {
            clickable = clickable.parent
        }
        val ok = (clickable ?: target).performAction(AccessibilityNodeInfo.ACTION_CLICK)
        if (!ok) {
            val rect = Rect()
            target.getBoundsInScreen(rect)
            return tapAt(rect.centerX(), rect.centerY())
        }
        return true
    }

    fun typeIntoField(targetQuery: String, textToType: String): Boolean {
        val root = getActiveAppRoot() ?: return false
        val field = if (targetQuery.isNotBlank()) {
            findNodeByTextOrId(root, targetQuery.lowercase()) ?: findFirstEditable(root)
        } else {
            findFirstEditable(root)
        } ?: return false

        field.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scrollScreen(down: Boolean): Boolean {
        val w = resources.displayMetrics.widthPixels.toFloat()
        val h = resources.displayMetrics.heightPixels.toFloat()
        return swipeOrDrag(
            (w / 2f).toInt(),
            (if (down) h * 0.72f else h * 0.28f).toInt(),
            (w / 2f).toInt(),
            (if (down) h * 0.28f else h * 0.72f).toInt(),
            300L
        )
    }

    fun foregroundPackageName(): String =
        rootInActiveWindow?.packageName?.toString().orEmpty()

    fun isAppForeground(appName: String): Boolean {
        val q = appName.trim().lowercase()
        if (q.isBlank()) return false
        val current = foregroundPackageName().lowercase()
        if (current.isBlank()) return false
        if (current.contains(q) || q.contains(current.substringAfterLast('.'))) return true
        val pm = packageManager
        val launchers = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
        return launchers.any { info ->
            val pkg = info.activityInfo.packageName
            val label = info.loadLabel(pm).toString().lowercase()
            (label == q || label.contains(q) || q.contains(label)) && pkg == current
        }
    }

    fun openAppByName(appName: String): Boolean {
        val q = appName.lowercase().trim()
        if (q.isEmpty()) return false
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
        val apps = pm.queryIntentActivities(intent, 0)
        val match = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == q }
            ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(q) }
            ?: apps.firstOrNull { q.contains(it.loadLabel(pm).toString().lowercase()) && it.loadLabel(pm).toString().isNotBlank() }
            ?: return false

        // Idempotency: never relaunch/restart the app if it is already foreground.
        if (foregroundPackageName() == match.activityInfo.packageName) return true
        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        startActivity(launch)
        return true
    }

    private fun findNodeByTextOrId(node: AccessibilityNodeInfo?, q: String): AccessibilityNodeInfo? {
        if (node == null || q.isBlank()) return null
        val candidates = mutableListOf<Pair<Int, AccessibilityNodeInfo>>()
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 18) return
            val text = n.text?.toString()?.trim()?.lowercase().orEmpty()
            val desc = n.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            val id = n.viewIdResourceName?.substringAfterLast("/")?.lowercase().orEmpty()
            val matches = listOf(text, desc, id).filter { it.isNotBlank() && (it == q || it.contains(q) || q.contains(it)) }
            if (matches.isNotEmpty()) {
                val exact = matches.any { it == q }
                val visible = n.isVisibleToUser
                val rect = Rect(); n.getBoundsInScreen(rect)
                val labelQuality = if (text.isNotBlank() || desc.isNotBlank()) 18 else 4
                val score = (if (exact) 100 else 45) + (if (n.isClickable) 35 else 0) +
                    (if (n.isEnabled) 12 else 0) + (if (visible) 20 else -50) + labelQuality +
                    (if (rect.width() > 0 && rect.height() > 0) 8 else -20) - depth
                candidates.add(score to n)
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        walk(node, 0)
        return candidates.maxByOrNull { it.first }?.second
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable) return node
        for (i in 0 until node.childCount) {
            findFirstEditable(node.getChild(i))?.let { return it }
        }
        return null
    }
}
