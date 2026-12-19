package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VoiceRoutine
import com.example.ui.components.StatusPill
import com.example.ui.theme.AmberContainer
import com.example.ui.theme.AmberGuide
import com.example.ui.theme.ElectricTeal
import com.example.ui.theme.GraphiteCard
import com.example.ui.theme.GraphiteElevated
import com.example.ui.theme.GraphiteStroke
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TealContainer

private val ROUTINE_CATEGORIES = listOf("All", "Messaging", "Clock", "System", "Apps")

@Composable
fun RoutinesScreen(
    routines: List<VoiceRoutine>,
    onRunRoutine: (VoiceRoutine) -> Unit,
    onSaveRoutine: (VoiceRoutine) -> Unit,
    onTogglePin: (VoiceRoutine) -> Unit,
    onDeleteRoutine: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedCategory by remember { mutableStateOf("All") }
    var editingRoutine by remember { mutableStateOf<VoiceRoutine?>(null) }
    var showDialog by remember { mutableStateOf(false) }

    val filtered = remember(routines, selectedCategory) {
        if (selectedCategory == "All") routines
        else routines.filter { it.category.equals(selectedCategory, ignoreCase = true) }
    }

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
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                // Hero banner using generated acoustic wave art
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp)
                        .clip(MaterialTheme.shapes.large),
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_acoustic_banner_1797648674345),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        ObsidianBg.copy(alpha = 0.88f),
                                        ObsidianBg.copy(alpha = 0.45f),
                                        Color.Transparent,
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(20.dp),
                    ) {
                        StatusPill(
                            text = "${routines.size} SAVED",
                            bg = TealContainer.copy(alpha = 0.9f),
                            fg = ElectricTeal,
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.routines_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = stringResource(R.string.routines_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ROUTINE_CATEGORIES.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = TealContainer,
                                selectedLabelColor = ElectricTeal,
                                containerColor = GraphiteCard,
                            ),
                            border = BorderStroke(
                                1.dp,
                                if (selectedCategory == cat) ElectricTeal.copy(alpha = 0.5f) else GraphiteStroke,
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("routine_filter_$cat"),
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyStateCard(
                        icon = {
                            Icon(
                                imageVector = Icons.Outlined.BookmarkBorder,
                                contentDescription = null,
                                tint = ElectricTeal,
                                modifier = Modifier.size(32.dp),
                            )
                        },
                        title = stringResource(R.string.routines_empty_title),
                        body = stringResource(R.string.routines_empty_body),
                    )
                }
            } else {
                items(filtered, key = { it.id }) { routine ->
                    RoutineCard(
                        routine = routine,
                        onRun = { onRunRoutine(routine) },
                        onPin = { onTogglePin(routine) },
                        onEdit = {
                            editingRoutine = routine
                            showDialog = true
                        },
                        onDelete = { onDeleteRoutine(routine.id) },
                    )
                }
            }
        }

        FloatingActionButton(
            onClick = {
                editingRoutine = null
                showDialog = true
            },
            containerColor = ElectricTeal,
            contentColor = ObsidianBg,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 18.dp)
                .testTag("add_routine_fab"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = stringResource(R.string.routines_add),
            )
        }
    }

    if (showDialog) {
        RoutineEditorDialog(
            existing = editingRoutine,
            onDismiss = { showDialog = false },
            onConfirm = { updated ->
                onSaveRoutine(updated)
                showDialog = false
            },
        )
    }
}

@Composable
private fun RoutineCard(
    routine: VoiceRoutine,
    onRun: () -> Unit,
    onPin: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = GraphiteCard,
        border = BorderStroke(
            1.dp,
            if (routine.isPinned) ElectricTeal.copy(alpha = 0.35f) else GraphiteStroke,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("routine_card_${routine.id}"),
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StatusPill(
                        text = routine.category,
                        bg = if (routine.category == "Messaging") AmberContainer else GraphiteElevated,
                        fg = if (routine.category == "Messaging") AmberGuide else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (routine.useCount > 0) {
                        Text(
                            text = "${routine.useCount}x",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(
                    onClick = onPin,
                    modifier = Modifier.testTag("pin_routine_${routine.id}"),
                ) {
                    Icon(
                        imageVector = if (routine.isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                        contentDescription = stringResource(R.string.routines_pin_desc),
                        tint = if (routine.isPinned) ElectricTeal else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Text(
                text = routine.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(end = 12.dp),
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "\"${routine.phrase}\"",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp),
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Button(
                    onClick = onRun,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TealContainer,
                        contentColor = ElectricTeal,
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("run_routine_${routine.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.routines_run_desc),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Run", fontWeight = FontWeight.SemiBold)
                }

                Row {
                    IconButton(onClick = onEdit) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.routines_edit_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.routines_delete_desc),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutineEditorDialog(
    existing: VoiceRoutine?,
    onDismiss: () -> Unit,
    onConfirm: (VoiceRoutine) -> Unit,
) {
    var title by remember { mutableStateOf(existing?.title.orEmpty()) }
    var phrase by remember { mutableStateOf(existing?.phrase.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category ?: "Messaging") }
    val categories = listOf("Messaging", "Clock", "System", "Apps")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GraphiteCard,
        title = {
            Text(
                text = stringResource(
                    if (existing == null) R.string.routines_dialog_title_add
                    else R.string.routines_dialog_title_edit
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.routines_label_title)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("routine_title_input"),
                )
                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text(stringResource(R.string.routines_label_phrase)) },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("routine_phrase_input"),
                )
                Text(
                    text = stringResource(R.string.routines_label_category),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) },
                            modifier = Modifier.height(48.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val base = existing ?: VoiceRoutine(title = "", phrase = "", category = category)
                    onConfirm(base.copy(title = title.trim(), phrase = phrase.trim(), category = category))
                },
                enabled = title.isNotBlank() && phrase.isNotBlank(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricTeal,
                    contentColor = ObsidianBg,
                ),
                modifier = Modifier.testTag("save_routine_dialog_button"),
            ) {
                Text(stringResource(R.string.routines_save), fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.voice_btn_cancel))
            }
        },
    )
}

@Composable
fun EmptyStateCard(
    icon: @Composable () -> Unit,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = GraphiteCard,
        border = BorderStroke(1.dp, GraphiteStroke),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(TealContainer)
                    .clickable(enabled = false) {},
            ) {
                icon()
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
        }
    }
}
