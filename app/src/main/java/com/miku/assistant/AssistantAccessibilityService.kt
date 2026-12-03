package com.miku.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Point
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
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
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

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
        if (node == null || depth > 16 || arr.length() >= 120) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val resId = node.viewIdResourceName?.substringAfterLast("/")?.trim().orEmpty()

        val hasLabel = text.isNotEmpty() || desc.isNotEmpty() || resId.isNotEmpty()
        val isInteractive = node.isClickable || node.isEditable || node.isCheckable
        if (rect.width() > 6 && rect.height() > 6 && (isInteractive || text.isNotEmpty() || desc.isNotEmpty()) && hasLabel) {
            val obj = JSONObject()
            if (text.isNotEmpty()) obj.put("text", text.take(60))
            if (desc.isNotEmpty()) obj.put("desc", desc.take(60))
            if (resId.isNotEmpty() && text.isEmpty() && desc.isEmpty()) obj.put("id", resId.take(40))
            obj.put("x", rect.centerX())
            obj.put("y", rect.centerY())
            if (node.isClickable) obj.put("click", true)
            if (node.isEditable) obj.put("edit", true)
            arr.put(obj)
        }
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), arr, depth + 1)
        }
    }

    fun captureScreenBase64(): String? {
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
                                val targetW = 360
                                val targetH = (soft.height * (targetW.toFloat() / soft.width)).toInt().coerceAtLeast(1)
                                val scaled = Bitmap.createScaledBitmap(soft, targetW, targetH, true)
                                val baos = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 68, baos)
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

    fun tapAt(x: Int, y: Int): Boolean {
        if (x <= 0 || y <= 0) return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0, 65)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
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

    fun openAppByName(appName: String): Boolean {
        val q = appName.lowercase().trim()
        if (q.isEmpty()) return false
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(intent, 0)
        val match = apps.firstOrNull {
            it.loadLabel(pm).toString().lowercase().contains(q)
        } ?: return false

        val launch = pm.getLaunchIntentForPackage(match.activityInfo.packageName) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launch)
        return true
    }

    private fun findNodeByTextOrId(node: AccessibilityNodeInfo?, q: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val t = node.text?.toString()?.lowercase().orEmpty()
        val d = node.contentDescription?.toString()?.lowercase().orEmpty()
        val id = node.viewIdResourceName?.substringAfterLast("/")?.lowercase().orEmpty()
        if ((t.contains(q) || d.contains(q) || id.contains(q)) && (t.isNotEmpty() || d.isNotEmpty() || id.isNotEmpty())) {
            return node
        }
        for (i in 0 until node.childCount) {
            findNodeByTextOrId(node.getChild(i), q)?.let { return it }
        }
        return null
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
