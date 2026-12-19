package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.provider.Settings
import android.content.Context
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class VoxPilotAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "VoxAccessibility"
        private const val MAX_ELEMENTS = 65

        @Volatile
        var instance: VoxPilotAccessibilityService? = null
            private set

        fun isConnected(): Boolean = instance != null

        fun isEnabledInSettings(context: Context): Boolean {
            val expected = "${context.packageName}/${VoxPilotAccessibilityService::class.java.name}"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                if (splitter.next().equals(expected, ignoreCase = true)) return true
            }
            return false
        }
    }

    private var lastNodes: Map<Int, AccessibilityNodeInfo> = emptyMap()
    private var lastSnapshots: Map<Int, ScreenNodeSnapshot> = emptyMap()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        PilotBus.update { it.copy(isAccessibilityConnected = true) }
        Log.i(TAG, "VoxPilot AccessibilityService connected.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName) {
            PilotBus.update { it.copy(currentAppPackage = pkg) }
        }
    }

    override fun onInterrupt() {
        Log.w(TAG, "VoxPilot AccessibilityService interrupted.")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
        lastNodes = emptyMap()
        lastSnapshots = emptyMap()
        PilotBus.update { it.copy(isAccessibilityConnected = false) }
    }

    fun captureScreen(): ScreenCapture {
        val root = rootInActiveWindow ?: return ScreenCapture(
            packageName = PilotBus.agentState.value.currentAppPackage,
            elements = emptyList(),
            compactText = "",
        )
        val pkg = root.packageName?.toString().orEmpty()
        val nodeMap = mutableMapOf<Int, AccessibilityNodeInfo>()
        val snapMap = mutableMapOf<Int, ScreenNodeSnapshot>()
        val list = mutableListOf<ScreenNodeSnapshot>()

        collectNodes(root, list, nodeMap, snapMap)

        lastNodes = nodeMap
        lastSnapshots = snapMap

        val compact = buildString {
            list.forEach { n ->
                append("[${n.index}] ")
                val kind = when {
                    n.isEditable -> "input"
                    n.isClickable -> "btn/row"
                    n.isScrollable -> "scroll"
                    else -> "text"
                }
                append(kind)
                if (n.label.isNotBlank()) append(" \"${n.label.take(60)}\"")
                if (n.contentDescription.isNotBlank() && n.contentDescription != n.label) {
                    append(" desc=\"${n.contentDescription.take(45)}\"")
                }
                if (n.viewId.isNotBlank()) append(" id=${n.viewId.substringAfterLast("/")}")
                if (n.isLongClickable) append(" (long-pressable)")
                append("\n")
            }
        }

        if (pkg.isNotBlank()) {
            PilotBus.update { it.copy(currentAppPackage = pkg) }
        }
        return ScreenCapture(pkg, list, compact)
    }

    private fun collectNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<ScreenNodeSnapshot>,
        nodeMap: MutableMap<Int, AccessibilityNodeInfo>,
        snapMap: MutableMap<Int, ScreenNodeSnapshot>,
    ) {
        if (node == null || out.size >= MAX_ELEMENTS) return
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val label = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val viewId = node.viewIdResourceName?.trim().orEmpty()
        val meaningful = node.isClickable || node.isLongClickable || node.isEditable ||
            label.isNotEmpty() || desc.isNotEmpty()

        if (meaningful && rect.width() > 6 && rect.height() > 6) {
            val idx = out.size
            val snap = ScreenNodeSnapshot(
                index = idx,
                label = label,
                contentDescription = desc,
                viewId = viewId,
                className = node.className?.toString()?.substringAfterLast(".").orEmpty(),
                isClickable = node.isClickable,
                isLongClickable = node.isLongClickable,
                isEditable = node.isEditable,
                isScrollable = node.isScrollable,
                centerX = rect.centerX(),
                centerY = rect.centerY(),
                topY = rect.top,
            )
            out.add(snap)
            nodeMap[idx] = node
            snapMap[idx] = snap
        }

        for (i in 0 until node.childCount) {
            if (out.size >= MAX_ELEMENTS) break
            collectNodes(node.getChild(i), out, nodeMap, snapMap)
        }
    }

    fun clickNode(index: Int): Boolean {
        val node = lastNodes[index]
        val snap = lastSnapshots[index] ?: return false

        if (node != null) {
            var current: AccessibilityNodeInfo? = node
            var attempts = 0
            while (current != null && attempts < 4) {
                if (current.isClickable && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                current = current.parent
                attempts += 1
            }
        }
        return tapAt(snap.centerX.toFloat(), snap.centerY.toFloat())
    }

    fun clickByText(query: String): Boolean {
        val target = query.trim().lowercase()
        if (target.isEmpty()) return false
        val capture = captureScreen()
        val match = capture.elements.firstOrNull {
            it.label.lowercase().contains(target) || it.contentDescription.lowercase().contains(target)
        } ?: return false
        return clickNode(match.index)
    }

    fun longPressNode(index: Int): Boolean {
        val node = lastNodes[index]
        val snap = lastSnapshots[index] ?: return false
        if (node != null) {
            var current: AccessibilityNodeInfo? = node
            var attempts = 0
            while (current != null && attempts < 4) {
                if (current.isLongClickable && current.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
                    return true
                }
                current = current.parent
                attempts += 1
            }
        }
        return holdAt(snap.centerX.toFloat(), snap.centerY.toFloat(), 700L)
    }

    fun typeText(index: Int, text: String): Boolean {
        val node = lastNodes[index] ?: return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scrollDown(): Boolean {
        val root = rootInActiveWindow
        if (root != null && tryScrollNode(root, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            return true
        }
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        return swipe(x, metrics.heightPixels * 0.72f, x, metrics.heightPixels * 0.28f)
    }

    fun scrollUp(): Boolean {
        val root = rootInActiveWindow
        if (root != null && tryScrollNode(root, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            return true
        }
        val metrics = resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        return swipe(x, metrics.heightPixels * 0.30f, x, metrics.heightPixels * 0.76f)
    }

    private fun tryScrollNode(node: AccessibilityNodeInfo, action: Int): Boolean {
        if (node.isScrollable && node.performAction(action)) return true
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (tryScrollNode(child, action)) return true
        }
        return false
    }

    fun pressBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun pressHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    fun openApp(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return true
    }

    private fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }

    private fun holdAt(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }

    private fun swipe(startX: Float, startY: Float, endX: Float, endY: Float): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 320L)
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }
}
