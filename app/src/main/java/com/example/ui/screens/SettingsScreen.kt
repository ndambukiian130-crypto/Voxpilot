package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.DetectedApp
import com.example.model.PilotSettings
import com.example.model.PreferredWhatsApp
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberGuide
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.EmeraldContainer
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.GraphiteStroke
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SkyInfo
import com.example.ui.theme.TealContainer
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: PilotSettings,
    detectedApps: List<DetectedApp>,
    hasMicPermission: Boolean,
    hasNotificationPermission: Boolean,
    isAccessibilityEnabled: Boolean,
    isOverlayAllowed: Boolean,
    onRequestMicPermission: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onToggleSpokenFeedback: (Boolean) -> Unit,
    onSpeechRateChange: (Float) -> Unit,
    onToggleConfirmBefore: (Boolean) -> Unit,
    onToggleAutoLaunchSafe: (Boolean) -> Unit,
    onSelectPreferredWhatsApp: (PreferredWhatsApp) -> Unit,
    onToggleContinuousHidden: (Boolean) -> Unit = {},
    onSaveOptionalApiKey: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var apiKeyDraft by remember(settings.optionalApiKey) { mutableStateOf(settings.optionalApiKey) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Column {
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.settings_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // System Permissions
            item {
                SectionLabel(stringResource(R.string.settings_section_permissions))
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = GraphiteCard,
                    border = BorderStroke(1.dp, GraphiteStroke),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        PermissionItem(
                            title = stringResource(R.string.settings_perm_accessibility),
                            desc = stringResource(R.string.settings_perm_accessibility_desc),
                            active = isAccessibilityEnabled,
                            badge = if (isAccessibilityEnabled) "On" else "Enable",
                            onClick = onOpenAccessibilitySettings,
                            tag = "perm_accessibility_button",
                        )
                        HorizontalDivider(color = GraphiteElevated, modifier = Modifier.padding(vertical = 8.dp))
                        PermissionItem(
                            title = stringResource(R.string.settings_perm_overlay),
                            desc = stringResource(R.string.settings_perm_overlay_desc),
                            active = isOverlayAllowed,
                            badge = if (isOverlayAllowed) "On" else "Allow",
                            onClick = onOpenOverlaySettings,
                            tag = "perm_overlay_button",
                        )
                        HorizontalDivider(color = GraphiteElevated, modifier = Modifier.padding(vertical = 8.dp))
                        PermissionItem(
                            title = stringResource(R.string.settings_perm_mic),
                            desc = stringResource(R.string.settings_perm_mic_desc),
                            active = hasMicPermission,
                            badge = if (hasMicPermission) "On" else "Grant",
                            onClick = onRequestMicPermission,
                            tag = "perm_mic_button",
                        )
                        HorizontalDivider(color = GraphiteElevated, modifier = Modifier.padding(vertical = 8.dp))
                        PermissionItem(
                            title = stringResource(R.string.settings_perm_notifications),
                            desc = stringResource(R.string.settings_perm_notifications_desc),
                            active = hasNotificationPermission,
                            badge = if (hasNotificationPermission) "On" else "Allow",
                            onClick = onRequestNotificationPermission,
                            tag = "perm_notification_button",
                        )
                    }
                }
            }

            // Voice & Speech
            item {
                SectionLabel(stringResource(R.string.settings_section_voice))
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = GraphiteCard,
                    border = BorderStroke(1.dp, GraphiteStroke),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        SettingSwitchRow(
                            title = stringResource(R.string.settings_tts_title),
                            description = stringResource(R.string.settings_tts_desc),
                            checked = settings.spokenFeedbackEnabled,
                            onCheckedChange = onToggleSpokenFeedback,
                            testTag = "setting_tts_switch",
                        )
                        HorizontalDivider(
                            color = GraphiteElevated,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                    contentDescription = null,
                                    tint = ElectricTeal,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_tts_rate_title),
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                            Text(
                                text = "${((settings.ttsSpeechRate * 10).roundToInt() / 10f)}x",
                                style = MaterialTheme.typography.labelMedium,
                                color = ElectricTeal,
                            )
                        }
                        Slider(
                            value = settings.ttsSpeechRate,
                            onValueChange = onSpeechRateChange,
                            valueRange = 0.7f..1.6f,
                            enabled = settings.spokenFeedbackEnabled,
                            colors = SliderDefaults.colors(
                                thumbColor = ElectricTeal,
                                activeTrackColor = ElectricTeal,
                                inactiveTrackColor = GraphiteStroke,
                            ),
                            modifier = Modifier.testTag("setting_tts_rate_slider"),
                        )
                    }
                }
            }

            // Execution & Safety
            item {
                SectionLabel(stringResource(R.string.settings_section_safety))
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = GraphiteCard,
                    border = BorderStroke(1.dp, GraphiteStroke),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        SettingSwitchRow(
                            title = stringResource(R.string.settings_confirm_title),
                            description = stringResource(R.string.settings_confirm_desc),
                            checked = settings.confirmBeforeExecuting,
                            onCheckedChange = onToggleConfirmBefore,
                            testTag = "setting_confirm_switch",
                        )
                        HorizontalDivider(
                            color = GraphiteElevated,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.settings_auto_safe_title),
                            description = stringResource(R.string.settings_auto_safe_desc),
                            checked = settings.autoLaunchSafeIntents,
                            onCheckedChange = onToggleAutoLaunchSafe,
                            testTag = "setting_auto_safe_switch",
                        )
                        HorizontalDivider(
                            color = GraphiteElevated,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                        SettingSwitchRow(
                            title = stringResource(R.string.settings_continuous_hidden_title),
                            description = stringResource(R.string.settings_continuous_hidden_desc),
                            checked = settings.continuousHiddenListening,
                            onCheckedChange = onToggleContinuousHidden,
                            testTag = "setting_continuous_hidden_switch",
                        )
                    }
                }
            }

            // Optional BYO Free-Tier AI API Key (Zero Firebase)
            item {
                SectionLabel(stringResource(R.string.settings_section_optional_ai))
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = GraphiteCard,
                    border = BorderStroke(1.dp, GraphiteStroke),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = ElectricTeal,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_optional_ai_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.settings_optional_ai_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        OutlinedTextField(
                            value = apiKeyDraft,
                            onValueChange = { apiKeyDraft = it },
                            label = { Text(stringResource(R.string.settings_optional_ai_hint)) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("optional_api_key_input"),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onSaveOptionalApiKey(apiKeyDraft.trim()) },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricTeal,
                                    contentColor = ObsidianBg,
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("save_api_key_button"),
                            ) {
                                Text(stringResource(R.string.routines_save))
                            }
                            if (settings.optionalApiKey.isNotBlank() || apiKeyDraft.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        apiKeyDraft = ""
                                        onSaveOptionalApiKey("")
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("clear_api_key_button"),
                                ) {
                                    Text(stringResource(R.string.history_clear_all))
                                }
                            }
                        }
                    }
                }
            }

            // Preferred WhatsApp
            item {
                SectionLabel(stringResource(R.string.settings_section_apps))
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = GraphiteCard,
                    border = BorderStroke(1.dp, GraphiteStroke),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PreferredWhatsApp.entries.forEach { option ->
                            val selected = settings.preferredWhatsApp == option
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectPreferredWhatsApp(option) },
                                label = {
                                    Text(
                                        text = if (option == PreferredWhatsApp.STANDARD) {
                                            stringResource(R.string.settings_wa_standard)
                                        } else {
                                            stringResource(R.string.settings_wa_business)
                                        }
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = TealContainer,
                                    selectedLabelColor = ElectricTeal,
                                    containerColor = GraphiteElevated,
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) ElectricTeal.copy(alpha = 0.6f) else GraphiteStroke,
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("preferred_wa_${option.name.lowercase()}"),
                            )
                        }
                    }
                }
            }

            // Detected Target Apps
            item {
                SectionLabel(stringResource(R.string.settings_section_apps_status))
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = GraphiteCard,
                    border = BorderStroke(1.dp, GraphiteStroke),
                ) {
                    Column(modifier = Modifier.padding(vertical = 6.dp)) {
                        val sorted = detectedApps.sortedByDescending { it.isInstalled }
                        sorted.take(10).forEachIndexed { index, app ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = if (app.isInstalled) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (app.isInstalled) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column {
                                        Text(
                                            text = app.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                        )
                                        Text(
                                            text = app.category,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                StatusPill(
                                    text = stringResource(
                                        if (app.isInstalled) R.string.settings_installed
                                        else R.string.settings_not_installed
                                    ),
                                    bg = if (app.isInstalled) EmeraldContainer else GraphiteElevated,
                                    fg = if (app.isInstalled) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (index < minOf(sorted.size, 10) - 1) {
                                HorizontalDivider(
                                    color = GraphiteElevated,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Compliance & transparency card
            item {
                SectionLabel(stringResource(R.string.settings_section_about))
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = GraphiteCard,
                    border = BorderStroke(1.dp, SkyInfo.copy(alpha = 0.3f)),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = SkyInfo,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_mode_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.settings_mode_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.settings_about_version),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionItem(
    title: String,
    desc: String,
    active: Boolean,
    badge: String,
    onClick: () -> Unit,
    tag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (active) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (active) EmeraldSuccess else AmberGuide,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(text = desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(
            onClick = onClick,
            modifier = Modifier
                .height(48.dp)
                .testTag(tag),
        ) {
            StatusPill(
                text = badge,
                bg = if (active) EmeraldContainer else AmberContainer,
                fg = if (active) EmeraldSuccess else AmberGuide,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = ObsidianBg,
                checkedTrackColor = ElectricTeal,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = GraphiteElevated,
            ),
            modifier = Modifier.testTag(testTag),
        )
    }
}
