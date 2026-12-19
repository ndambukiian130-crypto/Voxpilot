package com.example.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScreenNodeSnapshot(
    val index: Int,
    val label: String,
    val contentDescription: String,
    val viewId: String,
    val className: String,
    val isClickable: Boolean,
    val isLongClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isCheckable: Boolean = false,
    val isChecked: Boolean = false,
    val centerX: Int,
    val centerY: Int,
    val leftX: Int = 0,
    val topY: Int = 0,
    val rightX: Int = 0,
    val bottomY: Int = 0,
) {
    val combinedText: String
        get() = listOf(label, contentDescription).filter { it.isNotBlank() }.joinToString(" ").trim()
}

data class SessionContext(
    val lastOpenedApp: String = "",
    val lastOpenedPackage: String = "",
    val lastSearchQuery: String = "",
    val lastContactName: String = "",
    val lastFocusedFieldHint: String = "",
    val lastActionSummary: String = "",
)

data class ScreenCapture(
    val packageName: String,
    val elements: List<ScreenNodeSnapshot>,
    val compactText: String,
    val capturedAt: Long = System.currentTimeMillis(),
)

enum class AgentPhase {
    IDLE,
    LISTENING,
    THINKING,
    ACTING,
    WAITING_CONFIRM,
    PAUSED,
    DONE,
    ERROR,
}

data class AgentStepEntry(
    val id: Long = System.nanoTime(),
    val stepNumber: Int,
    val action: String,
    val description: String,
    val timestamp: Long = System.currentTimeMillis(),
)

data class LiveAgentState(
    val isServiceRunning: Boolean = false,
    val isAccessibilityConnected: Boolean = false,
    val isAppInForeground: Boolean = true,
    val isSystemVoiceOpen: Boolean = false,
    val isPaused: Boolean = false,
    val phase: AgentPhase = AgentPhase.IDLE,
    val activeGoal: String = "",
    val currentAppPackage: String = "",
    val lastSpoken: String = "",
    val lastTranscript: String = "",
    val pendingConfirmPrompt: String? = null,
    val steps: List<AgentStepEntry> = emptyList(),
    val errorMessage: String? = null,
    val rmsDb: Float = 0f,
    val session: SessionContext = SessionContext(),
)

object PilotBus {
    private val _agentState = MutableStateFlow(LiveAgentState())
    val agentState: StateFlow<LiveAgentState> = _agentState.asStateFlow()

    fun update(transform: (LiveAgentState) -> LiveAgentState) {
        _agentState.value = transform(_agentState.value)
    }

    fun updateSession(transform: (SessionContext) -> SessionContext) {
        _agentState.value = _agentState.value.let { current ->
            current.copy(session = transform(current.session))
        }
    }

    fun appendStep(action: String, description: String) {
        _agentState.value = _agentState.value.let { current ->
            val nextNum = (current.steps.lastOrNull()?.stepNumber ?: 0) + 1
            current.copy(
                steps = (current.steps + AgentStepEntry(
                    stepNumber = nextNum,
                    action = action,
                    description = description,
                )).takeLast(20)
            )
        }
    }

    fun clearSteps() {
        _agentState.value = _agentState.value.copy(
            steps = emptyList(),
            errorMessage = null,
            pendingConfirmPrompt = null,
        )
    }
}
