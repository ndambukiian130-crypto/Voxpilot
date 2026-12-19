package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class ActionType {
    OPEN_APP,
    WHATSAPP_CHAT,
    WHATSAPP_GUIDE_DELETE,
    DIAL_NUMBER,
    COMPOSE_SMS,
    COMPOSE_EMAIL,
    SET_ALARM,
    SET_TIMER,
    OPEN_SETTINGS,
    WEB_SEARCH,
    OPEN_URL,
    OPEN_MAPS,
    CREATE_EVENT,
    OPEN_CAMERA,
    SHARE_TEXT,
    GUIDED_MULTI_STEP,
    CONVERSATIONAL_REPLY,
}

enum class ExecutionMode {
    DIRECT,
    GUIDED,
    REPLY,
}

enum class RiskLevel {
    SAFE,
    SENSITIVE,
    DESTRUCTIVE_GUIDANCE,
}

enum class SettingsTarget {
    GENERAL,
    WIFI,
    BLUETOOTH,
    SOUND,
    DISPLAY,
    BATTERY,
    NOTIFICATIONS,
    STORAGE,
    LOCATION,
    APPS,
    AIRPLANE,
}

enum class PreferredWhatsApp(val packageName: String, val displayName: String) {
    STANDARD("com.whatsapp", "WhatsApp"),
    BUSINESS("com.whatsapp.w4b", "WhatsApp Business"),
}

data class CommandPlan(
    val originalCommand: String,
    val actionType: ActionType,
    val executionMode: ExecutionMode,
    val riskLevel: RiskLevel,
    val title: String,
    val summary: String,
    val spokenReply: String,
    val targetAppPackage: String = "",
    val targetAppName: String = "",
    val recipient: String = "",
    val phoneNumber: String = "",
    val emailAddress: String = "",
    val emailSubject: String = "",
    val messageBody: String = "",
    val queryOrUrl: String = "",
    val alarmHour: Int = -1,
    val alarmMinute: Int = -1,
    val timerSeconds: Int = 0,
    val eventTitle: String = "",
    val settingsTarget: String = "GENERAL",
    val manualSteps: List<String> = emptyList(),
    val complianceHint: String = "",
)

sealed interface ExecutionResult {
    data class Executed(val message: String) : ExecutionResult
    data class GuidedLaunched(val message: String, val appName: String) : ExecutionResult
    data class AppNotInstalled(val appName: String, val packageName: String, val message: String) : ExecutionResult
    data class Failed(val message: String) : ExecutionResult
    data class ReplyOnly(val message: String) : ExecutionResult
}

object LogStatus {
    const val EXECUTED = "EXECUTED"
    const val GUIDED = "GUIDED"
    const val CANCELLED = "CANCELLED"
    const val FAILED = "FAILED"
}

@Entity(tableName = "voice_routines")
data class VoiceRoutine(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val phrase: String,
    val category: String,
    val isPinned: Boolean = false,
    val useCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "command_logs")
data class CommandLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val commandText: String,
    val actionType: String,
    val planTitle: String,
    val summary: String,
    val status: String,
    val detailMessage: String = "",
    val targetAppName: String = "",
    val manualStepsJoined: String = "",
    val timestamp: Long = System.currentTimeMillis(),
)

data class PilotSettings(
    val spokenFeedbackEnabled: Boolean = true,
    val ttsSpeechRate: Float = 1.0f,
    val confirmBeforeExecuting: Boolean = true,
    val autoLaunchSafeIntents: Boolean = false,
    val preferredWhatsApp: PreferredWhatsApp = PreferredWhatsApp.BUSINESS,
    val continuousHiddenListening: Boolean = true,
    val optionalApiKey: String = "",
)

data class DetectedApp(
    val name: String,
    val packageName: String,
    val category: String,
    val isInstalled: Boolean,
)

enum class AppTab(val label: String) {
    VOICE("Voice"),
    ROUTINES("Routines"),
    HISTORY("History"),
    SETTINGS("Settings"),
}
