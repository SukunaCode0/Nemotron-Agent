package com.nemotron.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class NemotronAccessibilityService : AccessibilityService() {

    companion object {
        const val ACTION_DEVICE = "com.nemotron.assistant.DEVICE_ACTION"
        const val ACTION_STOP = "com.nemotron.assistant.DEVICE_STOP"

        @Volatile
        private var halted = false

        fun halt() {
            halted = true
        }

        fun clearHalt() {
            halted = false
        }

        fun isHalted(): Boolean = halted
    }

    private val handler = Handler(Looper.getMainLooper())

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            if (intent.action == ACTION_STOP) {
                halted = true
                return
            }
            if (intent.action != ACTION_DEVICE || halted) return
            val action = intent.getStringExtra("action") ?: return
            val extras = intent.extras ?: Bundle()
            handler.post { perform(action, extras) }
        }
    }

    override fun onServiceConnected() {
        val filter = IntentFilter().apply {
            addAction(ACTION_DEVICE)
            addAction(ACTION_STOP)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(receiver)
        } catch (e: Exception) {
        }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    private fun perform(action: String, extras: Bundle) {
        if (halted) return
        when (action) {
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
            "power_dialog" -> performGlobalAction(GLOBAL_ACTION_POWER_DIALOG)
            "lock" -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            "open_app" -> openApp(extras.getString("pkg") ?: extras.getString("label") ?: "")
            "tap_text" -> tapText(extras.getString("text") ?: "")
            "type_text" -> typeText(extras.getString("text") ?: "")
            "tap" -> tap(extras.getFloat("x", -1f), extras.getFloat("y", -1f))
            "swipe" -> swipe(
                extras.getFloat("x1", -1f), extras.getFloat("y1", -1f),
                extras.getFloat("x2", -1f), extras.getFloat("y2", -1f)
            )
        }
    }

    private fun openApp(query: String) {
        if (query.isBlank()) return
        val pm = packageManager
        val trimmed = query.trim()
        var pkg = trimmed.removePrefix("package:").substringBefore(' ')
        if (pm.getLaunchIntentForPackage(pkg) == null) {
            val apps = pm.getInstalledApplications(0)
            val match = apps.firstOrNull { app ->
                val label = try {
                    app.loadLabel(pm).toString()
                } catch (e: Exception) {
                    ""
                }
                label.equals(trimmed, ignoreCase = true) ||
                    app.packageName.equals(trimmed, ignoreCase = true) ||
                    app.packageName.contains(trimmed, ignoreCase = true) ||
                    (label.length > 2 && label.contains(trimmed, ignoreCase = true))
            }
            if (match != null) pkg = match.packageName
        }
        val launch = pm.getLaunchIntentForPackage(pkg) ?: return
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launch)
    }

    private fun findNode(root: AccessibilityNodeInfo?, text: String, exact: Boolean): AccessibilityNodeInfo? {
        if (root == null) return null
        val t = root.text?.toString().orEmpty()
        val d = root.contentDescription?.toString().orEmpty()
        val hit = if (exact) {
            t.equals(text, true) || d.equals(text, true)
        } else {
            t.contains(text, true) || d.contains(text, true)
        }
        if (hit) return root
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val found = findNode(child, text, exact)
            if (found != null) return found
        }
        return null
    }

    private fun tapText(text: String) {
        if (text.isBlank()) return
        val root = rootInActiveWindow ?: return
        var node = findNode(root, text, true) ?: findNode(root, text, false)
        if (node == null) return
        var clickable: AccessibilityNodeInfo? = node
        while (clickable != null && !clickable.isClickable) {
            clickable = clickable.parent
        }
        if (clickable == null || !clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
    }

    private fun findFocused(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.isFocused && root.isEditable) return root
        for (i in 0 until root.childCount) {
            val child = root.getChild(i) ?: continue
            val found = findFocused(child)
            if (found != null) return found
        }
        return null
    }

    private fun typeText(text: String) {
        val root = rootInActiveWindow ?: return
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFocused(root) ?: return
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun tap(x: Float, y: Float) {
        if (x < 0 || y < 0) return
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y + 1f)
        }
        val stroke = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
            .build()
        dispatchGesture(stroke, null, null)
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        if (x1 < 0 || y1 < 0 || x2 < 0 || y2 < 0) return
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 320))
            .build()
        dispatchGesture(stroke, null, null)
    }
}
