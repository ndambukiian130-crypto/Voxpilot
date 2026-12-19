package com.example.ai

import android.util.Log
import com.example.model.PreferredWhatsApp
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

enum class ScreenActionKind {
    OPEN_APP,
    CLICK,
    LONG_PRESS,
    TYPE_TEXT,
    SCROLL_DOWN,
    SCROLL_UP,
    BACK,
    HOME,
    WAIT,
    ASK_CONFIRM,
    DONE,
    FAIL,
}

data class ScreenStepDecision(
    val action: ScreenActionKind,
    val targetIndex: Int = -1,
    val targetPackage: String = "",
    val textToType: String = "",
    val spokenMessage: String = "",
    val reason: String = "",
)

class ScreenAgentPlanner {

    companion object {
        private const val TAG = "ScreenAgentPlanner"
        private const val FIRST_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L
    }

    private val systemPrompt = """
        You are VoxPilot's live Android phone operator agent. You control the phone step-by-step like a human using the screen's interactive element list.

        Pick EXACTLY ONE next action to advance the user's goal:
        - OPEN_APP: launch targetPackage (e.g. com.whatsapp.w4b for WhatsApp Business, com.whatsapp for WhatsApp, com.google.android.apps.messaging, com.google.android.gm, com.google.android.youtube, com.google.android.apps.maps, com.android.chrome, org.telegram.messenger).
        - CLICK: tap element at targetIndex (use for buttons, search icons, menu items, dialogs, chat rows, "Execute now", "Confirm", "Delete").
        - LONG_PRESS: press and hold element at targetIndex (e.g. to select a chat row in WhatsApp or WhatsApp Business so the top Delete trash icon appears!).
        - TYPE_TEXT: type textToType into editable element at targetIndex (search box, message input, etc.).
        - SCROLL_DOWN: scroll down to reveal more chats/items.
        - SCROLL_UP: scroll up.
        - BACK: press Android back.
        - HOME: go to home screen.
        - WAIT: wait briefly if the app is loading/transitioning.
        - ASK_CONFIRM: ONLY when a final irreversible button (like "Delete chat" or "Delete for everyone") is visible on screen and user requires confirmation; set targetIndex to that button and spokenMessage asking "Say confirm to delete".
        - DONE: the goal is fully achieved on the current screen.
        - FAIL: impossible or blocked (explain concisely in spokenMessage).

        For WhatsApp/WhatsApp Business chat deletion:
        1. If not in target WhatsApp package, OPEN_APP first.
        2. Find the contact (e.g. Kelvin or pinned chat row) by scrolling or clicking Search and typing the name.
        3. Once the chat row is visible, LONG_PRESS that row (NOT click, unless user asked to open and delete specific messages inside).
        4. After long-press selects the row, CLICK the Delete / Trash icon in the toolbar.
        5. When the confirmation dialog appears ("Delete chat?"), either ASK_CONFIRM (if confirmation required) or CLICK "Delete chat" / "DELETE" button.

        Keep spokenMessage very short (under 15 words, natural TTS). Keep reason concise.
    """.trimIndent()

    private val schema = Schema.obj(
        properties = mapOf(
            "action" to Schema.enumeration(ScreenActionKind.entries.map { it.name }, "Next human-like action"),
            "targetIndex" to Schema.integer("Element index from the screen list, or -1 if unused"),
            "targetPackage" to Schema.string("Package name for OPEN_APP, else empty"),
            "textToType" to Schema.string("Text for TYPE_TEXT, else empty"),
            "spokenMessage" to Schema.string("Short spoken feedback for TTS"),
            "reason" to Schema.string("Concise 1-sentence reason for this step"),
        )
    )

    private fun makeModel(name: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = name,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = schema
                maxOutputTokens = 2048
                thinkingConfig = thinkingConfig { thinkingLevel = level }
            },
            systemInstruction = content { text(systemPrompt) },
        )

    private val primaryModel by lazy { makeModel("gemini-4-hydrogen", ThinkingLevel.LOW) }
    private val fallbackModel by lazy { makeModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL) }

    // Fast multimodal audio transcriber for when Android SpeechRecognizer is unavailable
    private val audioTranscribePrimary by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            systemInstruction = content {
                text("Transcribe the user's spoken phone command accurately as plain text only. If there is no clear human speech, only silence, or background noise, return literally an empty string. Never write 'No speech detected' or any explanation.")
            },
        )
    }

    private val audioTranscribeFallback by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content {
                text("Transcribe the user's spoken phone command as plain text only. If there is no clear human speech or only silence, return an empty string. Never explain or write 'No speech detected'.")
            },
        )
    }

    suspend fun transcribeAudio(bytes: ByteArray, mimeType: String): String {
        val prompt = content {
            inlineData(bytes, mimeType)
            text("Transcribe what the user asked their phone to do.")
        }
        return runWithFailover(audioTranscribePrimary, audioTranscribeFallback) { model ->
            val sb = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                chunk.text?.let { sb.append(it) }
            }
            sb.toString().trim()
        }
    }

    suspend fun nextAction(
        goal: String,
        currentPackage: String,
        screenElementsText: String,
        historySteps: List<String>,
        preferredWhatsApp: PreferredWhatsApp,
        requireDestructiveConfirm: Boolean,
    ): ScreenStepDecision {
        val prompt = buildString {
            appendLine("USER GOAL: $goal")
            appendLine("PREFERRED WHATSAPP: ${preferredWhatsApp.displayName} (${preferredWhatsApp.packageName})")
            appendLine("REQUIRE CONFIRM FOR FINAL DELETE: $requireDestructiveConfirm")
            appendLine("CURRENT APP PACKAGE: ${currentPackage.ifBlank { "unknown" }}")
            if (historySteps.isNotEmpty()) {
                appendLine("PREVIOUS STEPS:")
                historySteps.takeLast(6).forEachIndexed { idx, s ->
                    appendLine("  ${idx + 1}. $s")
                }
            }
            appendLine("VISIBLE SCREEN ELEMENTS:")
            appendLine(screenElementsText.ifBlank { "(empty screen)" })
            appendLine("Return the single best next action JSON.")
        }

        val jsonText = runWithFailover(primaryModel, fallbackModel) { model ->
            val sb = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                chunk.text?.let { sb.append(it) }
            }
            sb.toString()
        }

        if (jsonText.isBlank()) {
            throw IllegalStateException("Agent planner returned empty output.")
        }
        val json = JSONObject(jsonText)
        return ScreenStepDecision(
            action = runCatching {
                ScreenActionKind.valueOf(json.optString("action", "FAIL"))
            }.getOrDefault(ScreenActionKind.FAIL),
            targetIndex = json.optInt("targetIndex", -1),
            targetPackage = json.optString("targetPackage", ""),
            textToType = json.optString("textToType", ""),
            spokenMessage = json.optString("spokenMessage", ""),
            reason = json.optString("reason", ""),
        )
    }

    private fun isTransient(error: Exception): Boolean {
        if (error is RequestTimeoutException || error is QuotaExceededException) return true
        if (error is ServerException) {
            val m = error.message.orEmpty().lowercase()
            if (m.contains("app check") || m.contains("400") || m.contains("401") || m.contains("403")) return false
            return listOf("429", "503", "504", "unavailable", "overload", "quota", "demand", "deadline")
                .any { m.contains(it) }
        }
        return false
    }

    private suspend fun <T> runWithFailover(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(FIRST_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary timed out; switching to fallback", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransient(e)) throw e
            Log.w(TAG, "Primary transient failure; switching to fallback", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }
}
