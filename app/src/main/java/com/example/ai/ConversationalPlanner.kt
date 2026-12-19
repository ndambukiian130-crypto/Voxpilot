package com.example.ai

import com.example.model.PreferredWhatsApp
import com.example.service.SessionContext

enum class VoiceStepType {
    OPEN_APP,
    OPEN_SETTINGS,
    GLOBAL_HOME,
    GLOBAL_BACK,
    GLOBAL_RECENTS,
    GLOBAL_NOTIFICATIONS,
    GLOBAL_QUICK_SETTINGS,
    GLOBAL_LOCK_SCREEN,
    DISMISS_DIALOG,
    CLICK_TEXT,
    CLICK_ORDINAL,
    LONG_PRESS_TEXT,
    DOUBLE_TAP_TEXT,
    TAP_COORDS,
    SELECT_FIRST_N,
    SELECT_ALL,
    SCROLL_DOWN,
    SCROLL_UP,
    SCROLL_LEFT,
    SCROLL_RIGHT,
    SCROLL_TO_TEXT,
    SWIPE,
    ZOOM_IN,
    ZOOM_OUT,
    FOCUS_INPUT,
    TYPE_TEXT,
    APPEND_TEXT,
    CLEAR_FIELD,
    SEARCH_IN_APP,
    PRESS_SEND,
    DELETE_TARGET,
    DELETE_ALL,
    EMPTY_TRASH,
    READ_SCREEN,
    TOGGLE_FLASHLIGHT,
    ADJUST_VOLUME,
    ADJUST_BRIGHTNESS,
    MEDIA_CONTROL,
    SET_ALARM,
    SET_TIMER,
    DIAL_NUMBER,
    COMPOSE_SMS,
    COMPOSE_EMAIL,
    WEB_SEARCH,
    OPEN_URL,
    CREATE_EVENT,
    WAIT,
    SPEAK_REPLY,
}

data class VoiceActionStep(
    val type: VoiceStepType,
    val target: String = "",
    val text: String = "",
    val count: Int = 1,
    val x: Float = -1f,
    val y: Float = -1f,
    val isDestructive: Boolean = false,
    val confirmPrompt: String = "",
    val description: String = "",
)

data class ConversationalPlan(
    val rawCommand: String,
    val steps: List<VoiceActionStep>,
    val spokenSummary: String,
    val updatedContextHint: SessionContext? = null,
)

/**
 * Offline, $0 conversational multi-step command parser for VoxPilot.
 * Understands casual run-on sentences, corrections ("actually", "no wait"),
 * pronouns ("her", "him", "that"), ordinals ("first two images"), and
 * multi-step phone workflows across apps with zero cloud dependencies.
 */
object ConversationalPlanner {

    private val numberWords = mapOf(
        "one" to 1, "a" to 1, "an" to 1, "first" to 1, "1st" to 1,
        "two" to 2, "second" to 2, "2nd" to 2,
        "three" to 3, "third" to 3, "3rd" to 3,
        "four" to 4, "fourth" to 4, "4th" to 4,
        "five" to 5, "fifth" to 5, "5th" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "last" to -1,
    )

    private val actionLeadPattern = Regex(
        "\\b(?:and\\s+then|then|after\\s+that|next|now|also|plus|finally)\\b|[,;]|\\s+and\\s+(?=(?:open|launch|go\\s+(?:to|on|back|home)|click|tap|press|hit|long\\s+press|hold|double\\s+tap|scroll|swipe|search|find|look\\s+for|type|write|enter|append|add|clear|erase|delete|remove|empty|select|pick|send|reply|message|text|call|dial|read|turn|toggle|mute|unmute|pause|play|resume|skip|stop|zoom|pinch|set|dismiss|close|lock))",
        RegexOption.IGNORE_CASE,
    )

    private val correctionMarker = Regex(
        "\\b(?:no\\s*,?\\s*wait|wait\\s*,?\\s*no|actually|sorry\\s+i\\s+mean|i\\s+meant|scratch\\s+that)\\b",
        RegexOption.IGNORE_CASE,
    )

    fun parse(
        rawUtterance: String,
        preferredWhatsApp: PreferredWhatsApp,
        session: SessionContext,
    ): ConversationalPlan {
        val cleaned = normalizeCorrections(rawUtterance.trim())
        if (cleaned.isBlank()) {
            return ConversationalPlan(
                rawCommand = rawUtterance,
                steps = emptyList(),
                spokenSummary = "I didn't hear a command.",
            )
        }

        val clauses = splitClauses(cleaned)
        val steps = mutableListOf<VoiceActionStep>()
        var ctx = session

        for (clause in clauses) {
            val trimmed = clause.trim()
                .removePrefix("please ").removePrefix("can you ").removePrefix("could you ")
                .removePrefix("hey voxpilot ").removePrefix("voxpilot ").removePrefix("ok ").removePrefix("okay ")
                .trim()
            if (trimmed.isEmpty()) continue
            val parsed = parseClause(trimmed, preferredWhatsApp, ctx)
            for (step in parsed) {
                steps.add(step)
                when (step.type) {
                    VoiceStepType.OPEN_APP -> ctx = ctx.copy(lastOpenedApp = step.target)
                    VoiceStepType.SEARCH_IN_APP -> {
                        ctx = ctx.copy(lastSearchQuery = step.text, lastContactName = step.text)
                    }
                    VoiceStepType.CLICK_TEXT -> {
                        if (step.target.length in 2..30 && !isGenericButton(step.target)) {
                            ctx = ctx.copy(lastContactName = step.target)
                        }
                    }
                    VoiceStepType.TYPE_TEXT -> ctx = ctx.copy(lastActionSummary = "Typed text")
                    else -> Unit
                }
            }
        }

        // If nothing matched, try a best-effort screen click or speak help
        if (steps.isEmpty()) {
            steps.add(
                VoiceActionStep(
                    type = VoiceStepType.CLICK_TEXT,
                    target = cleaned,
                    description = "Try tapping \"$cleaned\"",
                )
            )
        }

        val summary = buildSpokenSummary(steps)
        return ConversationalPlan(
            rawCommand = rawUtterance,
            steps = steps,
            spokenSummary = summary,
            updatedContextHint = ctx,
        )
    }

    private fun normalizeCorrections(input: String): String {
        val matches = correctionMarker.findAll(input).toList()
        if (matches.isEmpty()) return input
        val afterLast = input.substring(matches.last().range.last + 1).trim(' ', ',', '.')
        return if (afterLast.isNotBlank()) afterLast else input
    }

    private fun splitClauses(input: String): List<String> {
        return input.split(actionLeadPattern)
            .map { it.trim(' ', ',', '.', ';') }
            .filter { it.isNotBlank() }
    }

    private fun parseClause(
        clause: String,
        preferredWhatsApp: PreferredWhatsApp,
        session: SessionContext,
    ): List<VoiceActionStep> {
        val lower = clause.lowercase()

        // 1. Exact/fast system navigation
        when {
            lower in listOf("home", "go home", "go back home", "go back to home", "home screen", "home menu") ->
                return listOf(VoiceActionStep(VoiceStepType.GLOBAL_HOME, description = "Go Home"))

            lower in listOf("back", "go back", "previous", "navigate back") ->
                return listOf(VoiceActionStep(VoiceStepType.GLOBAL_BACK, description = "Press Back"))

            lower.contains("recent") && (lower.contains("app") || lower == "recents") ->
                return listOf(VoiceActionStep(VoiceStepType.GLOBAL_RECENTS, description = "Open Recents"))

            lower.contains("quick setting") || lower.contains("control center") ->
                return listOf(VoiceActionStep(VoiceStepType.GLOBAL_QUICK_SETTINGS, description = "Open Quick Settings"))

            lower.contains("notification") && (lower.contains("open") || lower.contains("pull") || lower.contains("show") || lower == "notifications") ->
                return listOf(VoiceActionStep(VoiceStepType.GLOBAL_NOTIFICATIONS, description = "Open Notifications"))

            lower.contains("lock screen") || lower == "lock phone" || lower == "lock my phone" ->
                return listOf(
                    VoiceActionStep(
                        type = VoiceStepType.GLOBAL_LOCK_SCREEN,
                        description = "Lock screen",
                    )
                )

            lower in listOf("close dialog", "dismiss", "dismiss dialog", "close popup") ->
                return listOf(VoiceActionStep(VoiceStepType.DISMISS_DIALOG, description = "Close dialog"))

            lower.contains("read screen") || lower.contains("what is on") || lower.contains("what's on") || lower.contains("read aloud") ->
                return listOf(VoiceActionStep(VoiceStepType.READ_SCREEN, description = "Read screen aloud"))
        }

        // 2. Flashlight / Volume / Brightness / Media
        if (lower.contains("flashlight") || lower.contains("torch")) {
            val enable = when {
                lower.contains("off") || lower.contains("disable") -> "off"
                lower.contains("on") || lower.contains("enable") -> "on"
                else -> "toggle"
            }
            return listOf(
                VoiceActionStep(VoiceStepType.TOGGLE_FLASHLIGHT, target = enable, description = "Flashlight $enable")
            )
        }
        if (lower.contains("volume") || lower == "mute" || lower == "unmute") {
            val mode = when {
                lower.contains("unmute") -> "unmute"
                lower.contains("mute") || lower.contains("silent") -> "mute"
                lower.contains("max") || lower.contains("full") -> "max"
                lower.contains("down") || lower.contains("lower") || lower.contains("quieter") || lower.contains("decrease") -> "down"
                else -> "up"
            }
            return listOf(VoiceActionStep(VoiceStepType.ADJUST_VOLUME, target = mode, description = "Volume $mode"))
        }
        if (lower.contains("brightness")) {
            val mode = when {
                lower.contains("down") || lower.contains("lower") || lower.contains("dim") || lower.contains("decrease") -> "down"
                lower.contains("up") || lower.contains("higher") || lower.contains("brighter") || lower.contains("increase") -> "up"
                else -> "settings"
            }
            return listOf(VoiceActionStep(VoiceStepType.ADJUST_BRIGHTNESS, target = mode, description = "Brightness $mode"))
        }
        if (Regex("^(play|pause|resume|next song|next track|skip|previous song|previous track|stop music|stop media)\\b").containsMatchIn(lower)) {
            val cmd = when {
                lower.contains("next") || lower.contains("skip") -> "next"
                lower.contains("prev") -> "prev"
                lower.contains("stop") -> "stop"
                lower.contains("pause") -> "pause"
                else -> "play_pause"
            }
            return listOf(VoiceActionStep(VoiceStepType.MEDIA_CONTROL, target = cmd, description = "Media $cmd"))
        }

        // 3. Settings shortcuts & sensitive permission changes
        if (lower.contains("setting") || Regex("^(turn on|turn off|toggle|enable|disable)\\s+(wi-?fi|wifi|bluetooth|airplane)").containsMatchIn(lower)) {
            val target = when {
                lower.contains("wi-fi") || lower.contains("wifi") -> "WIFI"
                lower.contains("bluetooth") -> "BLUETOOTH"
                lower.contains("sound") || lower.contains("ringtone") -> "SOUND"
                lower.contains("display") || lower.contains("screen") -> "DISPLAY"
                lower.contains("battery") -> "BATTERY"
                lower.contains("notification") -> "NOTIFICATIONS"
                lower.contains("storage") -> "STORAGE"
                lower.contains("location") || lower.contains("gps") -> "LOCATION"
                lower.contains("airplane") -> "AIRPLANE"
                lower.contains("accessibility") -> "ACCESSIBILITY"
                lower.contains("security") || lower.contains("permission") || lower.contains("privacy") -> "SECURITY"
                lower.contains("apps") || lower.contains("application") -> "APPS"
                else -> "GENERAL"
            }
            val sensitive = target == "SECURITY" || target == "ACCESSIBILITY"
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.OPEN_SETTINGS,
                    target = target,
                    isDestructive = sensitive,
                    confirmPrompt = if (sensitive) "Say confirm to open $target settings." else "",
                    description = "Open $target settings",
                )
            )
        }

        // 4. Timers & Alarms
        Regex("set\\s+(?:a\\s+)?timer\\s+(?:for\\s+)?(\\d+)\\s*(second|sec|minute|min|hour|hr)s?", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val amount = m.groupValues[1].toIntOrNull() ?: 1
                val unit = m.groupValues[2].lowercase()
                val secs = when {
                    unit.startsWith("hour") || unit.startsWith("hr") -> amount * 3600
                    unit.startsWith("min") -> amount * 60
                    else -> amount
                }
                return listOf(
                    VoiceActionStep(VoiceStepType.SET_TIMER, count = secs, text = "$amount $unit timer", description = "Set $amount $unit timer")
                )
            }
        Regex("set\\s+(?:an\\s+)?alarm\\s+(?:for\\s+)?(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                var hour = m.groupValues[1].toIntOrNull() ?: 7
                val min = m.groupValues[2].toIntOrNull() ?: 0
                val ampm = m.groupValues[3].lowercase()
                if (ampm == "pm" && hour in 1..11) hour += 12
                if (ampm == "am" && hour == 12) hour = 0
                return listOf(
                    VoiceActionStep(VoiceStepType.SET_ALARM, text = "$hour:$min", description = "Set alarm for $hour:${min.toString().padStart(2, '0')}")
                )
            }

        // 5. Dial / SMS / Email / Calendar
        Regex("^(?:call|dial|phone)\\s+(.+)", RegexOption.IGNORE_CASE).find(clause)?.let { m ->
            val target = resolvePronoun(m.groupValues[1].trim(), session)
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.DIAL_NUMBER,
                    target = target,
                    isDestructive = false,
                    description = "Dial $target",
                )
            )
        }
        Regex("^email\\s+([^\\s]+@[^\\s]+)(?:\\s+(?:saying|about|subject)\\s+(.+))?", RegexOption.IGNORE_CASE).find(clause)?.let { m ->
            val addr = m.groupValues[1].trim()
            val body = m.groupValues[2].trim()
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.COMPOSE_EMAIL,
                    target = addr,
                    text = body,
                    isDestructive = true,
                    confirmPrompt = "Ready to compose email to $addr. Say confirm or cancel.",
                    description = "Email $addr",
                )
            )
        }

        // 6. Open / Launch app ("open WhatsApp", "go on gallery", "go to youtube")
        Regex("^(?:open|launch|start|go\\s+on|go\\s+to)\\s+(?:the\\s+)?(.+)", RegexOption.IGNORE_CASE).find(clause)?.let { m ->
            val appName = m.groupValues[1].trim()
                .removeSuffix(" app")
                .trim()
            if (appName.equals("url", true) || appName.startsWith("http") || appName.contains(".com")) {
                return listOf(VoiceActionStep(VoiceStepType.OPEN_URL, target = appName, description = "Open $appName"))
            }
            // If user says "go to recently deleted" while inside Gallery, treat as tap/scroll!
            if (isLikelyInAppDestination(appName)) {
                return listOf(
                    VoiceActionStep(VoiceStepType.SCROLL_TO_TEXT, target = appName, description = "Find \"$appName\""),
                    VoiceActionStep(VoiceStepType.CLICK_TEXT, target = appName, description = "Open \"$appName\""),
                )
            }
            val resolvedName = if (appName.equals("whatsapp", true) && preferredWhatsApp == PreferredWhatsApp.BUSINESS) {
                "WhatsApp Business"
            } else {
                appName
            }
            return listOf(
                VoiceActionStep(VoiceStepType.OPEN_APP, target = resolvedName, description = "Open $resolvedName")
            )
        }

        // 7. Destructive multi-item actions ("delete the first two images", "delete all", "empty trash", "uninstall")
        if (lower.contains("empty trash") || lower.contains("empty bin")) {
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.EMPTY_TRASH,
                    isDestructive = true,
                    confirmPrompt = "Empty trash permanently? Say confirm to proceed or cancel.",
                    description = "Empty trash",
                )
            )
        }
        if (lower.contains("delete all") || lower.contains("remove all") || lower.contains("clear all")) {
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.DELETE_ALL,
                    isDestructive = true,
                    confirmPrompt = "Delete all visible items? Say confirm to delete or cancel.",
                    description = "Delete all items",
                )
            )
        }
        Regex("(?:delete|select|pick|remove)\\s+(?:the\\s+)?first\\s+(two|three|four|five|six|seven|eight|nine|ten|\\d+)\\s*(?:images?|photos?|items?|videos?|files?|messages?|chats?|results?)?", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val rawNum = m.groupValues[1].lowercase()
                val n = rawNum.toIntOrNull() ?: numberWords[rawNum] ?: 2
                val wantsDelete = lower.startsWith("delete") || lower.startsWith("remove")
                val list = mutableListOf(
                    VoiceActionStep(
                        type = VoiceStepType.SELECT_FIRST_N,
                        count = n.coerceIn(1, 10),
                        description = "Select first $n items",
                    )
                )
                if (wantsDelete) {
                    list.add(
                        VoiceActionStep(
                            type = VoiceStepType.DELETE_TARGET,
                            target = "Delete",
                            count = n.coerceIn(1, 10),
                            isDestructive = true,
                            confirmPrompt = "Delete the $n selected items? Say confirm or cancel.",
                            description = "Delete $n selected items",
                        )
                    )
                }
                return list
            }
        if (lower.contains("select all")) {
            return listOf(VoiceActionStep(VoiceStepType.SELECT_ALL, description = "Select all items"))
        }
        Regex("^(?:delete|remove|uninstall)\\s+(?:the\\s+)?(.+)", RegexOption.IGNORE_CASE).find(clause)?.let { m ->
            val target = m.groupValues[1].trim()
            val isUninstall = lower.startsWith("uninstall")
            val prompt = if (isUninstall) {
                "Uninstall $target? Say confirm or cancel."
            } else {
                "Delete $target? Say confirm to delete or cancel."
            }
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.DELETE_TARGET,
                    target = target,
                    isDestructive = true,
                    confirmPrompt = prompt,
                    description = if (isUninstall) "Uninstall $target" else "Delete $target",
                )
            )
        }
        if (lower == "delete" || lower == "trash" || lower == "empty") {
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.DELETE_TARGET,
                    target = "Delete",
                    isDestructive = true,
                    confirmPrompt = "Confirm deleting selected item? Say confirm or cancel.",
                    description = "Delete selected item",
                )
            )
        }

        // 8. Purchase/Pay safety check
        if (lower.contains("buy now") || lower.contains("pay now") || lower.contains("purchase") || lower.contains("checkout")) {
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.CLICK_TEXT,
                    target = clause,
                    isDestructive = true,
                    confirmPrompt = "This may make a payment or purchase. Say confirm to tap or cancel.",
                    description = "Tap purchase button (confirm required)",
                )
            )
        }

        // 9. Search in app ("search for Cynthia", "search funny cats")
        Regex("^(?:search\\s+(?:for)?|find|look\\s+for|look\\s+up)\\s+(.+)", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val query = m.groupValues[1].trim()
                val looksLikeContact = query.split(" ").size <= 2 &&
                    session.lastOpenedApp.contains("whatsapp", true) ||
                    session.lastOpenedApp.contains("telegram", true) ||
                    session.lastOpenedApp.contains("messages", true)
                val out = mutableListOf(
                    VoiceActionStep(
                        type = VoiceStepType.SEARCH_IN_APP,
                        text = query,
                        description = "Search for \"$query\"",
                    )
                )
                if (looksLikeContact) {
                    out.add(
                        VoiceActionStep(
                            type = VoiceStepType.CLICK_TEXT,
                            target = query,
                            description = "Open \"$query\"",
                        )
                    )
                }
                return out
            }

        // 10. Messaging / Send ("send her hello", "send hi there", "reply thanks")
        Regex("^(?:send|reply|text|message)(?:\\s+(her|him|them|[A-Z][a-z]+))?\\s+(?:saying\\s+)?(.+)", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val whoRaw = m.groupValues[1].trim()
                val message = m.groupValues[2].trim().removeSurrounding("\"")
                val who = resolvePronoun(whoRaw, session)
                val out = mutableListOf<VoiceActionStep>()
                if (who.isNotBlank() && whoRaw.lowercase() !in listOf("her", "him", "them") && who != session.lastContactName) {
                    out.add(VoiceActionStep(VoiceStepType.CLICK_TEXT, target = who, description = "Open chat with $who"))
                }
                out.add(VoiceActionStep(VoiceStepType.TYPE_TEXT, text = message, description = "Type \"$message\""))
                out.add(
                    VoiceActionStep(
                        type = VoiceStepType.PRESS_SEND,
                        text = message,
                        isDestructive = true,
                        confirmPrompt = "Ready to send \"$message\"${if (who.isNotBlank()) " to $who" else ""}. Say confirm or cancel.",
                        description = "Send message",
                    )
                )
                return out
            }
        if (lower in listOf("send", "press send", "hit send", "send it", "send message")) {
            return listOf(
                VoiceActionStep(
                    type = VoiceStepType.PRESS_SEND,
                    isDestructive = true,
                    confirmPrompt = "Send this message now? Say confirm or cancel.",
                    description = "Tap Send",
                )
            )
        }

        // 11. Scroll / Swipe / Pinch / Zoom
        Regex("^scroll\\s+(?:down|up)?\\s*(?:to|until|for)\\s+(.+)", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val dest = m.groupValues[1].trim()
                return listOf(
                    VoiceActionStep(VoiceStepType.SCROLL_TO_TEXT, target = dest, description = "Scroll to \"$dest\""),
                    VoiceActionStep(VoiceStepType.CLICK_TEXT, target = dest, description = "Tap \"$dest\""),
                )
            }
        when {
            lower.contains("scroll down") || lower == "down" ->
                return listOf(VoiceActionStep(VoiceStepType.SCROLL_DOWN, description = "Scroll down"))
            lower.contains("scroll up") || lower == "up" ->
                return listOf(VoiceActionStep(VoiceStepType.SCROLL_UP, description = "Scroll up"))
            lower.contains("scroll left") || lower.contains("swipe right") ->
                return listOf(VoiceActionStep(VoiceStepType.SCROLL_LEFT, description = "Scroll left"))
            lower.contains("scroll right") || lower.contains("swipe left") ->
                return listOf(VoiceActionStep(VoiceStepType.SCROLL_RIGHT, description = "Scroll right"))
            lower.contains("swipe up") ->
                return listOf(VoiceActionStep(VoiceStepType.SWIPE, target = "up", description = "Swipe up"))
            lower.contains("swipe down") ->
                return listOf(VoiceActionStep(VoiceStepType.SWIPE, target = "down", description = "Swipe down"))
            lower.contains("zoom in") || lower.contains("pinch out") ->
                return listOf(VoiceActionStep(VoiceStepType.ZOOM_IN, description = "Zoom in"))
            lower.contains("zoom out") || lower.contains("pinch in") ->
                return listOf(VoiceActionStep(VoiceStepType.ZOOM_OUT, description = "Zoom out"))
        }

        // 12. Typing / Dictation / Clear / Focus
        if (lower.contains("clear field") || lower.contains("clear text") || lower.contains("clear box")) {
            return listOf(VoiceActionStep(VoiceStepType.CLEAR_FIELD, description = "Clear text field"))
        }
        if (lower.contains("focus search") || lower.contains("tap search")) {
            return listOf(VoiceActionStep(VoiceStepType.FOCUS_INPUT, target = "search", description = "Focus search box"))
        }
        Regex("^(?:append|add)\\s+(?:text\\s+)?(.+)", RegexOption.IGNORE_CASE).find(clause)?.let { m ->
            val txt = m.groupValues[1].trim()
            return listOf(VoiceActionStep(VoiceStepType.APPEND_TEXT, text = txt, description = "Append \"$txt\""))
        }
        Regex("^(?:type|write|dictate|enter|replace\\s+with)\\s+(.+)", RegexOption.IGNORE_CASE).find(clause)?.let { m ->
            val txt = m.groupValues[1].trim()
            return listOf(VoiceActionStep(VoiceStepType.TYPE_TEXT, text = txt, description = "Type \"$txt\""))
        }

        // 13. Tap coordinates ("tap 500 800")
        Regex("^(?:tap|click|press)\\s+(\\d{2,4})\\s*[, ]\\s*(\\d{2,4})", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val x = m.groupValues[1].toFloat()
                val y = m.groupValues[2].toFloat()
                return listOf(
                    VoiceActionStep(VoiceStepType.TAP_COORDS, x = x, y = y, description = "Tap ($x, $y)")
                )
            }

        // 14. Tap ordinal ("click second result", "tap first image")
        Regex("^(?:click|tap|press|open)\\s+(?:the\\s+)?(first|second|third|fourth|fifth|1st|2nd|3rd|4th|5th|last)(?:\\s+(?:item|result|photo|image|video|chat|message|button|link|option))?", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val idx = numberWords[m.groupValues[1].lowercase()] ?: 1
                return listOf(
                    VoiceActionStep(VoiceStepType.CLICK_ORDINAL, count = idx, description = "Tap ${m.groupValues[1]} item")
                )
            }

        // 15. Long press & double tap
        Regex("^(?:long\\s+press|press\\s+and\\s+hold|hold)\\s+(?:on\\s+)?(?:the\\s+)?(.+)", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val target = m.groupValues[1].trim()
                return listOf(
                    VoiceActionStep(VoiceStepType.LONG_PRESS_TEXT, target = target, description = "Long-press \"$target\"")
                )
            }
        Regex("^(?:double\\s+tap|double\\s+click)\\s+(?:on\\s+)?(?:the\\s+)?(.+)", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val target = m.groupValues[1].trim()
                return listOf(
                    VoiceActionStep(VoiceStepType.DOUBLE_TAP_TEXT, target = target, description = "Double-tap \"$target\"")
                )
            }

        // 16. Direct click / tap / press ("click okay", "tap execute now")
        Regex("^(?:click|tap|press|hit|choose)\\s+(?:on\\s+)?(?:the\\s+)?(.+)", RegexOption.IGNORE_CASE)
            .find(clause)?.let { m ->
                val target = m.groupValues[1].trim()
                return listOf(
                    VoiceActionStep(VoiceStepType.CLICK_TEXT, target = target, description = "Tap \"$target\"")
                )
            }

        // 17. Web search fallback
        Regex("^google\\s+(.+)", RegexOption.IGNORE_CASE).find(clause)?.let { m ->
            val q = m.groupValues[1].trim()
            return listOf(VoiceActionStep(VoiceStepType.WEB_SEARCH, text = q, description = "Web search \"$q\""))
        }

        // 18. Wait command
        if (lower.startsWith("wait")) {
            return listOf(VoiceActionStep(VoiceStepType.WAIT, count = 1500, description = "Wait briefly"))
        }

        return emptyList()
    }

    private fun resolvePronoun(raw: String, session: SessionContext): String {
        return when (raw.lowercase()) {
            "her", "him", "them", "that person", "same chat", "that contact" -> session.lastContactName
            else -> raw
        }
    }

    private fun isGenericButton(text: String): Boolean {
        return text.lowercase() in listOf(
            "ok", "okay", "yes", "no", "cancel", "done", "next", "back",
            "send", "delete", "search", "menu", "more", "settings", "save",
        )
    }

    private fun isLikelyInAppDestination(name: String): Boolean {
        val lower = name.lowercase()
        return listOf(
            "recently deleted", "trash", "bin", "archive", "archived",
            "starred", "pinned", "favorites", "favourites", "albums",
            "sent", "drafts", "spam", "inbox", "downloads", "screenshots",
            "history", "library", "subscriptions", "settings tab",
        ).any { lower.contains(it) }
    }

    private fun buildSpokenSummary(steps: List<VoiceActionStep>): String {
        if (steps.isEmpty()) return "Ready."
        if (steps.size == 1) return steps.first().description + "."
        return "Running ${steps.size} steps: ${steps.first().description}, then ${steps[1].description}."
    }
}
