package com.example.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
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
import com.example.ai.ScreenActionKind
import com.example.ai.ScreenAgentPlanner
import com.example.data.SettingsStore
import com.example.model.PilotSettings
import com.example.platform.IntentExecutor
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

class VoiceAgentService : Service() {

    companion object {
        private const val TAG = "VoiceAgentService"
        private const val CHANNEL_ID = "voxpilot_agent_channel"
        private const val NOTIF_ID = 4102
        private const val MAX_AGENT_STEPS = 14

        const val ACTION_START = "com.example.action.AGENT_START"
        const val ACTION_STOP = "com.example.action.AGENT_STOP"
        const val ACTION_PAUSE_TOGGLE = "com.example.action.AGENT_PAUSE"
        const val ACTION_RUN_GOAL = "com.example.action.AGENT_RUN_GOAL"
        const val EXTRA_GOAL = "extra_goal"

        fun start(context: Context) {
            val intent = Intent(context, VoiceAgentService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun runGoal(context: Context, goal: String) {
            val intent = Intent(context, VoiceAgentService::class.java).apply {
                action = ACTION_RUN_GOAL
                putExtra(EXTRA_GOAL, goal)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.startService(
                Intent(context, VoiceAgentService::class.java).apply { action = ACTION_STOP }
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val planner = ScreenAgentPlanner()
    private lateinit var settingsStore: SettingsStore
    private lateinit var intentExecutor: IntentExecutor
    private lateinit var speechManager: VoiceSpeechManager

    private var agentJob: Job? = null
    private var paused = false
    private var pendingConfirmIndex: Int? = null
    private var pendingConfirmGoal: String? = null

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayStatusText: TextView? = null

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        intentExecutor = IntentExecutor(this)
        speechManager = VoiceSpeechManager(
            context = this,
            onFinalTranscript = { spoken -> handleVoiceUtterance(spoken) },
            onAudioClipCaptured = { bytes, mime -> handleAudioFallback(bytes, mime) },
        )
        createNotificationChannel()
        startForegroundCompat("Listening for voice commands…")

        scope.launch {
            speechManager.state.collect { s ->
                PilotBus.update {
                    it.copy(
                        rmsDb = s.rmsDb,
                        lastTranscript = if (s.partialText.isNotBlank()) s.partialText else it.lastTranscript,
                        phase = when {
                            paused -> AgentPhase.PAUSED
                            agentJob?.isActive == true && it.phase in listOf(AgentPhase.THINKING, AgentPhase.ACTING, AgentPhase.WAITING_CONFIRM) -> it.phase
                            s.isListening -> AgentPhase.LISTENING
                            else -> it.phase
                        }
                    )
                }
                refreshOverlayText()
            }
        }
        scope.launch {
            PilotBus.agentState.collect {
                refreshOverlayText()
            }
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
                if (paused) {
                    speechManager.setContinuousMode(false)
                    speechManager.stopListening()
                    PilotBus.update { it.copy(phase = AgentPhase.PAUSED) }
                    updateNotification("Pilot paused")
                } else {
                    speechManager.setContinuousMode(true)
                    speechManager.startListening()
                    PilotBus.update { it.copy(phase = AgentPhase.LISTENING) }
                    updateNotification("Listening hands-free…")
                }
                return START_STICKY
            }
            ACTION_RUN_GOAL -> {
                val goal = intent.getStringExtra(EXTRA_GOAL)?.trim().orEmpty()
                if (goal.isNotEmpty()) {
                    paused = false
                    PilotBus.update { it.copy(isServiceRunning = true) }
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
                        isAccessibilityConnected = VoxPilotAccessibilityService.isConnected(),
                        phase = AgentPhase.LISTENING,
                        errorMessage = null,
                    )
                }
                ensureOverlay()
                speechManager.setContinuousMode(true)
                speechManager.startListening()
                speechManager.speak("Pilot ready. Listening.")
                updateNotification("Listening hands-free…")
                return START_STICKY
            }
        }
    }

    private fun isSilenceSentinel(text: String): Boolean {
        val clean = text.trim().lowercase().removeSurrounding("\"").removeSurrounding("(", ")").removeSurrounding("[", "]").trim()
        return clean.isBlank() ||
            clean == "no speech detected" ||
            clean == "no speech" ||
            clean == "silence" ||
            clean == "inaudible" ||
            clean == "none" ||
            clean.startsWith("no audible speech") ||
            clean.startsWith("no clear speech")
    }

    private fun handleAudioFallback(bytes: ByteArray, mimeType: String) {
        scope.launch {
            try {
                PilotBus.update { it.copy(phase = AgentPhase.THINKING) }
                val text = planner.transcribeAudio(bytes, mimeType)
                if (!isSilenceSentinel(text)) {
                    PilotBus.update { it.copy(lastTranscript = text) }
                    handleVoiceUtterance(text)
                } else {
                    PilotBus.update { it.copy(phase = AgentPhase.LISTENING, lastTranscript = "") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio transcription failed", e)
                PilotBus.update { it.copy(errorMessage = e.localizedMessage, phase = AgentPhase.ERROR) }
            }
        }
    }

    private fun handleVoiceUtterance(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || paused) return
        val lower = text.lowercase()
        PilotBus.update { it.copy(lastTranscript = text) }

        val acc = VoxPilotAccessibilityService.instance

        // Instant zero-latency spoken control commands
        when {
            lower == "stop" || lower == "stop pilot" || lower == "exit pilot" -> {
                speechManager.speak("Stopping pilot.")
                stopSelfClean()
                return
            }
            lower == "pause" -> {
                paused = true
                speechManager.setContinuousMode(false)
                speechManager.stopListening()
                PilotBus.update { it.copy(phase = AgentPhase.PAUSED) }
                speechManager.speak("Paused.")
                return
            }
            lower == "cancel" || lower == "never mind" -> {
                agentJob?.cancel()
                pendingConfirmIndex = null
                pendingConfirmGoal = null
                PilotBus.update { it.copy(pendingConfirmPrompt = null, phase = AgentPhase.LISTENING) }
                speechManager.speak("Cancelled.")
                return
            }
            (lower.contains("confirm") || lower == "yes" || lower == "do it" || lower == "execute now") &&
                pendingConfirmIndex != null -> {
                val idx = pendingConfirmIndex!!
                val goal = pendingConfirmGoal.orEmpty()
                pendingConfirmIndex = null
                pendingConfirmGoal = null
                PilotBus.update { it.copy(pendingConfirmPrompt = null, phase = AgentPhase.ACTING) }
                if (acc != null) {
                    val ok = acc.clickNode(idx)
                    PilotBus.appendStep("CONFIRM_CLICK", if (ok) "Confirmed and tapped destructive action." else "Could not tap confirm button.")
                    speechManager.speak(if (ok) "Done." else "Could not tap button.")
                    if (goal.isNotBlank() && ok) {
                        scope.launch {
                            delay(900L)
                            PilotBus.update { it.copy(phase = AgentPhase.DONE) }
                        }
                    }
                }
                return
            }
            lower == "back" || lower == "go back" -> {
                if (acc?.pressBack() == true) {
                    PilotBus.appendStep("BACK", "Pressed Back")
                    speechManager.speak("Back.")
                }
                return
            }
            lower == "home" || lower == "go home" || lower.contains("home menu") || lower.contains("home screen") -> {
                if (acc?.pressHome() == true) {
                    PilotBus.appendStep("HOME", "Went Home")
                    speechManager.speak("Home.")
                }
                return
            }
            lower.contains("scroll down") -> {
                if (acc?.scrollDown() == true) {
                    PilotBus.appendStep("SCROLL_DOWN", "Scrolled down")
                }
                return
            }
            lower.contains("scroll up") -> {
                if (acc?.scrollUp() == true) {
                    PilotBus.appendStep("SCROLL_UP", "Scrolled up")
                }
                return
            }
            lower.startsWith("click ") || lower.startsWith("tap ") || lower.startsWith("press ") -> {
                val target = text.substringAfter(" ").trim()
                if (acc != null && acc.clickByText(target)) {
                    PilotBus.appendStep("CLICK", "Tapped \"$target\"")
                    speechManager.speak("Clicked $target.")
                    return
                }
            }
            lower == "execute now" || lower == "click now" -> {
                if (acc != null && (acc.clickByText("Execute now") || acc.clickByText("Open app"))) {
                    PilotBus.appendStep("CLICK", "Tapped Execute now")
                    speechManager.speak("Executing.")
                    return
                }
            }
        }

        // Complex natural language goal -> Gemini Screen Agent Loop
        launchGoal(text)
    }

    private fun launchGoal(goal: String) {
        val acc = VoxPilotAccessibilityService.instance
        if (acc == null) {
            val msg = "Enable VoxPilot in Android Accessibility Settings to operate other apps."
            PilotBus.update { it.copy(errorMessage = msg, phase = AgentPhase.ERROR) }
            speechManager.speak("Please enable VoxPilot in Accessibility Settings first.")
            return
        }

        agentJob?.cancel()
        pendingConfirmIndex = null
        pendingConfirmGoal = null
        PilotBus.clearSteps()
        PilotBus.update {
            it.copy(
                activeGoal = goal,
                phase = AgentPhase.THINKING,
                errorMessage = null,
            )
        }
        updateNotification("Operating: $goal")

        agentJob = scope.launch {
            val history = mutableListOf<String>()
            val currentSettings: PilotSettings = settingsStore.settings.first()
            try {
                for (step in 1..MAX_AGENT_STEPS) {
                    if (paused) break
                    val capture = acc.captureScreen()
                    PilotBus.update {
                        it.copy(
                            phase = AgentPhase.THINKING,
                            currentAppPackage = capture.packageName,
                        )
                    }

                    val decision = planner.nextAction(
                        goal = goal,
                        currentPackage = capture.packageName,
                        screenElementsText = capture.compactText,
                        historySteps = history,
                        preferredWhatsApp = currentSettings.preferredWhatsApp,
                        requireDestructiveConfirm = currentSettings.confirmBeforeExecuting,
                    )

                    val stepNote = "${decision.action.name}: ${decision.reason.ifBlank { decision.spokenMessage }}"
                    history.add(stepNote)
                    PilotBus.appendStep(decision.action.name, decision.reason.ifBlank { decision.spokenMessage })

                    if (decision.spokenMessage.isNotBlank() && currentSettings.spokenFeedbackEnabled) {
                        PilotBus.update { it.copy(lastSpoken = decision.spokenMessage) }
                        if (decision.action in listOf(ScreenActionKind.DONE, ScreenActionKind.FAIL, ScreenActionKind.ASK_CONFIRM)) {
                            speechManager.speak(decision.spokenMessage)
                        }
                    }

                    PilotBus.update { it.copy(phase = AgentPhase.ACTING) }
                    when (decision.action) {
                        ScreenActionKind.OPEN_APP -> {
                            val pkg = intentExecutor.resolvePackageForName(
                                decision.targetPackage,
                                currentSettings.preferredWhatsApp,
                            )
                            val ok = acc.openApp(pkg)
                            if (!ok) {
                                PilotBus.update {
                                    it.copy(phase = AgentPhase.ERROR, errorMessage = "App not installed: $pkg")
                                }
                                speechManager.speak("That app is not installed.")
                                return@launch
                            }
                            delay(1300L)
                        }
                        ScreenActionKind.CLICK -> {
                            acc.clickNode(decision.targetIndex)
                            delay(950L)
                        }
                        ScreenActionKind.LONG_PRESS -> {
                            acc.longPressNode(decision.targetIndex)
                            delay(900L)
                        }
                        ScreenActionKind.TYPE_TEXT -> {
                            acc.typeText(decision.targetIndex, decision.textToType)
                            delay(850L)
                        }
                        ScreenActionKind.SCROLL_DOWN -> {
                            acc.scrollDown()
                            delay(850L)
                        }
                        ScreenActionKind.SCROLL_UP -> {
                            acc.scrollUp()
                            delay(850L)
                        }
                        ScreenActionKind.BACK -> {
                            acc.pressBack()
                            delay(700L)
                        }
                        ScreenActionKind.HOME -> {
                            acc.pressHome()
                            delay(700L)
                        }
                        ScreenActionKind.WAIT -> {
                            delay(1200L)
                        }
                        ScreenActionKind.ASK_CONFIRM -> {
                            pendingConfirmIndex = decision.targetIndex
                            pendingConfirmGoal = goal
                            PilotBus.update {
                                it.copy(
                                    phase = AgentPhase.WAITING_CONFIRM,
                                    pendingConfirmPrompt = decision.spokenMessage.ifBlank { "Say \"Confirm\" to complete this action." }
                                )
                            }
                            updateNotification("Waiting for voice confirm…")
                            speechManager.setContinuousMode(true)
                            speechManager.startListening()
                            return@launch
                        }
                        ScreenActionKind.DONE -> {
                            PilotBus.update { it.copy(phase = AgentPhase.DONE) }
                            updateNotification("Done: $goal")
                            return@launch
                        }
                        ScreenActionKind.FAIL -> {
                            PilotBus.update {
                                it.copy(
                                    phase = AgentPhase.ERROR,
                                    errorMessage = decision.spokenMessage.ifBlank { decision.reason }
                                )
                            }
                            updateNotification("Stopped: ${decision.reason}")
                            return@launch
                        }
                    }
                }
                PilotBus.update {
                    it.copy(phase = AgentPhase.ERROR, errorMessage = "Reached step limit before finishing.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent loop error", e)
                PilotBus.update {
                    it.copy(
                        phase = AgentPhase.ERROR,
                        errorMessage = e.localizedMessage ?: "Agent encountered an error."
                    )
                }
                speechManager.speak("Something went wrong. Stopping.")
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureOverlay() {
        if (overlayView != null) return
        if (!Settings.canDrawOverlays(this)) return

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(30, 18, 24, 18)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 60f
                setColor(Color.parseColor("#E611161F"))
                setStroke(3, Color.parseColor("#FF2DD4BF"))
            }
        }

        val dot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(22, 22).apply { rightMargin = 16 }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF2DD4BF"))
            }
        }

        val label = TextView(this).apply {
            text = "VoxPilot Listening"
            textSize = 12f
            setTextColor(Color.parseColor("#FFF1F5F9"))
            maxLines = 1
        }
        overlayStatusText = label

        val stopBtn = TextView(this).apply {
            text = "✕"
            textSize = 14f
            setTextColor(Color.parseColor("#FFFB7185"))
            setPadding(24, 0, 8, 0)
            setOnClickListener { stopSelfClean() }
        }

        pill.addView(dot)
        pill.addView(label)
        pill.addView(stopBtn)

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
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 24
            y = 148
        }

        // Draggable pill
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
        }.onFailure {
            Log.w(TAG, "Unable to show overlay pill", it)
        }
    }

    private fun refreshOverlayText() {
        val pill = overlayView
        val s = PilotBus.agentState.value
        pill?.visibility = if (s.isAppInForeground || s.isSystemVoiceOpen) View.GONE else View.VISIBLE
        val label = overlayStatusText ?: return
        label.text = when (s.phase) {
            AgentPhase.LISTENING -> if (s.lastTranscript.isNotBlank()) s.lastTranscript.take(22) else "Listening…"
            AgentPhase.THINKING -> "Planning step…"
            AgentPhase.ACTING -> "Operating phone…"
            AgentPhase.WAITING_CONFIRM -> "Say 'Confirm'"
            AgentPhase.PAUSED -> "Paused"
            AgentPhase.DONE -> "Done ✓"
            AgentPhase.ERROR -> "Error"
            AgentPhase.IDLE -> "VoxPilot"
        }
    }

    private fun removeOverlay() {
        val view = overlayView
        if (view != null) {
            runCatching { windowManager?.removeView(view) }
            overlayView = null
            overlayStatusText = null
        }
    }

    private fun stopSelfClean() {
        agentJob?.cancel()
        speechManager.setContinuousMode(false)
        speechManager.stopListening()
        removeOverlay()
        PilotBus.update {
            it.copy(
                isServiceRunning = false,
                phase = AgentPhase.IDLE,
                pendingConfirmPrompt = null,
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "VoxPilot Background Voice Agent",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps VoxPilot listening hands-free over other apps"
            }
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VoiceAgentService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val pauseIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, VoiceAgentService::class.java).apply { action = ACTION_PAUSE_TOGGLE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_voxpilot)
            .setContentTitle("VoxPilot Active")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openApp)
            .addAction(0, if (paused) "Resume" else "Pause", pauseIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun startForegroundCompat(text: String) {
        val notif = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIF_ID, buildNotification(text))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
        removeOverlay()
        agentJob?.cancel()
        speechManager.release()
        scope.cancel()
        PilotBus.update { it.copy(isServiceRunning = false, phase = AgentPhase.IDLE) }
    }
}
