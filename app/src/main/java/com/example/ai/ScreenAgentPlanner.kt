package com.example.ai

import com.example.model.PreferredWhatsApp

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

/**
 * Zero-Firebase screen decision helper.
 * Uses the user's optional free-tier API key ONLY when supplied in Settings;
 * otherwise returns null so the on-device ConversationalPlanner runs 100% offline.
 */
class ScreenAgentPlanner {

    suspend fun nextAction(
        goal: String,
        currentPackage: String,
        screenElementsText: String,
        historySteps: List<String>,
        preferredWhatsApp: PreferredWhatsApp,
        requireDestructiveConfirm: Boolean,
        optionalApiKey: String = "",
    ): ScreenStepDecision? {
        if (optionalApiKey.isBlank()) return null
        return OptionalLlmClient.planStepFromScreen(
            apiKey = optionalApiKey,
            goal = goal,
            currentPackage = currentPackage,
            screenElements = screenElementsText,
            history = historySteps,
            requireConfirm = requireDestructiveConfirm,
        )
    }
}
