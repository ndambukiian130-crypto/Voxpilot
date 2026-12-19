package com.example.ai

import com.example.model.ActionType
import com.example.model.CommandPlan
import com.example.model.ExecutionMode
import com.example.model.PreferredWhatsApp
import com.example.model.RiskLevel
import com.example.service.SessionContext

/**
 * Zero-Firebase command planner backed by VoxPilot's offline conversational parser.
 * Produces structured CommandPlan objects for preview cards, routines, and history.
 */
class GeminiCommandPlanner {

    suspend fun planCommand(
        command: String,
        preferredWhatsApp: PreferredWhatsApp,
        installedAppNames: List<String>,
        session: SessionContext = SessionContext(),
    ): CommandPlan {
        val conv = ConversationalPlanner.parse(command, preferredWhatsApp, session)
        val first = conv.steps.firstOrNull()
        val hasDestructive = conv.steps.any { it.isDestructive }

        val actionType = when (first?.type) {
            VoiceStepType.OPEN_APP -> ActionType.OPEN_APP
            VoiceStepType.OPEN_SETTINGS -> ActionType.OPEN_SETTINGS
            VoiceStepType.SET_ALARM -> ActionType.SET_ALARM
            VoiceStepType.SET_TIMER -> ActionType.SET_TIMER
            VoiceStepType.DIAL_NUMBER -> ActionType.DIAL_NUMBER
            VoiceStepType.COMPOSE_SMS -> ActionType.COMPOSE_SMS
            VoiceStepType.COMPOSE_EMAIL -> ActionType.COMPOSE_EMAIL
            VoiceStepType.WEB_SEARCH -> ActionType.WEB_SEARCH
            VoiceStepType.OPEN_URL -> ActionType.OPEN_URL
            VoiceStepType.CREATE_EVENT -> ActionType.CREATE_EVENT
            VoiceStepType.DELETE_ALL, VoiceStepType.DELETE_TARGET, VoiceStepType.EMPTY_TRASH ->
                ActionType.GUIDED_MULTI_STEP
            else -> if (conv.steps.size > 1) ActionType.GUIDED_MULTI_STEP else ActionType.CONVERSATIONAL_REPLY
        }

        val executionMode = when {
            conv.steps.size > 1 -> ExecutionMode.GUIDED
            actionType in listOf(
                ActionType.OPEN_APP, ActionType.OPEN_SETTINGS, ActionType.SET_ALARM,
                ActionType.SET_TIMER, ActionType.DIAL_NUMBER, ActionType.COMPOSE_EMAIL,
                ActionType.WEB_SEARCH, ActionType.OPEN_URL, ActionType.CREATE_EVENT,
            ) -> ExecutionMode.DIRECT
            else -> ExecutionMode.GUIDED
        }

        val risk = when {
            hasDestructive -> RiskLevel.DESTRUCTIVE_GUIDANCE
            actionType in listOf(ActionType.DIAL_NUMBER, ActionType.COMPOSE_SMS, ActionType.COMPOSE_EMAIL) -> RiskLevel.SENSITIVE
            else -> RiskLevel.SAFE
        }

        val alarmHour = if (first?.type == VoiceStepType.SET_ALARM) {
            first.text.substringBefore(":").toIntOrNull() ?: -1
        } else -1
        val alarmMin = if (first?.type == VoiceStepType.SET_ALARM) {
            first.text.substringAfter(":").toIntOrNull() ?: -1
        } else -1

        return CommandPlan(
            originalCommand = command,
            actionType = actionType,
            executionMode = executionMode,
            riskLevel = risk,
            title = conv.steps.firstOrNull()?.description?.take(36) ?: "Voice Action",
            summary = conv.steps.joinToString(" -> ") { it.description },
            spokenReply = conv.spokenSummary,
            targetAppName = if (first?.type == VoiceStepType.OPEN_APP) first.target else "",
            phoneNumber = if (first?.type == VoiceStepType.DIAL_NUMBER) first.target else "",
            emailAddress = if (first?.type == VoiceStepType.COMPOSE_EMAIL) first.target else "",
            messageBody = first?.text.orEmpty(),
            queryOrUrl = first?.text?.ifBlank { first.target }.orEmpty(),
            alarmHour = alarmHour,
            alarmMinute = alarmMin,
            timerSeconds = if (first?.type == VoiceStepType.SET_TIMER) first.count else 0,
            settingsTarget = if (first?.type == VoiceStepType.OPEN_SETTINGS) first.target else "GENERAL",
            manualSteps = conv.steps.map { it.description },
            complianceHint = if (hasDestructive) {
                "Safety gate enabled: VoxPilot will speak a confirmation prompt before executing."
            } else "",
        )
    }
}
