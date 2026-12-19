package com.example.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.AlarmClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.VoxPilotApplication
import com.example.ai.ConversationalPlanner
import com.example.ai.ScreenActionKind
import com.example.ai.ScreenAgentPlanner
import com.example.ai.VoiceActionStep
import com.example.ai.VoiceStepType
import com.example.data.SettingsStore
import com.example.model.PilotSettings
import com.example.platform.IntentExecutor
import com.example.platform.SystemDeviceController
import com.example.platform.VoiceSpeechManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Zero-Firebase foreground voice agent ("Hidden Pilot").
 * Runs persistently in the background with Pause/Resume, Listen, Stop,
 * and Confirm/Cancel notification controls, executing queued multi-step
 * conversational commands via VoxPilotAccessibilityService.
 */
class VoiceAgentService : Service() {

    companion object {
        private const val TAG = "VoiceAgentService"
        private const val NOTIF_ID = 4102

        const val ACTION_START = "com.example.action.AGENT_START"
        const val ACTION_STOP = "com.example.action.AGENT_STOP"
        const val ACTION_PAUSE_TOGGLE = "com.example.action.AGENT_PAUSE"
        const val ACTION_LISTEN_NOW = "com.example.action.AGENT_LISTEN_NOW"
        const val ACTION_CONFIRM_PENDING = "com.example.action.AGENT_CONFIRM"
        const val ACTION_CANCEL_PENDING = "com.example.action.AGENT_CANCEL"
        const val ACTION_RUN_GOAL = "com.example.action.AGENT_RUN_GOAL"
        const val EXTRA_GOAL = "extra_goal"

        fun start(context: Context) = startWith(context, Intent(context, VoiceAgentService::class.java).apply {
            action = ACTION_START
        })

        fun runGoal(context: Context, goal: String) = startWith(context, Intent(context, VoiceAgentService::class.java).apply {
            action = ACTION_RUN_GOAL
            putExtra(EXTRA_GOAL, goal)
        })

        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, VoiceAgentService::class.java).apply { action = ACTION_STOP })
            }
        }

        private fun startWith(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val optionalAi = ScreenAgentPlanner()
    private lateinit var settingsStore: SettingsStore
    private lateinit var intentExecutor: IntentExecutor
    private lateinit var deviceController: SystemDeviceController
    private lateinit var speechManager: VoiceSpeechManager

    private var queueJob: Job? = null
    private var paused = false
    private var pendingSteps: List<VoiceActionStep> = emptyList()
    private var pendingConfirmStep: VoiceActionStep? = null
    private var pendingGoalLabel: String = ""

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayStatusText: TextView? = null

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        intentExecutor = IntentExecutor(this)
        deviceController = SystemDeviceController(this)
        speechManager = VoiceSpeechManager(
            context = this,
            onFinalTranscript = { spoken -> handleVoiceUtterance(spoken) },
            onAudioClipCaptured = null,
        )
        startForegroundCompat("Hidden Pilot ready — listening…")

        scope.launch {
            speechManager.state.collect { s ->
                PilotBus.update {
                    it.copy(
                        rmsDb = s.rmsDb,
                        lastTranscript = if (s.partialText.isNotBlank()) s.partialText else it.lastTranscript,
                        phase = when {
                            paused -> AgentPhase.PAUSED
                            pendingConfirmStep != null -> AgentPhase.WAITING_CONFIRM
                            queueJob?.isActive == true -> it.phase
                            s.isListening -> AgentPhase.LISTENING
                            else -> it.phase
                        },
                    )
                }
                refreshOverlayText()
            }
        }
        scope.launch {
            PilotBus.agentState.collect { refreshOverlayText() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelfClean()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_TOGGLE -> {
                paused = !paused
                PilotBus.update { it.copy(isPaused = paused, phase = if (paused) AgentPhase.PAUSED else AgentPhase.LISTENING) }
                if (paused) {
                    speechManager.setContinuousMode(false)
                    speechManager.stopListening()
                    updateNotification("Hidden Pilot paused")
                } else {
                    scope.launch {
                        val s = settingsStore.settings.first()
                        speechManager.setContinuousMode(s.continuousHiddenListening)
                        speechManager.startListening()
                    }
                    updateNotification("Listening hands-free…")
                }
                return START_STICKY
            }
            ACTION_LISTEN_NOW -> {
                paused = false
                PilotBus.update { it.copy(isPaused = false, phase = AgentPhase.LISTENING) }
                speechManager.startListening()
                updateNotification("Listening for command…")
                return START_STICKY
            }
            ACTION_CONFIRM_PENDING -> {
                confirmPendingAction()
                return START_STICKY
            }
            ACTION_CANCEL_PENDING -> {
                cancelPendingAction()
                return START_STICKY
            }
            ACTION_RUN_GOAL -> {
                val goal = intent.getStringExtra(EXTRA_GOAL)?.trim().orEmpty()
                if (goal.isNotEmpty()) {
                    paused = false
                    PilotBus.update { it.copy(isServiceRunning = true, isPaused = false) }
                    ensureOverlay()
                    launchGoal(goal)
                }
                return START_STICKY
            }
            else -> {
                paused = false
                PilotBus.update {
                    it.copy(
                        isServiceRunning = true,
                        isPaused = false,
                        isAccessibilityConnected = VoxPilotAccessibilityService.isConnected(),
                        phase = AgentPhase.LISTENING,
                        errorMessage = null,
                    )
                }
                ensureOverlay()
                scope.launch {
                    val s = settingsStore.settings.first()
                    speechManager.setSpeechRate(s.ttsSpeechRate)
                    speechManager.setContinuousMode(s.continuousHiddenListening)
                    speechManager.startListening()
                    if (s.spokenFeedbackEnabled) {
                        speechManager.speak("Hidden Pilot ready.")
                    }
                    updateNotification(
                        if (s.continuousHiddenListening) "Listening hands-free…" else "Tap Listen to speak"
                    )
                }
                return START_STICKY
            }
        }
    }

    private fun handleVoiceUtterance(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val lower = text.lowercase()
        PilotBus.update { it.copy(lastTranscript = text) }

        // Instant spoken controls
        when {
            lower in listOf("stop pilot", "exit pilot", "shut down pilot") -> {
                speechManager.speak("Stopping Hidden Pilot.")
                stopSelfClean()
                return
            }
            lower == "pause" || lower == "pause pilot" -> {
                paused = true
                speechManager.setContinuousMode(false)
                speechManager.stopListening()
                PilotBus.update { it.copy(isPaused = true, phase = AgentPhase.PAUSED) }
                updateNotification("Hidden Pilot paused")
                speechManager.speak("Paused.")
                return
            }
            lower == "resume" || lower == "continue" -> {
                if (paused) {
                    paused = false
                    PilotBus.update { it.copy(isPaused = false, phase = AgentPhase.LISTENING) }
                    scope.launch {
                        val s = settingsStore.settings.first()
                        speechManager.setContinuousMode(s.continuousHiddenListening)
                        speechManager.startListening()
                    }
                    speechManager.speak("Resumed.")
                    return
                }
            }
            pendingConfirmStep != null && lower in listOf(
                "yes", "confirm", "do it", "proceed", "okay", "ok", "execute", "execute now", "delete it", "send it"
            ) -> {
                confirmPendingAction()
                return
            }
            pendingConfirmStep != null && lower in listOf("cancel", "no", "stop", "never mind", "abort") -> {
                cancelPendingAction()
                return
            }
            lower in listOf("cancel", "stop", "never mind", "abort") -> {
                queueJob?.cancel()
                clearConfirmationState()
                PilotBus.update { it.copy(phase = AgentPhase.LISTENING) }
                speechManager.speak("Cancelled.")
                updateNotification("Listening hands-free…")
                return
            }
        }

        if (paused) return
        launchGoal(text)
    }

    private fun confirmPendingAction() {
        val step = pendingConfirmStep ?: return
        val remaining = pendingSteps
        clearConfirmationState()
        scope.launch {
            val settings = settingsStore.settings.first()
            PilotBus.appendStep("CONFIRMED", "Confirmed: ${step.description}")
            val ok = executeSingleStep(step, settings, skipConfirm = true)
            if (ok && remaining.isNotEmpty()) {
                runQueue(pendingGoalLabel, remaining, settings)
            } else {
                PilotBus.update { it.copy(phase = if (ok) AgentPhase.DONE else AgentPhase.ERROR) }
                updateNotification(if (ok) "Done: ${step.description}" else "Stopped: ${step.description}")
                resumeListeningIfEnabled(settings)
            }
        }
    }

    private fun cancelPendingAction() {
        clearConfirmationState()
        queueJob?.cancel()
        PilotBus.appendStep("CANCELLED", "Action cancelled by user.")
        PilotBus.update { it.copy(phase = AgentPhase.LISTENING) }
        speechManager.speak("Cancelled.")
        updateNotification("Listening hands-free…")
    }

    private fun clearConfirmationState() {
        pendingConfirmStep = null
        pendingSteps = emptyList()
        PilotBus.update { it.copy(pendingConfirmPrompt = null) }
    }

    private fun launchGoal(goal: String) {
        queueJob?.cancel()
        clearConfirmationState()
        pendingGoalLabel = goal
        PilotBus.clearSteps()
        PilotBus.update {
            it.copy(
                activeGoal = goal,
                phase = AgentPhase.THINKING,
                errorMessage = null,
            )
        }
        updateNotification("Running: $goal")

        queueJob = scope.launch {
            val settings = settingsStore.settings.first()
            val plan = ConversationalPlanner.parse(
                rawUtterance = goal,
                preferredWhatsApp = settings.preferredWhatsApp,
                session = PilotBus.agentState.value.session,
            )
            plan.updatedContextHint?.let { hint ->
                PilotBus.updateSession { current ->
                    current.copy(
                        lastOpenedApp = hint.lastOpenedApp.ifBlank { current.lastOpenedApp },
                        lastSearchQuery = hint.lastSearchQuery.ifBlank { current.lastSearchQuery },
                        lastContactName = hint.lastContactName.ifBlank { current.lastContactName },
                    )
                }
            }
            if (plan.steps.isEmpty()) {
                speechManager.speak("Sorry, I didn't understand that command.")
                PilotBus.update { it.copy(phase = AgentPhase.LISTENING) }
                return@launch
            }
            runQueue(goal, plan.steps, settings)
        }
    }

    private suspend fun runQueue(goal: String, steps: List<VoiceActionStep>, settings: PilotSettings) {
        try {
            val history = mutableListOf<String>()
            for ((index, step) in steps.withIndex()) {
                if (paused) break

                // Safety gate for destructive/high-impact actions
                if (step.isDestructive && settings.confirmBeforeExecuting) {
                    pendingConfirmStep = step
                    pendingSteps = steps.drop(index + 1)
                    val prompt = step.confirmPrompt.ifBlank {
                        "Confirm ${step.description}? Say confirm or cancel."
                    }
                    PilotBus.appendStep("CONFIRM_GATE", prompt)
                    PilotBus.update {
                        it.copy(phase = AgentPhase.WAITING_CONFIRM, pendingConfirmPrompt = prompt)
                    }
                    updateNotification("Confirm: ${step.description}")
                    speechManager.speak(prompt)
                    speechManager.startListening()
                    return
                }

                PilotBus.update { it.copy(phase = AgentPhase.ACTING) }
                val ok = executeSingleStep(step, settings, skipConfirm = false)
                history.add("${step.type.name}: ${step.description} -> ${if (ok) "ok" else "miss"}")
                PilotBus.appendStep(step.type.name, if (ok) step.description else "Retrying/skipped: ${step.description}")

                // Optional user-supplied free-tier API key fallback if step failed
                if (!ok && settings.optionalApiKey.isNotBlank()) {
                    val acc = VoxPilotAccessibilityService.instance
                    if (acc != null) {
                        val cap = acc.captureScreen()
                        val decision = optionalAi.nextAction(
                            goal = goal,
                            currentPackage = cap.packageName,
                            screenElementsText = cap.compactText,
                            historySteps = history,
                            preferredWhatsApp = settings.preferredWhatsApp,
                            requireDestructiveConfirm = settings.confirmBeforeExecuting,
                            optionalApiKey = settings.optionalApiKey,
                        )
                        if (decision != null) {
                            runOptionalDecision(acc, decision)
                        }
                    }
                }

                delay(if (step.type == VoiceStepType.OPEN_APP) 1100L else 550L)
            }

            PilotBus.update { it.copy(phase = AgentPhase.DONE) }
            updateNotification("Done: $goal")
            if (settings.spokenFeedbackEnabled) {
                speechManager.speak("Done.")
            }
            resumeListeningIfEnabled(settings)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Queue execution error", e)
            PilotBus.update {
                it.copy(
                    phase = AgentPhase.ERROR,
                    errorMessage = e.localizedMessage ?: "Error running voice command.",
                )
            }
            speechManager.speak("Something went wrong.")
            resumeListeningIfEnabled(settings)
        }
    }

    private suspend fun executeSingleStep(
        step: VoiceActionStep,
        settings: PilotSettings,
        skipConfirm: Boolean,
    ): Boolean {
        val acc = VoxPilotAccessibilityService.instance

        return when (step.type) {
            // Hardware / System (works even without AccessibilityService!)
            VoiceStepType.TOGGLE_FLASHLIGHT -> {
                val msg = deviceController.setFlashlight(step.target)
                speechManager.speak(msg)
                true
            }
            VoiceStepType.ADJUST_VOLUME -> {
                val msg = deviceController.adjustVolume(step.target)
                speechManager.speak(msg)
                true
            }
            VoiceStepType.ADJUST_BRIGHTNESS -> {
                if (step.target == "settings") deviceController.openSettingsScreen("DISPLAY")
                else deviceController.openSettingsScreen("DISPLAY")
                true
            }
            VoiceStepType.MEDIA_CONTROL -> {
                val msg = deviceController.dispatchMedia(step.target)
                speechManager.speak(msg)
                true
            }
            VoiceStepType.OPEN_SETTINGS -> deviceController.openSettingsScreen(step.target)
            VoiceStepType.SET_TIMER -> {
                val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, step.count.coerceAtLeast(10))
                    putExtra(AlarmClock.EXTRA_MESSAGE, step.text)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent); true }.getOrDefault(false)
            }
            VoiceStepType.SET_ALARM -> {
                val h = step.text.substringBefore(":").toIntOrNull() ?: 7
                val m = step.text.substringAfter(":").toIntOrNull() ?: 0
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, h)
                    putExtra(AlarmClock.EXTRA_MINUTES, m)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent); true }.getOrDefault(false)
            }
            VoiceStepType.DIAL_NUMBER -> {
                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(step.target.filter { it.isDigit() || it == '+' })}")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent); true }.getOrDefault(false)
            }
            VoiceStepType.COMPOSE_EMAIL -> {
                val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(step.target)}")).apply {
                    if (step.text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, step.text)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent); true }.getOrDefault(false)
            }
            VoiceStepType.OPEN_URL -> {
                val url = if (step.target.startsWith("http")) step.target else "https://${step.target}"
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
            VoiceStepType.WEB_SEARCH -> {
                val url = "https://www.google.com/search?q=${Uri.encode(step.text)}"
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
            }
            VoiceStepType.OPEN_APP -> {
                val resolvedPkg = acc?.resolveInstalledAppPackage(step.target, settings.preferredWhatsApp)
                    ?.ifBlank { intentExecutor.resolvePackageForName(step.target, settings.preferredWhatsApp) }
                    ?: intentExecutor.resolvePackageForName(step.target, settings.preferredWhatsApp)

                val launched = if (acc != null) acc.openApp(resolvedPkg) else {
                    packageManager.getLaunchIntentForPackage(resolvedPkg)?.let {
                        startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        true
                    } ?: false
                }
                if (launched) {
                    PilotBus.updateSession { it.copy(lastOpenedApp = step.target, lastOpenedPackage = resolvedPkg) }
                    // Wait for target app window to become active
                    if (acc != null) {
                        waitForPackage(resolvedPkg, timeoutMs = 4000L)
                    }
                    true
                } else {
                    speechManager.speak("${step.target} is not installed.")
                    false
                }
            }
            VoiceStepType.WAIT -> {
                delay(step.count.toLong().coerceIn(300L, 4000L))
                true
            }
            VoiceStepType.SPEAK_REPLY -> {
                speechManager.speak(step.text)
                true
            }

            // Accessibility UI Actions
            else -> {
                if (acc == null) {
                    val msg = "Enable VoxPilot in Android Accessibility Settings to operate apps."
                    PilotBus.update { it.copy(errorMessage = msg, phase = AgentPhase.ERROR) }
                    speechManager.speak("Please enable VoxPilot Voice Control in Accessibility Settings.")
                    return false
                }
                executeAccessibilityStep(acc, step)
            }
        }
    }

    private suspend fun executeAccessibilityStep(
        acc: VoxPilotAccessibilityService,
        step: VoiceActionStep,
    ): Boolean {
        return when (step.type) {
            VoiceStepType.GLOBAL_HOME -> acc.pressHome()
            VoiceStepType.GLOBAL_BACK -> acc.pressBack()
            VoiceStepType.GLOBAL_RECENTS -> acc.openRecents()
            VoiceStepType.GLOBAL_NOTIFICATIONS -> acc.openNotifications()
            VoiceStepType.GLOBAL_QUICK_SETTINGS -> acc.openQuickSettings()
            VoiceStepType.GLOBAL_LOCK_SCREEN -> acc.lockScreen()
            VoiceStepType.DISMISS_DIALOG -> acc.dismissDialog()
            VoiceStepType.READ_SCREEN -> {
                speechManager.speak(acc.readScreenTextSummary())
                true
            }
            VoiceStepType.CLICK_TEXT -> retryUntil { acc.clickByText(step.target) }
            VoiceStepType.CLICK_ORDINAL -> acc.clickByOrdinal(step.count)
            VoiceStepType.LONG_PRESS_TEXT -> retryUntil { acc.longPressByText(step.target) }
            VoiceStepType.DOUBLE_TAP_TEXT -> retryUntil { acc.doubleTapByText(step.target) }
            VoiceStepType.TAP_COORDS -> acc.tapAt(step.x, step.y)
            VoiceStepType.SELECT_FIRST_N -> acc.selectFirstNItems(step.count) > 0
            VoiceStepType.SELECT_ALL -> acc.clickByText("Select all") || acc.clickByText("All")
            VoiceStepType.SCROLL_DOWN -> acc.scrollDown()
            VoiceStepType.SCROLL_UP -> acc.scrollUp()
            VoiceStepType.SCROLL_LEFT -> acc.scrollLeft()
            VoiceStepType.SCROLL_RIGHT -> acc.scrollRight()
            VoiceStepType.SCROLL_TO_TEXT -> acc.scrollUntilVisible(step.target, maxScrolls = 6)
            VoiceStepType.SWIPE -> acc.swipeDirection(step.target)
            VoiceStepType.ZOOM_IN -> acc.pinchZoom(zoomIn = true)
            VoiceStepType.ZOOM_OUT -> acc.pinchZoom(zoomIn = false)
            VoiceStepType.FOCUS_INPUT -> acc.focusSearchOrInput(step.target)
            VoiceStepType.TYPE_TEXT -> retryUntil { acc.typeIntoFocusedOrFirst(step.text, append = false) }
            VoiceStepType.APPEND_TEXT -> acc.typeIntoFocusedOrFirst(step.text, append = true)
            VoiceStepType.CLEAR_FIELD -> acc.clearFocusedOrFirstField()
            VoiceStepType.SEARCH_IN_APP -> {
                // Tap Search icon/bar if no editable field is visible yet
                if (!acc.focusSearchOrInput("search")) {
                    acc.clickByText("Search")
                    delay(450L)
                }
                delay(350L)
                val typed = retryUntil { acc.typeIntoFocusedOrFirst(step.text, append = false) }
                if (typed) {
                    delay(350L)
                    acc.pressSendOrImeEnter()
                }
                typed
            }
            VoiceStepType.PRESS_SEND -> retryUntil { acc.pressSendOrImeEnter() || acc.clickByText("Send") }
            VoiceStepType.DELETE_ALL -> {
                val tapped = acc.clickByText("Delete all") || acc.clickByText("Empty trash") || acc.clickByText("Delete")
                if (tapped) {
                    delay(500L)
                    acc.clickByText("Delete") || acc.clickByText("Confirm") || acc.clickByText("OK")
                }
                tapped
            }
            VoiceStepType.EMPTY_TRASH -> {
                val tapped = acc.clickByText("Empty trash") || acc.clickByText("Empty bin") || acc.clickByText("Empty")
                if (tapped) {
                    delay(500L)
                    acc.clickByText("Empty") || acc.clickByText("Delete") || acc.clickByText("Confirm")
                }
                tapped
            }
            VoiceStepType.DELETE_TARGET -> {
                val tapped = acc.clickByText("Delete") || acc.clickByText("Remove") ||
                    (step.target.isNotBlank() && acc.longPressByText(step.target))
                if (tapped) {
                    delay(500L)
                    acc.clickByText("Delete") || acc.clickByText("Delete chat") || acc.clickByText("OK")
                }
                tapped
            }
            else -> false
        }
    }

    private suspend fun runOptionalDecision(
        acc: VoxPilotAccessibilityService,
        decision: com.example.ai.ScreenStepDecision,
    ) {
        when (decision.action) {
            ScreenActionKind.CLICK -> acc.clickNode(decision.targetIndex)
            ScreenActionKind.LONG_PRESS -> acc.longPressNode(decision.targetIndex)
            ScreenActionKind.TYPE_TEXT -> acc.typeText(decision.targetIndex, decision.textToType)
            ScreenActionKind.SCROLL_DOWN -> acc.scrollDown()
            ScreenActionKind.SCROLL_UP -> acc.scrollUp()
            ScreenActionKind.BACK -> acc.pressBack()
            ScreenActionKind.HOME -> acc.pressHome()
            ScreenActionKind.OPEN_APP -> acc.openApp(decision.targetPackage)
            else -> Unit
        }
    }

    private suspend fun waitForPackage(targetPkg: String, timeoutMs: Long) {
        if (targetPkg.isBlank()) return
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            val cur = PilotBus.agentState.value.currentAppPackage
            if (cur.equals(targetPkg, ignoreCase = true)) return
            delay(250L)
        }
    }

    private suspend fun retryUntil(attempts: Int = 4, delayMs: Long = 500L, block: () -> Boolean): Boolean {
        repeat(attempts) {
            if (block()) return true
            delay(delayMs)
        }
        return false
    }

    private fun resumeListeningIfEnabled(settings: PilotSettings) {
        if (!paused && settings.continuousHiddenListening) {
            speechManager.setContinuousMode(true)
            speechManager.startListening()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureOverlay() {
        if (overlayView != null || !Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(28, 16, 22, 16)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 60f
                setColor(Color.parseColor("#E611161F"))
                setStroke(3, Color.parseColor("#FF2DD4BF"))
            }
        }
        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(20, 20).apply { rightMargin = 14 }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF2DD4BF"))
            }
        }
        val label = TextView(this).apply {
            text = "Listening…"
            textSize = 12f
            setTextColor(Color.parseColor("#FFF1F5F9"))
            maxLines = 1
        }
        overlayStatusText = label

        val stopBtn = TextView(this).apply {
            text = "✕"
            textSize = 14f
            setTextColor(Color.parseColor("#FFFB7185"))
            setPadding(20, 0, 6, 0)
            setOnClickListener { stopSelfClean() }
        }
        pill.addView(dot)
        pill.addView(label)
        pill.addView(stopBtn)
        pill.setOnClickListener {
            startService(Intent(this, VoiceAgentService::class.java).apply { action = ACTION_LISTEN_NOW })
        }

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 24
            y = 148
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        pill.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = ev.rawX
                    touchY = ev.rawY
                    false
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (ev.rawX - touchX).toInt()
                    params.y = initialY + (ev.rawY - touchY).toInt()
                    runCatching { wm.updateViewLayout(pill, params) }
                    true
                }
                else -> false
            }
        }

        runCatching {
            wm.addView(pill, params)
            val s = PilotBus.agentState.value
            pill.visibility = if (s.isAppInForeground || s.isSystemVoiceOpen) View.GONE else View.VISIBLE
            overlayView = pill
        }.onFailure { Log.w(TAG, "Overlay skipped", it) }
    }

    private fun refreshOverlayText() {
        val pill = overlayView
        val s = PilotBus.agentState.value
        pill?.visibility = if (s.isAppInForeground || s.isSystemVoiceOpen) View.GONE else View.VISIBLE
        val label = overlayStatusText ?: return
        label.text = when (s.phase) {
            AgentPhase.LISTENING -> if (s.lastTranscript.isNotBlank()) s.lastTranscript.take(20) else "Listening…"
            AgentPhase.THINKING -> "Planning…"
            AgentPhase.ACTING -> "Operating…"
            AgentPhase.WAITING_CONFIRM -> "Confirm?"
            AgentPhase.PAUSED -> "Paused"
            AgentPhase.DONE -> "Done ✓"
            AgentPhase.ERROR -> "Error"
            AgentPhase.IDLE -> "Hidden Pilot"
        }
    }

    private fun removeOverlay() {
        overlayView?.let { runCatching { windowManager?.removeView(it) } }
        overlayView = null
        overlayStatusText = null
    }

    private fun stopSelfClean() {
        queueJob?.cancel()
        clearConfirmationState()
        speechManager.setContinuousMode(false)
        speechManager.stopListening()
        removeOverlay()
        PilotBus.update {
            it.copy(isServiceRunning = false, isPaused = false, phase = AgentPhase.IDLE, pendingConfirmPrompt = null)
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, VoiceAgentService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseIntent = PendingIntent.getService(
            this, 2, Intent(this, VoiceAgentService::class.java).apply { action = ACTION_PAUSE_TOGGLE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val listenIntent = PendingIntent.getService(
            this, 3, Intent(this, VoiceAgentService::class.java).apply { action = ACTION_LISTEN_NOW },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(this, VoxPilotApplication.AGENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_voxpilot)
            .setContentTitle("VoxPilot Hidden Pilot")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openApp)

        if (pendingConfirmStep != null) {
            val confirmIntent = PendingIntent.getService(
                this, 4, Intent(this, VoiceAgentService::class.java).apply { action = ACTION_CONFIRM_PENDING },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val cancelIntent = PendingIntent.getService(
                this, 5, Intent(this, VoiceAgentService::class.java).apply { action = ACTION_CANCEL_PENDING },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Confirm", confirmIntent)
            builder.addAction(0, "Cancel", cancelIntent)
            builder.addAction(0, "Stop", stopIntent)
        } else {
            builder.addAction(0, "Listen", listenIntent)
            builder.addAction(0, if (paused) "Resume" else "Pause", pauseIntent)
            builder.addAction(0, "Stop", stopIntent)
        }
        return builder.build()
    }

    private fun startForegroundCompat(text: String) {
        val notif = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(this, NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(android.app.NotificationManager::class.java)
        manager?.notify(NOTIF_ID, buildNotification(text))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        removeOverlay()
        queueJob?.cancel()
        speechManager.release()
        scope.cancel()
        PilotBus.update { it.copy(isServiceRunning = false, isPaused = false, phase = AgentPhase.IDLE) }
    }
}
