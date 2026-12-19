package com.example.ui

import android.app.Application
import android.provider.Settings
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiCommandPlanner
import com.example.ai.ScreenAgentPlanner
import com.example.data.AppDatabase
import com.example.data.PilotRepository
import com.example.data.SettingsStore
import com.example.model.AppTab
import com.example.model.CommandLog
import com.example.model.CommandPlan
import com.example.model.DetectedApp
import com.example.model.ExecutionMode
import com.example.model.ExecutionResult
import com.example.model.LogStatus
import com.example.model.PilotSettings
import com.example.model.PreferredWhatsApp
import com.example.model.RiskLevel
import com.example.model.VoiceRoutine
import com.example.platform.IntentExecutor
import com.example.platform.SpeechSnapshot
import com.example.platform.VoiceSpeechManager
import com.example.service.LiveAgentState
import com.example.service.PilotBus
import com.example.service.VoiceAgentService
import com.example.service.VoxPilotAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PlannerUiState {
    data object Idle : PlannerUiState
    data class Planning(val command: String) : PlannerUiState
    data class Ready(
        val plan: CommandPlan,
        val completedSteps: Set<Int> = emptySet(),
        val executionResult: ExecutionResult? = null,
    ) : PlannerUiState
    data class Error(val command: String, val message: String) : PlannerUiState
}

class PilotViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "PilotViewModel"
    }

    private val appContext = application.applicationContext
    private val database = AppDatabase.getInstance(application)
    private val settingsStore = SettingsStore(application)
    private val repository = PilotRepository(
        routineDao = database.routineDao(),
        commandLogDao = database.commandLogDao(),
        settingsStore = settingsStore,
    )
    private val planner = GeminiCommandPlanner()
    private val screenPlanner = ScreenAgentPlanner()
    private val intentExecutor = IntentExecutor(application)
    private val speechManager = VoiceSpeechManager(
        context = application,
        onFinalTranscript = { spoken ->
            handleSpokenInApp(spoken)
        },
        onAudioClipCaptured = { bytes, mimeType ->
            transcribeAndRunAudio(bytes, mimeType)
        }
    )

    val speechState: StateFlow<SpeechSnapshot> = speechManager.state
    val agentState: StateFlow<LiveAgentState> = PilotBus.agentState

    val routines: StateFlow<List<VoiceRoutine>> = repository.routines.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val logs: StateFlow<List<CommandLog>> = repository.logs.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    val settings: StateFlow<PilotSettings> = repository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PilotSettings(),
    )

    private val _selectedTab = MutableStateFlow(AppTab.VOICE)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _typedCommand = MutableStateFlow("")
    val typedCommand: StateFlow<String> = _typedCommand.asStateFlow()

    private val _plannerState = MutableStateFlow<PlannerUiState>(PlannerUiState.Idle)
    val plannerState: StateFlow<PlannerUiState> = _plannerState.asStateFlow()

    private val _detectedApps = MutableStateFlow<List<DetectedApp>>(emptyList())
    val detectedApps: StateFlow<List<DetectedApp>> = _detectedApps.asStateFlow()

    private val _isAccessibilityEnabled = MutableStateFlow(false)
    val isAccessibilityEnabled: StateFlow<Boolean> = _isAccessibilityEnabled.asStateFlow()

    private val _isOverlayAllowed = MutableStateFlow(false)
    val isOverlayAllowed: StateFlow<Boolean> = _isOverlayAllowed.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    init {
        viewModelScope.launch {
            repository.ensureStarterRoutines()
        }
        viewModelScope.launch {
            settings.collect { current ->
                speechManager.setSpeechRate(current.ttsSpeechRate)
            }
        }
        refreshSystemStatus()
    }

    fun refreshSystemStatus() {
        _detectedApps.value = intentExecutor.detectKnownApps()
        val accEnabled = VoxPilotAccessibilityService.isEnabledInSettings(appContext) ||
            VoxPilotAccessibilityService.isConnected()
        _isAccessibilityEnabled.value = accEnabled
        _isOverlayAllowed.value = Settings.canDrawOverlays(appContext)
        PilotBus.update {
            it.copy(isAccessibilityConnected = VoxPilotAccessibilityService.isConnected())
        }
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
        if (tab == AppTab.SETTINGS || tab == AppTab.VOICE) {
            refreshSystemStatus()
        }
    }

    fun onTypedCommandChange(value: String) {
        _typedCommand.value = value
    }

    fun startVoiceListening() {
        _selectedTab.value = AppTab.VOICE
        val wasServiceRunning = PilotBus.agentState.value.isServiceRunning
        if (wasServiceRunning) {
            VoiceAgentService.stop(appContext)
        }
        viewModelScope.launch {
            if (wasServiceRunning) delay(240L)
            speechManager.startListening()
        }
    }

    fun startGeminiMicRecording() {
        _selectedTab.value = AppTab.VOICE
        val wasServiceRunning = PilotBus.agentState.value.isServiceRunning
        if (wasServiceRunning) {
            VoiceAgentService.stop(appContext)
        }
        viewModelScope.launch {
            if (wasServiceRunning) delay(240L)
            speechManager.startAudioFallback()
        }
    }

    fun prepareForSystemVoice(): Boolean {
        speechManager.stopListening()
        val wasServiceRunning = PilotBus.agentState.value.isServiceRunning
        PilotBus.update { it.copy(isSystemVoiceOpen = true) }
        if (wasServiceRunning) {
            VoiceAgentService.stop(appContext)
        }
        return wasServiceRunning
    }

    fun onSystemVoiceClosed() {
        PilotBus.update { it.copy(isSystemVoiceOpen = false) }
    }

    fun stopVoiceListening() {
        speechManager.stopListening()
    }

    fun dismissSpeechError() {
        speechManager.clearError()
    }

    fun toggleHiddenPilot() {
        refreshSystemStatus()
        if (PilotBus.agentState.value.isServiceRunning) {
            VoiceAgentService.stop(appContext)
            _toastEvents.tryEmit("Hidden Pilot stopped.")
        } else {
            speechManager.stopListening()
            VoiceAgentService.start(appContext)
            _toastEvents.tryEmit(
                if (VoxPilotAccessibilityService.isConnected()) {
                    "Hidden Pilot listening hands-free."
                } else {
                    "Hidden Pilot listening. Enable Accessibility Control to operate other apps."
                }
            )
        }
    }

    private fun handleSpokenInApp(spoken: String) {
        val cleaned = spoken.trim()
        val lower = cleaned.lowercase()
        _typedCommand.value = cleaned

        // Instant spoken control for active plan cards ("execute now", "cancel", etc.)
        val active = _plannerState.value as? PlannerUiState.Ready
        if (active != null && active.executionResult == null) {
            if (lower == "execute now" || lower == "execute" || lower == "run it" ||
                lower == "click now" || lower == "confirm" || lower == "yes"
            ) {
                executeActivePlan()
                return
            }
            if (lower == "cancel" || lower == "stop" || lower == "no") {
                cancelActivePlan()
                return
            }
        }
        submitCommand(cleaned)
    }

    private fun isSilenceSentinel(text: String): Boolean {
        val clean = text.trim().lowercase().removeSurrounding("\"").removeSurrounding("(", ")").removeSurrounding("[", "]").trim()
        return clean.isBlank() ||
            clean == "no speech detected" ||
            clean == "no speech" ||
            clean == "silence" ||
            clean == "inaudible" ||
            clean == "none" ||
            clean == "n/a" ||
            clean.startsWith("no audible speech") ||
            clean.startsWith("no clear speech")
    }

    private fun transcribeAndRunAudio(bytes: ByteArray, mimeType: String) {
        _plannerState.value = PlannerUiState.Idle
        _toastEvents.tryEmit(
            "Offline zero-Firebase mode uses on-device SpeechRecognizer. Tap the mic orb or System Voice to speak."
        )
    }

    fun submitCommand(rawCommand: String, fromRoutineId: Int? = null) {
        val cleaned = rawCommand.trim()
        if (cleaned.isEmpty()) return

        speechManager.stopSpeaking()
        _selectedTab.value = AppTab.VOICE
        _typedCommand.value = cleaned

        viewModelScope.launch {
            if (fromRoutineId != null) {
                repository.markRoutineUsed(fromRoutineId)
            }

            // If AccessibilityService is connected AND the user asks for an interactive/cross-app task
            // (like deleting messages in WhatsApp Business or clicking inside another app), run the live human-like agent!
            val accConnected = VoxPilotAccessibilityService.isConnected()
            if (accConnected && looksLikeCrossAppAgentTask(cleaned)) {
                _plannerState.value = PlannerUiState.Idle
                VoiceAgentService.runGoal(appContext, cleaned)
                repository.addLog(
                    CommandLog(
                        commandText = cleaned,
                        actionType = "AGENT_LOOP",
                        planTitle = "Autonomous Voice Task",
                        summary = "Dispatched to Accessibility Pilot to operate phone step-by-step.",
                        status = LogStatus.EXECUTED,
                        detailMessage = cleaned,
                    )
                )
                return@launch
            }

            _plannerState.value = PlannerUiState.Planning(cleaned)
            val currentSettings = settings.value
            val installedNames = _detectedApps.value.filter { it.isInstalled }.map { it.name }

            try {
                val plan = planner.planCommand(
                    command = cleaned,
                    preferredWhatsApp = currentSettings.preferredWhatsApp,
                    installedAppNames = installedNames,
                    session = PilotBus.agentState.value.session,
                )

                val shouldAutoRun = currentSettings.autoLaunchSafeIntents &&
                    plan.executionMode == ExecutionMode.DIRECT &&
                    plan.riskLevel == RiskLevel.SAFE

                val isPureReply = plan.executionMode == ExecutionMode.REPLY

                if (shouldAutoRun) {
                    val result = intentExecutor.execute(plan, currentSettings.preferredWhatsApp)
                    _plannerState.value = PlannerUiState.Ready(
                        plan = plan,
                        completedSteps = emptySet(),
                        executionResult = result,
                    )
                    logExecution(plan, result)
                    speakIfEnabled(currentSettings, plan.spokenReply)
                } else if (isPureReply) {
                    val result = ExecutionResult.ReplyOnly(plan.spokenReply)
                    _plannerState.value = PlannerUiState.Ready(
                        plan = plan,
                        completedSteps = emptySet(),
                        executionResult = result,
                    )
                    logExecution(plan, result)
                    speakIfEnabled(currentSettings, plan.spokenReply)
                } else {
                    _plannerState.value = PlannerUiState.Ready(plan = plan)
                    val shouldWait = currentSettings.confirmBeforeExecuting ||
                        plan.riskLevel != RiskLevel.SAFE ||
                        plan.executionMode == ExecutionMode.GUIDED
                    if (!shouldWait) {
                        executeActivePlan()
                    } else {
                        speakIfEnabled(currentSettings, plan.spokenReply)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Command planning timed out", e)
                val msg = "Planning timed out. Please check your connection and try again."
                _plannerState.value = PlannerUiState.Error(cleaned, msg)
                repository.addLog(
                    CommandLog(
                        commandText = cleaned,
                        actionType = "ERROR",
                        planTitle = "Timeout",
                        summary = msg,
                        status = LogStatus.FAILED,
                        detailMessage = msg,
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to plan command", e)
                val msg = e.localizedMessage ?: "Could not plan this command. Please try again."
                _plannerState.value = PlannerUiState.Error(cleaned, msg)
                repository.addLog(
                    CommandLog(
                        commandText = cleaned,
                        actionType = "ERROR",
                        planTitle = "Planner Error",
                        summary = msg,
                        status = LogStatus.FAILED,
                        detailMessage = msg,
                    )
                )
            }
        }
    }

    private fun looksLikeCrossAppAgentTask(cmd: String): Boolean {
        val lower = cmd.lowercase()
        val keywords = listOf(
            "delete", "clear chat", "remove", "pinned", "long press", "double tap",
            "click", "tap", "press", "scroll", "swipe", "zoom", "pinch",
            "type ", "append", "send", "execute now", "search for", "search ",
            "then ", "and go", "and open", "first two", "first three",
            "recently deleted", "empty trash", "flashlight", "torch", "volume",
            "mute", "unmute", "pause", "play", "skip", "read screen", "recents",
            "notifications", "quick settings", "lock screen", "dismiss", "select all",
            "go home", "go back", "unpin", "archive", "block",
        )
        return keywords.any { lower.contains(it) }
    }

    fun executeActivePlan() {
        val current = _plannerState.value as? PlannerUiState.Ready ?: return
        if (VoxPilotAccessibilityService.isConnected() &&
            current.plan.executionMode == ExecutionMode.GUIDED &&
            current.plan.manualSteps.isNotEmpty()
        ) {
            VoiceAgentService.runGoal(appContext, current.plan.originalCommand)
            _toastEvents.tryEmit("Operating phone automatically…")
            return
        }

        val currentSettings = settings.value
        val result = intentExecutor.execute(current.plan, currentSettings.preferredWhatsApp)
        _plannerState.value = current.copy(executionResult = result)

        viewModelScope.launch {
            logExecution(current.plan, result)
        }

        val feedback = when (result) {
            is ExecutionResult.Executed -> result.message
            is ExecutionResult.GuidedLaunched -> result.message
            is ExecutionResult.AppNotInstalled -> result.message
            is ExecutionResult.Failed -> result.message
            is ExecutionResult.ReplyOnly -> result.message
        }
        _toastEvents.tryEmit(feedback)
        if (currentSettings.spokenFeedbackEnabled) {
            val spoken = when {
                result is ExecutionResult.GuidedLaunched && current.plan.manualSteps.isNotEmpty() ->
                    "${result.message} First step: ${current.plan.manualSteps.first()}"
                else -> feedback
            }
            speechManager.speak(spoken)
        }
    }

    fun cancelActivePlan() {
        val current = _plannerState.value as? PlannerUiState.Ready
        speechManager.stopSpeaking()
        if (current != null && current.executionResult == null) {
            viewModelScope.launch {
                repository.addLog(
                    CommandLog(
                        commandText = current.plan.originalCommand,
                        actionType = current.plan.actionType.name,
                        planTitle = current.plan.title,
                        summary = current.plan.summary,
                        status = LogStatus.CANCELLED,
                        detailMessage = "Cancelled before launching.",
                        targetAppName = current.plan.targetAppName,
                        manualStepsJoined = current.plan.manualSteps.joinToString("\n"),
                    )
                )
            }
        }
        _plannerState.value = PlannerUiState.Idle
        _typedCommand.value = ""
    }

    fun clearActivePlan() {
        speechManager.stopSpeaking()
        PilotBus.clearSteps()
        _plannerState.value = PlannerUiState.Idle
        _typedCommand.value = ""
    }

    fun toggleStepDone(index: Int) {
        val current = _plannerState.value as? PlannerUiState.Ready ?: return
        val updated = current.completedSteps.toMutableSet()
        if (index in updated) updated.remove(index) else updated.add(index)
        _plannerState.value = current.copy(completedSteps = updated)
    }

    fun readActivePlanAloud() {
        val current = _plannerState.value as? PlannerUiState.Ready ?: return
        val full = buildString {
            append(current.plan.spokenReply.ifBlank { current.plan.summary })
            if (current.plan.manualSteps.isNotEmpty()) {
                append(". Steps: ")
                current.plan.manualSteps.forEachIndexed { i, step ->
                    append("Step ${i + 1}: $step. ")
                }
            }
        }
        speechManager.speak(full)
    }

    fun savePlanAsRoutine(plan: CommandPlan) {
        viewModelScope.launch {
            val category = when {
                plan.targetAppName.contains("WhatsApp", ignoreCase = true) -> "Messaging"
                plan.actionType.name.contains("ALARM") || plan.actionType.name.contains("TIMER") -> "Clock"
                plan.actionType.name.contains("SETTINGS") -> "System"
                else -> "Apps"
            }
            repository.saveRoutine(
                VoiceRoutine(
                    title = plan.title,
                    phrase = plan.originalCommand,
                    category = category,
                )
            )
            _toastEvents.tryEmit("Saved \"${plan.title}\" to Routines.")
        }
    }

    fun saveRoutine(routine: VoiceRoutine) {
        viewModelScope.launch {
            repository.saveRoutine(routine)
            _toastEvents.tryEmit(if (routine.id == 0) "Routine created." else "Routine updated.")
        }
    }

    fun toggleRoutinePinned(routine: VoiceRoutine) {
        viewModelScope.launch {
            repository.saveRoutine(routine.copy(isPinned = !routine.isPinned))
        }
    }

    fun deleteRoutine(id: Int) {
        viewModelScope.launch {
            repository.deleteRoutine(id)
            _toastEvents.tryEmit("Routine removed.")
        }
    }

    fun deleteLog(id: Int) {
        viewModelScope.launch { repository.deleteLog(id) }
    }

    fun clearAllLogs() {
        viewModelScope.launch {
            repository.clearLogs()
            _toastEvents.tryEmit("Activity log cleared.")
        }
    }

    fun toggleSpokenFeedback(enabled: Boolean) {
        viewModelScope.launch {
            repository.setSpokenFeedback(enabled)
            if (!enabled) speechManager.stopSpeaking()
        }
    }

    fun updateSpeechRate(rate: Float) {
        viewModelScope.launch { repository.setSpeechRate(rate) }
    }

    fun toggleConfirmBefore(enabled: Boolean) {
        viewModelScope.launch { repository.setConfirmBefore(enabled) }
    }

    fun toggleAutoLaunchSafe(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoLaunchSafe(enabled) }
    }

    fun selectPreferredWhatsApp(preferred: PreferredWhatsApp) {
        viewModelScope.launch {
            repository.setPreferredWhatsApp(preferred)
            _toastEvents.tryEmit("Default messaging app set to ${preferred.displayName}.")
        }
    }

    fun toggleContinuousHidden(enabled: Boolean) {
        viewModelScope.launch {
            repository.setContinuousHiddenListening(enabled)
            _toastEvents.tryEmit(
                if (enabled) "Hidden Pilot set to continuous hands-free listening."
                else "Hidden Pilot set to push-to-listen from notification or pill."
            )
        }
    }

    fun saveOptionalApiKey(apiKey: String) {
        viewModelScope.launch {
            repository.setOptionalApiKey(apiKey)
            _toastEvents.tryEmit(
                if (apiKey.isBlank()) "Optional API key cleared. Running 100% offline."
                else "Optional API key saved locally on this device."
            )
        }
    }

    private suspend fun logExecution(plan: CommandPlan, result: ExecutionResult) {
        val (status, detail) = when (result) {
            is ExecutionResult.Executed -> LogStatus.EXECUTED to result.message
            is ExecutionResult.GuidedLaunched -> LogStatus.GUIDED to result.message
            is ExecutionResult.AppNotInstalled -> LogStatus.FAILED to result.message
            is ExecutionResult.Failed -> LogStatus.FAILED to result.message
            is ExecutionResult.ReplyOnly -> LogStatus.EXECUTED to result.message
        }
        repository.addLog(
            CommandLog(
                commandText = plan.originalCommand,
                actionType = plan.actionType.name,
                planTitle = plan.title,
                summary = plan.summary,
                status = status,
                detailMessage = detail,
                targetAppName = plan.targetAppName,
                manualStepsJoined = plan.manualSteps.joinToString("\n"),
            )
        )
    }

    private fun speakIfEnabled(currentSettings: PilotSettings, message: String) {
        if (currentSettings.spokenFeedbackEnabled) {
            speechManager.speak(message)
        }
    }

    override fun onCleared() {
        super.onCleared()
        speechManager.release()
    }
}
