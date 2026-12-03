package com.miku.assistant

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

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

    fun dumpScreenElements(): String {
        val root = rootInActiveWindow ?: return "[]"
        val arr = JSONArray()
        collectNodes(root, arr, 0)
        return arr.toString()
    }

    private fun collectNodes(node: AccessibilityNodeInfo?, arr: JSONArray, depth: Int) {
        if (node == null || depth > 14 || arr.length() >= 80) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if ((text.isNotEmpty() || desc.isNotEmpty() || node.isEditable) && (node.isClickable || node.isEditable || text.isNotEmpty())) {
            val obj = JSONObject()
            if (text.isNotEmpty()) obj.put("text", text.take(80))
            if (desc.isNotEmpty()) obj.put("desc", desc.take(80))
            if (node.isClickable) obj.put("clickable", true)
            if (node.isEditable) obj.put("editable", true)
            arr.put(obj)
        }
        for (i in 0 until node.childCount) {
            collectNodes(node.getChild(i), arr, depth + 1)
        }
    }

    fun clickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findNodeByText(root, query.lowercase()) ?: return false
        var clickable: AccessibilityNodeInfo? = target
        while (clickable != null && !clickable.isClickable) {
            clickable = clickable.parent
        }
        return (clickable ?: target).performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun typeIntoField(targetQuery: String, textToType: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val field = if (targetQuery.isNotBlank()) {
            findNodeByText(root, targetQuery.lowercase()) ?: findFirstEditable(root)
        } else {
            findFirstEditable(root)
        } ?: return false

        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findNodeByText(node: AccessibilityNodeInfo?, q: String): AccessibilityNodeInfo? {
        if (node == null) return null
        val t = node.text?.toString()?.lowercase().orEmpty()
        val d = node.contentDescription?.toString()?.lowercase().orEmpty()
        if ((t.contains(q) || d.contains(q)) && (t.isNotEmpty() || d.isNotEmpty())) return node
        for (i in 0 until node.childCount) {
            findNodeByText(node.getChild(i), q)?.let { return it }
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
