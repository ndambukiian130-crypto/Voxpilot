package com.example.platform

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import com.example.model.ActionType
import com.example.model.CommandPlan
import com.example.model.DetectedApp
import com.example.model.ExecutionResult
import com.example.model.PreferredWhatsApp
import com.example.model.SettingsTarget

class IntentExecutor(private val context: Context) {

    data class KnownApp(
        val name: String,
        val packageName: String,
        val category: String,
        val aliases: List<String>,
    )

    val knownApps: List<KnownApp> = listOf(
        KnownApp("WhatsApp", "com.whatsapp", "Messaging", listOf("whatsapp", "wa", "whats app")),
        KnownApp(
            "WhatsApp Business",
            "com.whatsapp.w4b",
            "Messaging",
            listOf("whatsapp business", "wa business", "wb", "business whatsapp")
        ),
        KnownApp("Telegram", "org.telegram.messenger", "Messaging", listOf("telegram", "tg")),
        KnownApp("Messages", "com.google.android.apps.messaging", "Messaging", listOf("messages", "sms", "text")),
        KnownApp("Gmail", "com.google.android.gm", "Email", listOf("gmail", "email", "mail")),
        KnownApp("YouTube", "com.google.android.youtube", "Media", listOf("youtube", "yt")),
        KnownApp("Maps", "com.google.android.apps.maps", "Navigation", listOf("maps", "google maps", "navigation")),
        KnownApp("Chrome", "com.android.chrome", "Browser", listOf("chrome", "browser")),
        KnownApp("Spotify", "com.spotify.music", "Music", listOf("spotify", "music")),
        KnownApp("Instagram", "com.instagram.android", "Social", listOf("instagram", "ig", "insta")),
        KnownApp("TikTok", "com.zhiliaoapp.musically", "Social", listOf("tiktok", "tik tok")),
        KnownApp("X", "com.twitter.android", "Social", listOf("twitter", "x")),
        KnownApp("Messenger", "com.facebook.orca", "Messaging", listOf("messenger", "fb messenger")),
        KnownApp("Facebook", "com.facebook.katana", "Social", listOf("facebook", "fb")),
        KnownApp("Snapchat", "com.snapchat.android", "Social", listOf("snapchat", "snap")),
        KnownApp("Clock", "com.google.android.deskclock", "Utility", listOf("clock", "alarm", "timer")),
        KnownApp("Calendar", "com.google.android.calendar", "Productivity", listOf("calendar", "schedule")),
        KnownApp("Contacts", "com.google.android.contacts", "Utility", listOf("contacts", "phonebook")),
        KnownApp("Files", "com.google.android.apps.nbu.files", "Utility", listOf("files", "file manager")),
    )

    fun detectKnownApps(): List<DetectedApp> {
        val pm = context.packageManager
        return knownApps.map { app ->
            DetectedApp(
                name = app.name,
                packageName = app.packageName,
                category = app.category,
                isInstalled = isPackageInstalled(pm, app.packageName),
            )
        }
    }

    fun isPackageInstalled(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return isPackageInstalled(context.packageManager, packageName)
    }

    private fun isPackageInstalled(pm: PackageManager, packageName: String): Boolean {
        return try {
            pm.getPackageInfo(packageName, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    fun resolvePackageForName(nameOrPkg: String, preferredWhatsApp: PreferredWhatsApp): String {
        val lower = nameOrPkg.trim().lowercase()
        if (lower.isEmpty()) return ""
        knownApps.firstOrNull { it.packageName.equals(lower, ignoreCase = true) }?.let {
            return it.packageName
        }
        if (lower.contains("whatsapp business") || lower.contains("wa business") || lower == "w4b") {
            return PreferredWhatsApp.BUSINESS.packageName
        }
        if (lower == "whatsapp" || lower == "wa") {
            return preferredWhatsApp.packageName
        }
        knownApps.firstOrNull { app ->
            app.name.equals(lower, ignoreCase = true) || app.aliases.any { lower.contains(it) }
        }?.let { return it.packageName }
        return nameOrPkg
    }

    fun execute(plan: CommandPlan, preferredWhatsApp: PreferredWhatsApp): ExecutionResult {
        return try {
            when (plan.actionType) {
                ActionType.OPEN_APP -> executeOpenApp(plan, preferredWhatsApp)
                ActionType.WHATSAPP_CHAT -> executeWhatsAppChat(plan, preferredWhatsApp)
                ActionType.WHATSAPP_GUIDE_DELETE -> executeWhatsAppGuide(plan, preferredWhatsApp)
                ActionType.DIAL_NUMBER -> executeDial(plan.phoneNumber)
                ActionType.COMPOSE_SMS -> executeSms(plan.phoneNumber, plan.messageBody)
                ActionType.COMPOSE_EMAIL -> executeEmail(plan.emailAddress, plan.emailSubject, plan.messageBody)
                ActionType.SET_ALARM -> executeSetAlarm(plan.alarmHour, plan.alarmMinute, plan.title)
                ActionType.SET_TIMER -> executeSetTimer(plan.timerSeconds, plan.title)
                ActionType.OPEN_SETTINGS -> executeOpenSettings(plan.settingsTarget)
                ActionType.WEB_SEARCH -> executeWebSearch(plan.queryOrUrl)
                ActionType.OPEN_URL -> executeOpenUrl(plan.queryOrUrl)
                ActionType.OPEN_MAPS -> executeOpenMaps(plan.queryOrUrl)
                ActionType.CREATE_EVENT -> executeCreateEvent(plan.eventTitle.ifBlank { plan.title }, plan.messageBody)
                ActionType.OPEN_CAMERA -> executeOpenCamera()
                ActionType.SHARE_TEXT -> executeShareText(plan.messageBody.ifBlank { plan.queryOrUrl })
                ActionType.GUIDED_MULTI_STEP -> executeGuidedLaunch(plan, preferredWhatsApp)
                ActionType.CONVERSATIONAL_REPLY -> ExecutionResult.ReplyOnly(plan.spokenReply.ifBlank { plan.summary })
            }
        } catch (e: ActivityNotFoundException) {
            ExecutionResult.Failed("No compatible app on this device can handle that action.")
        } catch (e: Exception) {
            ExecutionResult.Failed(e.localizedMessage ?: "Unable to launch phone action.")
        }
    }

    private fun executeOpenApp(
        plan: CommandPlan,
        preferredWhatsApp: PreferredWhatsApp
    ): ExecutionResult {
        val targetName = plan.targetAppName.ifBlank { plan.title }
        if (targetName.contains("settings", ignoreCase = true) && plan.targetAppPackage.isBlank()) {
            return executeOpenSettings("GENERAL")
        }
        val pkg = resolvePackageForName(
            plan.targetAppPackage.ifBlank { plan.targetAppName },
            preferredWhatsApp
        )
        val launchIntent = if (pkg.isNotBlank()) context.packageManager.getLaunchIntentForPackage(pkg) else null
        return if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            ExecutionResult.Executed("Opened ${targetName.ifBlank { pkg }}.")
        } else {
            val label = targetName.ifBlank { pkg.ifBlank { "requested app" } }
            ExecutionResult.AppNotInstalled(
                appName = label,
                packageName = pkg,
                message = "$label is not installed on this device."
            )
        }
    }

    private fun executeWhatsAppChat(
        plan: CommandPlan,
        preferredWhatsApp: PreferredWhatsApp
    ): ExecutionResult {
        val pkg = if (plan.targetAppPackage.isNotBlank()) {
            resolvePackageForName(plan.targetAppPackage, preferredWhatsApp)
        } else if (plan.targetAppName.contains("business", ignoreCase = true)) {
            PreferredWhatsApp.BUSINESS.packageName
        } else if (plan.targetAppName.equals("whatsapp", ignoreCase = true)) {
            preferredWhatsApp.packageName
        } else {
            preferredWhatsApp.packageName
        }
        val appLabel = if (pkg == PreferredWhatsApp.BUSINESS.packageName) "WhatsApp Business" else "WhatsApp"

        if (!isPackageInstalled(pkg)) {
            return ExecutionResult.AppNotInstalled(
                appName = appLabel,
                packageName = pkg,
                message = "$appLabel is not installed on this device."
            )
        }

        val digits = plan.phoneNumber.filter { it.isDigit() }
        if (digits.length >= 7) {
            val encodedText = Uri.encode(plan.messageBody)
            val uri = Uri.parse("https://api.whatsapp.com/send?phone=$digits&text=$encodedText")
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                context.startActivity(intent)
                return ExecutionResult.Executed("Opened $appLabel chat ready to send.")
            }
        }

        // If no phone number was supplied, open WhatsApp directly with guided follow-up or pre-filled share
        if (plan.messageBody.isNotBlank() && plan.recipient.isBlank()) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, plan.messageBody)
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (sendIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(sendIntent)
                return ExecutionResult.GuidedLaunched(
                    message = "Opened $appLabel with your message ready. Pick ${plan.recipient.ifBlank { "the contact" }} and tap Send.",
                    appName = appLabel
                )
            }
        }

        val launch = context.packageManager.getLaunchIntentForPackage(pkg)
        return if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            ExecutionResult.GuidedLaunched(
                message = "Opened $appLabel. Follow the checklist to find ${plan.recipient.ifBlank { "your contact" }}.",
                appName = appLabel
            )
        } else {
            ExecutionResult.AppNotInstalled(appLabel, pkg, "$appLabel could not be launched.")
        }
    }

    private fun executeWhatsAppGuide(
        plan: CommandPlan,
        preferredWhatsApp: PreferredWhatsApp
    ): ExecutionResult {
        val pkg = when {
            plan.targetAppPackage == PreferredWhatsApp.BUSINESS.packageName -> PreferredWhatsApp.BUSINESS.packageName
            plan.targetAppPackage == PreferredWhatsApp.STANDARD.packageName -> PreferredWhatsApp.STANDARD.packageName
            plan.targetAppName.contains("business", ignoreCase = true) -> PreferredWhatsApp.BUSINESS.packageName
            plan.originalCommand.contains("business", ignoreCase = true) -> PreferredWhatsApp.BUSINESS.packageName
            else -> preferredWhatsApp.packageName
        }
        val appLabel = if (pkg == PreferredWhatsApp.BUSINESS.packageName) "WhatsApp Business" else "WhatsApp"
        val launch = context.packageManager.getLaunchIntentForPackage(pkg)
        return if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            ExecutionResult.GuidedLaunched(
                message = "Opened $appLabel. Follow the steps below to complete deletion safely.",
                appName = appLabel
            )
        } else {
            ExecutionResult.AppNotInstalled(
                appName = appLabel,
                packageName = pkg,
                message = "$appLabel is not installed. Follow the steps after installing or switch WhatsApp preference in Settings."
            )
        }
    }

    private fun executeGuidedLaunch(
        plan: CommandPlan,
        preferredWhatsApp: PreferredWhatsApp
    ): ExecutionResult {
        val pkg = resolvePackageForName(
            plan.targetAppPackage.ifBlank { plan.targetAppName },
            preferredWhatsApp
        )
        val appLabel = plan.targetAppName.ifBlank { pkg.ifBlank { "Target app" } }
        val launch = if (pkg.isNotBlank()) context.packageManager.getLaunchIntentForPackage(pkg) else null
        return if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            ExecutionResult.GuidedLaunched("Opened $appLabel. Follow the guided steps to finish.", appLabel)
        } else if (pkg.isNotBlank()) {
            ExecutionResult.AppNotInstalled(appLabel, pkg, "$appLabel is not installed on this device.")
        } else {
            ExecutionResult.ReplyOnly(plan.spokenReply.ifBlank { plan.summary })
        }
    }

    private fun executeDial(phoneNumber: String): ExecutionResult {
        val sanitized = phoneNumber.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }
        val intent = Intent(Intent.ACTION_DIAL).apply {
            if (sanitized.isNotBlank()) {
                data = Uri.parse("tel:$sanitized")
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return if (sanitized.isNotBlank()) {
            ExecutionResult.Executed("Opened dialer with $sanitized ready to call.")
        } else {
            ExecutionResult.GuidedLaunched("Opened dialer. Pick your contact to place the call.", "Phone")
        }
    }

    private fun executeSms(phoneNumber: String, body: String): ExecutionResult {
        val sanitized = phoneNumber.filter { it.isDigit() || it == '+' }
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:$sanitized")
            if (body.isNotBlank()) putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ExecutionResult.Executed("Opened Messages composer ready to send.")
    }

    private fun executeEmail(address: String, subject: String, body: String): ExecutionResult {
        val intent = Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("mailto:${Uri.encode(address)}")
            if (subject.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
            if (body.isNotBlank()) putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ExecutionResult.Executed("Opened Email composer ready to send.")
    }

    private fun executeSetAlarm(hour: Int, minute: Int, label: String): ExecutionResult {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            if (hour in 0..23) putExtra(AlarmClock.EXTRA_HOUR, hour)
            if (minute in 0..59) putExtra(AlarmClock.EXTRA_MINUTES, minute)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ExecutionResult.Executed("Opened Clock to save your alarm.")
    }

    private fun executeSetTimer(seconds: Int, label: String): ExecutionResult {
        val safeSeconds = if (seconds > 0) seconds else 60
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ExecutionResult.Executed("Opened Clock with a ${formatDuration(safeSeconds)} timer.")
    }

    private fun executeOpenSettings(targetRaw: String): ExecutionResult {
        val target = runCatching { SettingsTarget.valueOf(targetRaw.uppercase()) }
            .getOrDefault(SettingsTarget.GENERAL)
        val action = when (target) {
            SettingsTarget.WIFI -> Settings.ACTION_WIFI_SETTINGS
            SettingsTarget.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
            SettingsTarget.SOUND -> Settings.ACTION_SOUND_SETTINGS
            SettingsTarget.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
            SettingsTarget.BATTERY -> Settings.ACTION_BATTERY_SAVER_SETTINGS
            SettingsTarget.NOTIFICATIONS -> Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS
            SettingsTarget.STORAGE -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            SettingsTarget.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            SettingsTarget.APPS -> Settings.ACTION_APPLICATION_SETTINGS
            SettingsTarget.AIRPLANE -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            SettingsTarget.GENERAL -> Settings.ACTION_SETTINGS
        }
        val intent = Intent(action).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        context.startActivity(intent)
        return ExecutionResult.Executed("Opened ${target.name.lowercase().replaceFirstChar { it.uppercase() }} settings.")
    }

    private fun executeWebSearch(query: String): ExecutionResult {
        val safeQuery = query.trim()
        val webIntent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, safeQuery)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (webIntent.resolveActivity(context.packageManager) != null) {
            context.startActivity(webIntent)
            ExecutionResult.Executed("Searching the web for \"$safeQuery\".")
        } else {
            executeOpenUrl("https://www.google.com/search?q=${Uri.encode(safeQuery)}")
        }
    }

    private fun executeOpenUrl(urlRaw: String): ExecutionResult {
        val normalized = when {
            urlRaw.startsWith("http://") || urlRaw.startsWith("https://") -> urlRaw
            urlRaw.isNotBlank() -> "https://$urlRaw"
            else -> "https://www.google.com"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(normalized)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ExecutionResult.Executed("Opened link in your browser.")
    }

    private fun executeOpenMaps(query: String): ExecutionResult {
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
        val mapsIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return if (mapsIntent.resolveActivity(context.packageManager) != null) {
            context.startActivity(mapsIntent)
            ExecutionResult.Executed("Opened Maps for \"$query\".")
        } else {
            executeOpenUrl("https://maps.google.com/?q=${Uri.encode(query)}")
        }
    }

    private fun executeCreateEvent(title: String, notes: String): ExecutionResult {
        val intent = Intent(Intent.ACTION_INSERT).apply {
            data = CalendarContract.Events.CONTENT_URI
            if (title.isNotBlank()) putExtra(CalendarContract.Events.TITLE, title)
            if (notes.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, notes)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ExecutionResult.Executed("Opened Calendar to save your event.")
    }

    private fun executeOpenCamera(): ExecutionResult {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ExecutionResult.Executed("Opened Camera.")
    }

    private fun executeShareText(text: String): ExecutionResult {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(sendIntent, "Share via").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        return ExecutionResult.Executed("Opened share sheet.")
    }

    private fun formatDuration(totalSeconds: Int): String {
        val hours = totalSeconds / 3600
        val mins = (totalSeconds % 3600) / 60
        val secs = totalSeconds % 60
        return buildString {
            if (hours > 0) append("${hours}h ")
            if (mins > 0) append("${mins}m ")
            if (secs > 0 || isEmpty()) append("${secs}s")
        }.trim()
    }
}
