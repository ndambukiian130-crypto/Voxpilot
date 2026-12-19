package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CommandPlan
import com.example.platform.SpeechSnapshot
import com.example.service.AgentPhase
import com.example.service.LiveAgentState
import com.example.ui.PlannerUiState
import com.example.ui.components.OrbVisualMode
import com.example.ui.components.PlanCard
import com.example.ui.components.StatusPill
import com.example.ui.components.VoiceOrb
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberGuide
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CoralContainer
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.GraphiteStroke
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SkyInfo
import com.example.ui.theme.TealContainer

private val QUICK_PROMPTS = listOf(
    "Open WhatsApp and search for Cynthia and send her hey",
    "Click okay, then go back to home, then open YouTube",
    "Go on Gallery, scroll down to recently deleted",
    "Delete the first two images",
    "Turn on flashlight",
    "Read screen",
    "Volume up",
)

@Composable
fun VoiceConsoleScreen(
    speechState: SpeechSnapshot,
    agentState: LiveAgentState,
    plannerState: PlannerUiState,
    typedCommand: String,
    spokenFeedbackEnabled: Boolean,
    hasMicPermission: Boolean,
    isAccessibilityEnabled: Boolean,
    onRequestMicPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onToggleHiddenPilot: () -> Unit,
    onStartGeminiMic: () -> Unit,
    onStartSystemVoice: () -> Unit,
    onMicOrbClick: () -> Unit,
    onTypedCommandChange: (String) -> Unit,
    onSubmitCommand: (String) -> Unit,
    onDismissSpeechError: () -> Unit,
    onToggleSpokenFeedback: () -> Unit,
    onExecutePlan: () -> Unit,
    onCancelPlan: () -> Unit,
    onClearPlan: () -> Unit,
    onToggleStep: (Int) -> Unit,
    onReadAloud: () -> Unit,
    onSaveRoutine: (CommandPlan) -> Unit,
    modifier: Modifier = Modifier,
) {
    val orbMode = when {
        speechState.isListening || agentState.phase == AgentPhase.LISTENING -> OrbVisualMode.LISTENING
        plannerState is PlannerUiState.Planning || agentState.phase == AgentPhase.THINKING || agentState.phase == AgentPhase.ACTING ->
            OrbVisualMode.PLANNING
        else -> OrbVisualMode.IDLE
    }
    val liveRms = if (speechState.isListening) speechState.rmsDb else agentState.rmsDb

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF0D1720),
                        ObsidianBg,
                        ObsidianBg,
                    )
                )
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(12.dp))

            // Brand header with live Accessibility Control badge & TTS toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    agentState.isServiceRunning -> EmeraldSuccess
                                    orbMode == OrbVisualMode.LISTENING -> ElectricTeal
                                    orbMode == OrbVisualMode.PLANNING -> AmberGuide
                                    else -> ElectricTeal.copy(alpha = 0.65f)
                                }
                            )
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isAccessibilityEnabled) EmeraldContainer else AmberContainer,
                        border = BorderStroke(
                            1.dp,
                            if (isAccessibilityEnabled) EmeraldSuccess.copy(alpha = 0.45f)
                            else AmberGuide.copy(alpha = 0.45f),
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable(onClick = onOpenAccessibilitySettings)
                            .testTag("accessibility_status_chip"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AccessibilityNew,
                                contentDescription = null,
                                tint = if (isAccessibilityEnabled) EmeraldSuccess else AmberGuide,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(
                                    if (isAccessibilityEnabled) R.string.pilot_accessibility_on
                                    else R.string.pilot_accessibility_off
                                ).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isAccessibilityEnabled) EmeraldSuccess else AmberGuide,
                            )
                        }
                    }

                    IconButton(
                        onClick = onToggleSpokenFeedback,
                        modifier = Modifier.testTag("toggle_tts_button"),
                    ) {
                        Icon(
                            imageVector = if (spokenFeedbackEnabled) {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            },
                            contentDescription = stringResource(R.string.voice_speak_toggle_desc),
                            tint = if (spokenFeedbackEnabled) ElectricTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (plannerState is PlannerUiState.Idle) 16.dp else 6.dp))

            // Central living acoustic orb
            VoiceOrb(
                mode = orbMode,
                rmsLevel = liveRms,
                onClick = {
                    if (!hasMicPermission && !speechState.isListening) {
                        onRequestMicPermission()
                    } else {
                        onMicOrbClick()
                    }
                },
            )

            // Status caption beneath the orb
            val statusLine = when {
                speechState.isRecordingAudioFallback -> speechState.partialText.ifBlank {
                    "Recording for Gemini… tap stop"
                }
                speechState.isListening -> speechState.partialText.ifBlank {
                    stringResource(R.string.voice_hint_listening)
                }
                agentState.phase == AgentPhase.WAITING_CONFIRM ->
                    agentState.pendingConfirmPrompt ?: "Say \"Confirm\" to continue"
                agentState.phase == AgentPhase.THINKING -> "Reading screen & planning…"
                agentState.phase == AgentPhase.ACTING -> "Operating phone…"
                agentState.isServiceRunning ->
                    if (agentState.lastTranscript.isNotBlank()) "Heard: \"${agentState.lastTranscript}\""
                    else "Hidden Pilot listening hands-free…"
                plannerState is PlannerUiState.Planning -> stringResource(R.string.voice_hint_planning)
                else -> stringResource(R.string.voice_hint_idle)
            }
            Text(
                text = statusLine,
                style = if (speechState.isListening && speechState.partialText.isNotBlank()) {
                    MaterialTheme.typography.titleLarge
                } else {
                    MaterialTheme.typography.titleMedium
                },
                color = when {
                    agentState.phase == AgentPhase.WAITING_CONFIRM -> AmberGuide
                    agentState.isServiceRunning && !speechState.isListening -> EmeraldSuccess
                    orbMode == OrbVisualMode.LISTENING -> ElectricTeal
                    orbMode == OrbVisualMode.PLANNING -> AmberGuide
                    else -> MaterialTheme.colorScheme.onSurface
                },
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Prominent Hidden Hands-Free Pilot + Reliable Mic Fallback Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onToggleHiddenPilot,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (agentState.isServiceRunning) CoralContainer else TealContainer,
                        contentColor = if (agentState.isServiceRunning) CoralAlert else ElectricTeal,
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (agentState.isServiceRunning) CoralAlert.copy(alpha = 0.5f)
                        else ElectricTeal.copy(alpha = 0.45f),
                    ),
                    modifier = Modifier
                        .weight(1.25f)
                        .height(48.dp)
                        .testTag("toggle_hidden_pilot_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (agentState.isServiceRunning) "Stop Pilot" else "Hidden Pilot",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                    )
                }

                OutlinedButton(
                    onClick = {
                        if (!hasMicPermission) onRequestMicPermission()
                        else if (speechState.isRecordingAudioFallback) onMicOrbClick()
                        else onStartGeminiMic()
                    },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (speechState.isRecordingAudioFallback) CoralAlert else GraphiteStroke,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("gemini_mic_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (speechState.isRecordingAudioFallback) CoralAlert else ElectricTeal,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (speechState.isRecordingAudioFallback) "Stop" else "Voice Clip",
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Microphone permission banner when missing
            AnimatedVisibility(
                visible = !hasMicPermission,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = GraphiteCard,
                    border = BorderStroke(1.dp, SkyInfo.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MicOff,
                                contentDescription = null,
                                tint = SkyInfo,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.voice_permission_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.voice_permission_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onRequestMicPermission,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricTeal,
                                    contentColor = ObsidianBg,
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("grant_mic_button"),
                            ) {
                                Text(stringResource(R.string.voice_permission_grant), fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(
                                onClick = onOpenAppSettings,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("open_mic_settings_button"),
                            ) {
                                Text(stringResource(R.string.voice_permission_settings))
                            }
                        }
                    }
                }
            }

            // Speech error card with instant one-tap recovery to Gemini Mic or System Voice
            AnimatedVisibility(visible = speechState.errorText != null) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = CoralContainer,
                    border = BorderStroke(1.dp, CoralAlert.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = CoralAlert,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = speechState.errorText.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = onDismissSpeechError) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.voice_dismiss),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onStartGeminiMic,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricTeal,
                                    contentColor = ObsidianBg,
                                ),
                                modifier = Modifier.height(48.dp),
                            ) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.voice_gemini_mic), fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = onStartSystemVoice,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, GraphiteStroke),
                                modifier = Modifier.height(48.dp),
                            ) {
                                Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.voice_system_mic))
                            }
                        }
                    }
                }
            }

            // Live Autonomous Screen Agent Feed
            AnimatedVisibility(visible = agentState.steps.isNotEmpty() || agentState.errorMessage != null) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = GraphiteCard,
                    border = BorderStroke(
                        1.dp,
                        when (agentState.phase) {
                            AgentPhase.ERROR -> CoralAlert.copy(alpha = 0.5f)
                            AgentPhase.WAITING_CONFIRM -> AmberGuide.copy(alpha = 0.6f)
                            AgentPhase.DONE -> EmeraldSuccess.copy(alpha = 0.5f)
                            else -> ElectricTeal.copy(alpha = 0.4f)
                        },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 14.dp)
                        .testTag("live_agent_feed"),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusPill(
                                text = agentState.phase.name.replace("_", " "),
                                bg = if (agentState.phase == AgentPhase.ERROR) CoralContainer else TealContainer,
                                fg = when (agentState.phase) {
                                    AgentPhase.ERROR -> CoralAlert
                                    AgentPhase.WAITING_CONFIRM -> AmberGuide
                                    AgentPhase.DONE -> EmeraldSuccess
                                    else -> ElectricTeal
                                },
                            )
                            TextButton(onClick = onClearPlan) {
                                Text("Clear")
                            }
                        }
                        if (agentState.activeGoal.isNotBlank()) {
                            Text(
                                text = "\"${agentState.activeGoal}\"",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        agentState.steps.takeLast(5).forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "${entry.stepNumber}.",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricTeal,
                                )
                                Text(
                                    text = entry.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        if (!agentState.errorMessage.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = agentState.errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = CoralAlert,
                            )
                        }
                    }
                }
            }

            // Active planner state card
            when (plannerState) {
                is PlannerUiState.Ready -> {
                    PlanCard(
                        plan = plannerState.plan,
                        completedSteps = plannerState.completedSteps,
                        executionResult = plannerState.executionResult,
                        onExecute = onExecutePlan,
                        onCancel = onCancelPlan,
                        onClear = onClearPlan,
                        onToggleStep = onToggleStep,
                        onReadAloud = onReadAloud,
                        onSaveRoutine = { onSaveRoutine(plannerState.plan) },
                    )
                }

                is PlannerUiState.Error -> {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = CoralContainer,
                        border = BorderStroke(1.dp, CoralAlert.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("planner_error_card"),
                    ) {
                        Column(modifier = Modifier.padding(18.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = CoralAlert,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = "Couldn't plan command",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = plannerState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { onSubmitCommand(plannerState.command) },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("retry_command_button"),
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.voice_retry_command))
                                }
                                TextButton(onClick = onClearPlan, modifier = Modifier.height(48.dp)) {
                                    Text(stringResource(R.string.voice_dismiss))
                                }
                            }
                        }
                    }
                }

                is PlannerUiState.Idle -> {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = ElectricTeal,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = stringResource(R.string.voice_quick_prompts_label).uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            QUICK_PROMPTS.forEachIndexed { idx, prompt ->
                                SuggestionChip(
                                    onClick = { onSubmitCommand(prompt) },
                                    label = {
                                        Text(
                                            text = prompt,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    },
                                    shape = RoundedCornerShape(50),
                                    colors = SuggestionChipDefaults.suggestionChipColors(
                                        containerColor = GraphiteCard,
                                        labelColor = MaterialTheme.colorScheme.onSurface,
                                    ),
                                    border = BorderStroke(1.dp, GraphiteStroke),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("quick_prompt_$idx"),
                                )
                            }
                        }
                    }
                }

                is PlannerUiState.Planning -> Unit
            }

            Spacer(modifier = Modifier.height(20.dp))
        }

        // Bottom command composer bar + System Voice icon
        Surface(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            shape = RoundedCornerShape(24.dp),
            color = GraphiteCard,
            border = BorderStroke(1.dp, GraphiteStroke),
            tonalElevation = 3.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onStartSystemVoice,
                    modifier = Modifier.testTag("system_voice_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = stringResource(R.string.voice_system_mic),
                        tint = ElectricTeal,
                        modifier = Modifier.size(20.dp),
                    )
                }

                OutlinedTextField(
                    value = typedCommand,
                    onValueChange = onTypedCommandChange,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.voice_type_placeholder),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (typedCommand.isNotBlank()) onSubmitCommand(typedCommand)
                        }
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("command_input_field"),
                )

                IconButton(
                    onClick = { onSubmitCommand(typedCommand) },
                    enabled = typedCommand.isNotBlank() && plannerState !is PlannerUiState.Planning,
                    modifier = Modifier.testTag("send_command_button"),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(
                                if (typedCommand.isNotBlank()) ElectricTeal else GraphiteElevated
                            ),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.voice_send_desc),
                            tint = if (typedCommand.isNotBlank()) ObsidianBg else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
