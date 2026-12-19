package com.example.ai

import android.util.Log
import com.example.model.ActionType
import com.example.model.CommandPlan
import com.example.model.ExecutionMode
import com.example.model.PreferredWhatsApp
import com.example.model.RiskLevel
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

class GeminiCommandPlanner {

    companion object {
        private const val TAG = "VoxPlanner"
        private const val FIRST_TRY_TIMEOUT_MS = 25_000L
        private const val RETRY_TIMEOUT_MS = 35_000L
    }

    private val systemPrompt = """
        You are VoxPilot's command planner for Android. Convert a spoken or typed request into one JSON action plan executable with standard Android Intents plus optional manual checklist steps.

        Action types:
        - OPEN_APP: launch targetAppPackage / targetAppName.
        - WHATSAPP_CHAT: open WhatsApp or WhatsApp Business chat (set recipient, phoneNumber, messageBody). If phoneNumber is empty, set executionMode=GUIDED with steps to select the contact and send.
        - WHATSAPP_GUIDE_DELETE: when the user asks to delete or clear messages/chats in WhatsApp or WhatsApp Business. Always set executionMode=GUIDED, riskLevel=DESTRUCTIVE_GUIDANCE, targetAppPackage (com.whatsapp.w4b if Business is mentioned or preferred, else com.whatsapp), 3 to 5 clear manualSteps mentioning the named contact or pinned chat, and a brief complianceHint stating standard Android permissions do not tap inside third-party apps.
        - DIAL_NUMBER: open dialer (phoneNumber, recipient, riskLevel=SENSITIVE).
        - COMPOSE_SMS: open SMS composer (phoneNumber, recipient, messageBody, riskLevel=SENSITIVE).
        - COMPOSE_EMAIL: open email composer (emailAddress, emailSubject, messageBody, riskLevel=SENSITIVE).
        - SET_ALARM: open Clock alarm (alarmHour 0-23, alarmMinute 0-59, title).
        - SET_TIMER: open Clock timer (timerSeconds, title).
        - OPEN_SETTINGS: open settings screen (GENERAL, WIFI, BLUETOOTH, SOUND, DISPLAY, BATTERY, NOTIFICATIONS, STORAGE, LOCATION, APPS, AIRPLANE).
        - WEB_SEARCH: web search (queryOrUrl).
        - OPEN_URL: open web link (queryOrUrl).
        - OPEN_MAPS: map search or directions (queryOrUrl).
        - CREATE_EVENT: calendar event form (eventTitle, messageBody).
        - OPEN_CAMERA: open camera app.
        - SHARE_TEXT: share sheet (messageBody).
        - GUIDED_MULTI_STEP: other tasks inside third-party apps (targetAppPackage, targetAppName, executionMode=GUIDED, manualSteps, complianceHint).
        - CONVERSATIONAL_REPLY: greetings or pure Q&A without a device action.

        Packages: WhatsApp=com.whatsapp, WhatsApp Business=com.whatsapp.w4b, Telegram=org.telegram.messenger, Messages=com.google.android.apps.messaging, Gmail=com.google.android.gm, YouTube=com.google.android.youtube, Maps=com.google.android.apps.maps, Chrome=com.android.chrome, Spotify=com.spotify.music, Instagram=com.instagram.android, TikTok=com.zhiliaoapp.musically, X=com.twitter.android, Messenger=com.facebook.orca, Facebook=com.facebook.katana, Snapchat=com.snapchat.android, Clock=com.google.android.deskclock, Calendar=com.google.android.calendar, Contacts=com.google.android.contacts, Files=com.google.android.apps.nbu.files.

        Keep spokenReply natural and concise (1-2 sentences, no markdown). Never claim in-app deletions already happened.
    """.trimIndent()

    private val schema = Schema.obj(
        properties = mapOf(
            "actionType" to Schema.enumeration(ActionType.entries.map { it.name }, "Chosen intent action"),
            "executionMode" to Schema.enumeration(ExecutionMode.entries.map { it.name }, "DIRECT, GUIDED, or REPLY"),
            "riskLevel" to Schema.enumeration(RiskLevel.entries.map { it.name }, "SAFE, SENSITIVE, or DESTRUCTIVE_GUIDANCE"),
            "title" to Schema.string("Short 2-5 word title"),
            "summary" to Schema.string("One-sentence summary"),
            "spokenReply" to Schema.string("Spoken TTS reply, 1-2 short sentences"),
            "targetAppPackage" to Schema.string("Package name or empty"),
            "targetAppName" to Schema.string("App label or empty"),
            "recipient" to Schema.string("Contact name or empty"),
            "phoneNumber" to Schema.string("Phone number or empty"),
            "emailAddress" to Schema.string("Email address or empty"),
            "emailSubject" to Schema.string("Email subject or empty"),
            "messageBody" to Schema.string("Message text or empty"),
            "queryOrUrl" to Schema.string("Query, place, or URL or empty"),
            "alarmHour" to Schema.integer("Hour 0-23 or -1"),
            "alarmMinute" to Schema.integer("Minute 0-59 or -1"),
            "timerSeconds" to Schema.integer("Timer duration in seconds or 0"),
            "eventTitle" to Schema.string("Calendar event title or empty"),
            "settingsTarget" to Schema.enumeration(
                listOf(
                    "GENERAL", "WIFI", "BLUETOOTH", "SOUND", "DISPLAY",
                    "BATTERY", "NOTIFICATIONS", "STORAGE", "LOCATION", "APPS", "AIRPLANE"
                ),
                "Target settings screen"
            ),
            "manualSteps" to Schema.array(Schema.string(), "Follow-up taps inside the opened app"),
            "complianceHint" to Schema.string("Honest permission boundary note or empty"),
        )
    )

    private fun makeModel(name: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = name,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content { text(systemPrompt) },
        )

    private val primaryModel by lazy {
        makeModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val secondaryModel by lazy {
        makeModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    suspend fun planCommand(
        command: String,
        preferredWhatsApp: PreferredWhatsApp,
        installedAppNames: List<String>,
    ): CommandPlan {
        val prompt = buildString {
            appendLine("Command: $command")
            appendLine("Preferred WhatsApp: ${preferredWhatsApp.displayName} (${preferredWhatsApp.packageName})")
            if (installedAppNames.isNotEmpty()) {
                appendLine("Installed: ${installedAppNames.joinToString(", ")}")
            }
        }

        val rawJson = executeWithFailover { model ->
            val sb = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                chunk.text?.let { sb.append(it) }
            }
            sb.toString()
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Planner returned an empty response. Please try again.")
        }
        return decodePlan(command, rawJson)
    }

    private fun decodePlan(command: String, jsonString: String): CommandPlan {
        val json = JSONObject(jsonString)
        val steps = json.optJSONArray("manualSteps")?.let { arr ->
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
        }.orEmpty()

        return CommandPlan(
            originalCommand = command,
            actionType = runCatching {
                ActionType.valueOf(json.optString("actionType", "CONVERSATIONAL_REPLY"))
            }.getOrDefault(ActionType.CONVERSATIONAL_REPLY),
            executionMode = runCatching {
                ExecutionMode.valueOf(json.optString("executionMode", "REPLY"))
            }.getOrDefault(ExecutionMode.REPLY),
            riskLevel = runCatching {
                RiskLevel.valueOf(json.optString("riskLevel", "SAFE"))
            }.getOrDefault(RiskLevel.SAFE),
            title = json.optString("title", "Voice Action"),
            summary = json.optString("summary", command),
            spokenReply = json.optString("spokenReply", json.optString("summary", "Ready.")),
            targetAppPackage = json.optString("targetAppPackage", ""),
            targetAppName = json.optString("targetAppName", ""),
            recipient = json.optString("recipient", ""),
            phoneNumber = json.optString("phoneNumber", ""),
            emailAddress = json.optString("emailAddress", ""),
            emailSubject = json.optString("emailSubject", ""),
            messageBody = json.optString("messageBody", ""),
            queryOrUrl = json.optString("queryOrUrl", ""),
            alarmHour = json.optInt("alarmHour", -1),
            alarmMinute = json.optInt("alarmMinute", -1),
            timerSeconds = json.optInt("timerSeconds", 0),
            eventTitle = json.optString("eventTitle", ""),
            settingsTarget = json.optString("settingsTarget", "GENERAL"),
            manualSteps = steps,
            complianceHint = json.optString("complianceHint", ""),
        )
    }

    private fun canRetryOnFallback(error: Exception): Boolean {
        if (error is RequestTimeoutException || error is QuotaExceededException) return true
        if (error is ServerException) {
            val msg = error.message.orEmpty().lowercase()
            if (msg.contains("app check") || msg.contains("400") || msg.contains("401") || msg.contains("403")) {
                return false
            }
            return listOf("429", "503", "504", "unavailable", "overload", "quota", "rate", "demand", "deadline")
                .any { msg.contains(it) }
        }
        return false
    }

    private suspend fun <T> executeWithFailover(work: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(FIRST_TRY_TIMEOUT_MS) { work(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out; retrying with fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!canRetryOnFallback(e)) throw e
            Log.w(TAG, "Primary model transient failure; retrying with fallback", e)
        }
        return withTimeout(RETRY_TIMEOUT_MS) { work(secondaryModel) }
    }
}
