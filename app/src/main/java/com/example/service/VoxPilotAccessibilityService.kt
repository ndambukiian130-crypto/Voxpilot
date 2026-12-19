package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.PreferredWhatsApp
import kotlinx.coroutines.delay

class VoxPilotAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "VoxAccessibility"
        private const val MAX_ELEMENTS = 95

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
        Log.i(TAG, "VoxPilot AccessibilityService connected (local-only mode).")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName && pkg != "com.android.systemui") {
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
                    n.isCheckable -> if (n.isChecked) "checked" else "check"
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
                if (n.isLongClickable) append(" (hold)")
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
            node.isCheckable || label.isNotEmpty() || desc.isNotEmpty()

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
                isCheckable = node.isCheckable,
                isChecked = node.isChecked,
                centerX = rect.centerX(),
                centerY = rect.centerY(),
                leftX = rect.left,
                topY = rect.top,
                rightX = rect.right,
                bottomY = rect.bottom,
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

    fun readScreenTextSummary(): String {
        val capture = captureScreen()
        val texts = capture.elements
            .map { it.label.ifBlank { it.contentDescription } }
            .filter { it.length in 2..90 }
            .distinct()
            .take(12)
        return if (texts.isEmpty()) {
            "I don't see readable text on this screen."
        } else {
            "On screen: ${texts.joinToString(", ")}"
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

    fun findBestMatch(query: String, capture: ScreenCapture = captureScreen()): ScreenNodeSnapshot? {
        val target = query.trim().lowercase()
        if (target.isEmpty()) return null

        // Exact label or contentDescription match first
        capture.elements.firstOrNull {
            it.label.equals(target, true) || it.contentDescription.equals(target, true)
        }?.let { return it }

        // View ID match
        capture.elements.firstOrNull {
            it.viewId.substringAfterLast("/").lowercase().contains(target)
        }?.let { return it }

        // Contains match prioritizing clickable items
        val contains = capture.elements.filter {
            it.label.lowercase().contains(target) || it.contentDescription.lowercase().contains(target)
        }
        return contains.firstOrNull { it.isClickable } ?: contains.firstOrNull()
    }

    fun clickByText(query: String): Boolean {
        val match = findBestMatch(query) ?: return false
        return clickNode(match.index)
    }

    fun clickByOrdinal(ordinal: Int): Boolean {
        val capture = captureScreen()
        val screenH = resources.displayMetrics.heightPixels
        // Prefer main-area clickable items (skip top status/nav bar area)
        val candidates = capture.elements.filter {
            (it.isClickable || it.isLongClickable) && it.topY > screenH * 0.12 && it.bottomY < screenH * 0.92
        }
        if (candidates.isEmpty()) return false
        val target = if (ordinal == -1) candidates.last()
        else candidates.getOrNull((ordinal - 1).coerceIn(0, candidates.lastIndex)) ?: return false
        return clickNode(target.index)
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
        return holdAt(snap.centerX.toFloat(), snap.centerY.toFloat(), 720L)
    }

    fun longPressByText(query: String): Boolean {
        val match = findBestMatch(query) ?: return false
        return longPressNode(match.index)
    }

    fun doubleTapByText(query: String): Boolean {
        val match = findBestMatch(query) ?: return false
        return doubleTapAt(match.centerX.toFloat(), match.centerY.toFloat())
    }

    suspend fun selectFirstNItems(count: Int): Int {
        val capture = captureScreen()
        val screenH = resources.displayMetrics.heightPixels
        val items = capture.elements.filter {
            (it.isLongClickable || it.isCheckable || it.className.contains("Image", true) || it.isClickable) &&
                it.topY > screenH * 0.16 &&
                it.bottomY < screenH * 0.88 &&
                (it.rightX - it.leftX) > 60 &&
                (it.bottomY - it.topY) > 60
        }
        val toSelect = items.take(count.coerceAtLeast(1))
        if (toSelect.isEmpty()) return 0

        // Long-press first item to enter multi-select mode, then tap remaining items
        longPressNode(toSelect.first().index)
        delay(550L)
        var selected = 1
        for (item in toSelect.drop(1)) {
            if (tapAt(item.centerX.toFloat(), item.centerY.toFloat())) {
                selected += 1
                delay(280L)
            }
        }
        return selected
    }

    fun focusSearchOrInput(hint: String = ""): Boolean {
        val capture = captureScreen()
        val match = if (hint.isNotBlank()) {
            capture.elements.firstOrNull {
                it.isEditable && (it.combinedText.contains(hint, true) || it.viewId.contains(hint, true))
            } ?: capture.elements.firstOrNull {
                it.isClickable && (it.combinedText.contains(hint, true) || it.viewId.contains(hint, true))
            }
        } else {
            capture.elements.firstOrNull { it.isEditable }
        } ?: capture.elements.firstOrNull { it.isEditable } ?: return false

        val node = lastNodes[match.index]
        node?.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return clickNode(match.index)
    }

    fun typeText(index: Int, text: String, append: Boolean = false): Boolean {
        val node = lastNodes[index] ?: return false
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val finalText = if (append) {
            val existing = node.text?.toString().orEmpty()
            if (existing.isBlank()) text else "$existing $text"
        } else {
            text
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }

        // Clipboard paste fallback for apps blocking ACTION_SET_TEXT
        return runCatching {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("voxpilot", finalText))
            node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }.getOrDefault(false)
    }

    fun typeIntoFocusedOrFirst(text: String, append: Boolean = false): Boolean {
        val capture = captureScreen()
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused != null && focused.isEditable) {
            val finalText = if (append) {
                val cur = focused.text?.toString().orEmpty()
                if (cur.isBlank()) text else "$cur $text"
            } else text
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
            }
            if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                return true
            }
        }
        val input = capture.elements.firstOrNull { it.isEditable } ?: return false
        return typeText(input.index, text, append)
    }

    fun clearFocusedOrFirstField(): Boolean {
        return typeIntoFocusedOrFirst("", append = false)
    }

    fun pressSendOrImeEnter(): Boolean {
        val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && focused != null) {
            if (focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                return true
            }
        }
        val capture = captureScreen()
        val sendBtn = capture.elements.firstOrNull { el ->
            val t = el.combinedText.lowercase()
            val id = el.viewId.lowercase()
            el.isClickable && (
                t == "send" || t.contains("send message") || t == "search" ||
                    id.endsWith("send") || id.contains("send_btn") || id.contains("search_go")
                )
        }
        return if (sendBtn != null) clickNode(sendBtn.index) else false
    }

    fun dismissDialog(): Boolean {
        val capture = captureScreen()
        val dismiss = capture.elements.firstOrNull {
            it.isClickable && it.combinedText.lowercase() in listOf(
                "cancel", "close", "dismiss", "not now", "later", "no thanks", "skip",
            )
        }
        return if (dismiss != null) clickNode(dismiss.index) else pressBack()
    }

    suspend fun scrollUntilVisible(targetText: String, maxScrolls: Int = 6): Boolean {
        if (findBestMatch(targetText) != null) return true
        repeat(maxScrolls) {
            scrollDown()
            delay(650L)
            if (findBestMatch(targetText) != null) return true
        }
        return false
    }

    fun scrollDown(): Boolean {
        val root = rootInActiveWindow
        if (root != null && tryScrollNode(root, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            return true
        }
        return swipeDirection("up")
    }

    fun scrollUp(): Boolean {
        val root = rootInActiveWindow
        if (root != null && tryScrollNode(root, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            return true
        }
        return swipeDirection("down")
    }

    fun scrollLeft(): Boolean = swipeDirection("right")
    fun scrollRight(): Boolean = swipeDirection("left")

    fun swipeDirection(direction: String): Boolean {
        val m = resources.displayMetrics
        val cx = m.widthPixels * 0.5f
        val cy = m.heightPixels * 0.5f
        return when (direction.lowercase()) {
            "up" -> swipe(cx, m.heightPixels * 0.74f, cx, m.heightPixels * 0.26f)
            "down" -> swipe(cx, m.heightPixels * 0.28f, cx, m.heightPixels * 0.76f)
            "left" -> swipe(m.widthPixels * 0.82f, cy, m.widthPixels * 0.18f, cy)
            "right" -> swipe(m.widthPixels * 0.18f, cy, m.widthPixels * 0.82f, cy)
            else -> false
        }
    }

    fun pinchZoom(zoomIn: Boolean): Boolean {
        val m = resources.displayMetrics
        val cx = m.widthPixels * 0.5f
        val cy = m.heightPixels * 0.5f
        val near = m.widthPixels * 0.08f
        val far = m.widthPixels * 0.34f
        val startOffset = if (zoomIn) near else far
        val endOffset = if (zoomIn) far else near

        val p1 = Path().apply {
            moveTo(cx - startOffset, cy)
            lineTo(cx - endOffset, cy)
        }
        val p2 = Path().apply {
            moveTo(cx + startOffset, cy)
            lineTo(cx + endOffset, cy)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0L, 380L))
            .addStroke(GestureDescription.StrokeDescription(p2, 0L, 380L))
            .build()
        return dispatchGesture(gesture, null, null)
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
    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    fun lockScreen(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        else false

    fun openApp(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return true
    }

    fun resolveInstalledAppPackage(query: String, preferredWhatsApp: PreferredWhatsApp): String {
        val lower = query.trim().lowercase()
        if (lower.isBlank()) return ""

        // Exact common aliases
        when {
            lower.contains("whatsapp business") || lower.contains("wa business") -> return PreferredWhatsApp.BUSINESS.packageName
            lower == "whatsapp" || lower == "wa" -> return preferredWhatsApp.packageName
            lower == "youtube" || lower == "yt" -> return "com.google.android.youtube"
            lower == "gmail" || lower == "email" || lower == "mail" -> return "com.google.android.gm"
            lower == "gemini" -> return "com.google.android.apps.bard"
            lower == "gallery" || lower == "photos" || lower == "google photos" -> {
                if (packageManager.getLaunchIntentForPackage("com.sec.android.gallery3d") != null && lower == "gallery") {
                    return "com.sec.android.gallery3d"
                }
                if (packageManager.getLaunchIntentForPackage("com.google.android.apps.photos") != null) {
                    return "com.google.android.apps.photos"
                }
            }
            lower == "camera" -> return resolveLauncherByLabel(listOf("camera"))
            lower == "phone" || lower == "dialer" -> return resolveLauncherByLabel(listOf("phone", "dialer"))
            lower == "files" || lower == "file manager" -> return "com.google.android.apps.nbu.files"
            lower == "settings" -> return "com.android.settings"
        }

        return resolveLauncherByLabel(listOf(lower))
    }

    private fun resolveLauncherByLabel(candidates: List<String>): String {
        val pm = packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        for (needle in candidates) {
            val exact = apps.firstOrNull {
                it.loadLabel(pm).toString().equals(needle, ignoreCase = true)
            }
            if (exact != null) return exact.activityInfo.packageName
        }
        for (needle in candidates) {
            val partial = apps.firstOrNull {
                it.loadLabel(pm).toString().lowercase().contains(needle)
            }
            if (partial != null) return partial.activityInfo.packageName
        }
        return ""
    }

    fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }

    fun doubleTapAt(x: Float, y: Float): Boolean {
        val p1 = Path().apply { moveTo(x, y) }
        val p2 = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0L, 50L))
            .addStroke(GestureDescription.StrokeDescription(p2, 130L, 50L))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun holdAt(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }

    fun swipe(startX: Float, startY: Float, endX: Float, endY: Float, durationMs: Long = 320L): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            null,
            null
        )
    }
}
