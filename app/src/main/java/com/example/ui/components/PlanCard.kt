package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.CommandPlan
import com.example.model.ExecutionMode
import com.example.model.ExecutionResult
import com.example.model.RiskLevel
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberGuide
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.CoralContainer
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.GraphiteStroke
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SkyContainer
import com.example.ui.theme.SkyInfo
import com.example.ui.theme.TealContainer

@Composable
fun PlanCard(
    plan: CommandPlan,
    completedSteps: Set<Int>,
    executionResult: ExecutionResult?,
    onExecute: () -> Unit,
    onCancel: () -> Unit,
    onClear: () -> Unit,
    onToggleStep: (Int) -> Unit,
    onReadAloud: () -> Unit,
    onSaveRoutine: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isGuided = plan.executionMode == ExecutionMode.GUIDED
    val isDestructiveGuide = plan.riskLevel == RiskLevel.DESTRUCTIVE_GUIDANCE
    val accentBorder = when {
        executionResult is ExecutionResult.Executed -> EmeraldSuccess.copy(alpha = 0.5f)
        executionResult is ExecutionResult.GuidedLaunched -> AmberGuide.copy(alpha = 0.55f)
        executionResult is ExecutionResult.Failed || executionResult is ExecutionResult.AppNotInstalled ->
            CoralAlert.copy(alpha = 0.55f)
        isDestructiveGuide -> AmberGuide.copy(alpha = 0.45f)
        else -> ElectricTeal.copy(alpha = 0.35f)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("active_plan_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, accentBorder),
        tonalElevation = 2.dp,
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            // Top badges row + voice playback & bookmark
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    val (modeLabel, modeBg, modeFg) = when (plan.executionMode) {
                        ExecutionMode.DIRECT -> Triple(
                            stringResource(R.string.voice_direct_badge),
                            TealContainer,
                            ElectricTeal,
                        )
                        ExecutionMode.GUIDED -> Triple(
                            stringResource(R.string.voice_guided_badge),
                            AmberContainer,
                            AmberGuide,
                        )
                        ExecutionMode.REPLY -> Triple(
                            "Reply",
                            SkyContainer,
                            SkyInfo,
                        )
                    }
                    StatusPill(text = modeLabel, bg = modeBg, fg = modeFg)

                    if (plan.riskLevel == RiskLevel.SENSITIVE) {
                        StatusPill(
                            text = stringResource(R.string.voice_sensitive_badge),
                            bg = AmberContainer,
                            fg = AmberGuide,
                        )
                    } else if (isDestructiveGuide) {
                        StatusPill(
                            text = "Manual delete",
                            bg = CoralContainer,
                            fg = CoralAlert,
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onReadAloud,
                        modifier = Modifier.testTag("read_plan_aloud_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = stringResource(R.string.voice_btn_read_aloud),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onSaveRoutine,
                        modifier = Modifier.testTag("save_plan_routine_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = stringResource(R.string.voice_btn_save_routine),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = plan.title,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = plan.summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Target metadata row
            if (plan.targetAppName.isNotBlank() || plan.recipient.isNotBlank() || plan.phoneNumber.isNotBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (plan.targetAppName.isNotBlank()) {
                        MetaTag(label = plan.targetAppName)
                    }
                    if (plan.recipient.isNotBlank()) {
                        MetaTag(label = "To: ${plan.recipient}")
                    } else if (plan.phoneNumber.isNotBlank()) {
                        MetaTag(label = plan.phoneNumber)
                    }
                }
            }

            // Execution status banner
            if (executionResult != null) {
                Spacer(modifier = Modifier.height(14.dp))
                ExecutionBanner(result = executionResult)
            }

            // Interactive manual follow-up steps checklist
            if (plan.manualSteps.isNotEmpty()) {
                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.voice_checklist_title).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGuide,
                    )
                    Text(
                        text = "${completedSteps.size}/${plan.manualSteps.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    plan.manualSteps.forEachIndexed { index, stepText ->
                        val isDone = index in completedSteps
                        StepChecklistRow(
                            stepNumber = index + 1,
                            text = stepText,
                            checked = isDone,
                            onClick = { onToggleStep(index) },
                        )
                    }
                }
            }

            // Honest compliance note for guided third-party actions
            val noteText = plan.complianceHint.ifBlank {
                if (isDestructiveGuide || isGuided && plan.manualSteps.isNotEmpty()) {
                    stringResource(R.string.voice_compliance_note)
                } else ""
            }
            if (noteText.isNotBlank()) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, GraphiteStroke),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = SkyInfo,
                            modifier = Modifier
                                .padding(top = 1.dp)
                                .size(16.dp),
                        )
                        Text(
                            text = noteText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Primary action buttons
            if (plan.executionMode != ExecutionMode.REPLY) {
                if (executionResult == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cancel_plan_button"),
                            border = BorderStroke(1.dp, GraphiteStroke),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.voice_btn_cancel))
                        }
                        Button(
                            onClick = onExecute,
                            modifier = Modifier
                                .weight(1.6f)
                                .height(48.dp)
                                .testTag("execute_plan_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isGuided) AmberGuide else ElectricTeal,
                                contentColor = ObsidianBg,
                            ),
                        ) {
                            Icon(
                                imageVector = if (isGuided) Icons.AutoMirrored.Rounded.OpenInNew else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    if (isGuided) R.string.voice_btn_launch_and_guide
                                    else R.string.voice_btn_execute
                                ),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onExecute,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("repeat_plan_button"),
                            border = BorderStroke(1.dp, GraphiteStroke),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(stringResource(R.string.voice_btn_repeat))
                        }
                        Button(
                            onClick = onClear,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("new_command_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(stringResource(R.string.voice_clear_plan))
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onClear,
                        modifier = Modifier.testTag("dismiss_reply_button"),
                    ) {
                        Text(stringResource(R.string.voice_clear_plan))
                    }
                }
            }
        }
    }
}

@Composable
private fun StepChecklistRow(
    stepNumber: Int,
    text: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (checked) EmeraldContainer.copy(alpha = 0.7f) else GraphiteElevated,
        label = "step_bg",
    )
    val badgeBg by animateColorAsState(
        targetValue = if (checked) EmeraldSuccess else MaterialTheme.colorScheme.surfaceContainer,
        label = "step_badge_bg",
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(
            1.dp,
            if (checked) EmeraldSuccess.copy(alpha = 0.4f) else GraphiteStroke,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .testTag("guided_step_$stepNumber"),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
            ) {
                if (checked) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = ObsidianBg,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Text(
                        text = stepNumber.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = if (checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (checked) TextDecoration.LineThrough else TextDecoration.None,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ExecutionBanner(result: ExecutionResult) {
    val (bg, fg, icon, message) = when (result) {
        is ExecutionResult.Executed -> Quad(EmeraldContainer, EmeraldSuccess, Icons.Rounded.CheckCircle, result.message)
        is ExecutionResult.GuidedLaunched -> Quad(AmberContainer, AmberGuide, Icons.AutoMirrored.Rounded.OpenInNew, result.message)
        is ExecutionResult.AppNotInstalled -> Quad(CoralContainer, CoralAlert, Icons.Rounded.WarningAmber, result.message)
        is ExecutionResult.Failed -> Quad(CoralContainer, CoralAlert, Icons.Rounded.WarningAmber, result.message)
        is ExecutionResult.ReplyOnly -> Quad(SkyContainer, SkyInfo, Icons.Rounded.Info, result.message)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
fun StatusPill(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = fg,
        )
    }
}

@Composable
private fun MetaTag(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(GraphiteElevated)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
