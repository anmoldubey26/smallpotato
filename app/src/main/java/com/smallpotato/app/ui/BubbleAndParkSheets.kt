package com.smallpotato.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smallpotato.app.ai.BrainSortPlan
import com.smallpotato.app.model.LifeShelf
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem

@Composable
fun FloatingBubbleDialog(
    initialParkMode: Boolean,
    isBusy: Boolean,
    bubbleReply: String?,
    shelves: List<LifeShelf>,
    onDismiss: () -> Unit,
    onParkThought: (String) -> Unit,
    onRunAiCommand: (String) -> Unit,
    onVoiceCapture: ((String) -> Unit) -> Unit
) {
    var parkMode by remember(initialParkMode) { mutableStateOf(initialParkMode) }
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (parkMode) "🅿️ Brain Park (0 Tokens)" else "🥔✨ AI Shelf Commander")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = parkMode,
                        onClick = { parkMode = true },
                        label = { Text("🅿️ Quick Park") }
                    )
                    FilterChip(
                        selected = !parkMode,
                        onClick = { parkMode = false },
                        label = { Text("🤖 AI Command") }
                    )
                }

                Text(
                    text = if (parkMode) {
                        "Catch stray thoughts while working—zero distraction, sorted later by AI!"
                    } else {
                        "Control your shelves, move tasks, or set 7-day exam sprints by voice/text."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = {
                            Text(
                                if (parkMode) "e.g. end of month buy pens..."
                                else "e.g. make a Sketching shelf..."
                            )
                        },
                        singleLine = false,
                        minLines = 2,
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = {
                            onVoiceCapture { spoken ->
                                text = if (text.isBlank()) spoken else "$text $spoken"
                            }
                        },
                        enabled = !isBusy
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = "Voice input", tint = MaterialTheme.colorScheme.primary)
                    }
                }

                if (!parkMode) {
                    val examples = listOf(
                        "Create a Sketching shelf",
                        "Add Physics 2h, Math 2h for 7 days",
                        "Delete Buy & Wishlist shelf"
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        examples.forEach { ex ->
                            FilterChip(
                                selected = false,
                                onClick = { text = ex },
                                label = { Text(ex, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Your shelves (${shelves.size}): " + shelves.joinToString(", ") { "${it.emoji}${it.name}" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!bubbleReply.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = bubbleReply,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val submitted = text.trim()
                    if (submitted.isNotEmpty()) {
                        if (parkMode) {
                            onParkThought(submitted)
                            text = ""
                        } else {
                            onRunAiCommand(submitted)
                            text = ""
                        }
                    }
                },
                enabled = text.isNotBlank() && !isBusy
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (parkMode) "Park Thought" else if (isBusy) "Running..." else "Apply")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
fun BrainSortReviewDialog(
    plan: BrainSortPlan,
    shelves: List<LifeShelf>,
    onToggleItem: (Int, Boolean) -> Unit,
    onConfirmApply: () -> Unit,
    onDismiss: () -> Unit
) {
    val shelfById = remember(shelves) { shelves.associateBy { it.id } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("✨ Review AI Brain Sort") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(plan.summary, style = MaterialTheme.typography.bodySmall)
                if (plan.suggestedShelves.isNotEmpty()) {
                    Text(
                        text = "New shelves: " + plan.suggestedShelves.joinToString { "${it.emoji ?: "📌"} ${it.name}" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                HorizontalDivider()
                plan.proposedTasks.forEachIndexed { idx, item ->
                    val destName = item.suggestedNewShelfName
                        ?: item.targetShelfId?.let { shelfById[it]?.let { sh -> "${sh.emoji} ${sh.name}" } }
                        ?: "Today"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleItem(idx, !item.selected) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = item.selected,
                            onCheckedChange = { checked -> onToggleItem(idx, checked) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "→ $destName • ${item.estimatedMinutes}m",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (plan.proposedMemories.isNotEmpty()) {
                    plan.proposedMemories.forEach { m ->
                        Text(
                            text = "💭 Save to Memories: ${m.content}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onConfirmApply) { Text("Apply Selected ✓") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ShelfEditorDialog(
    initialShelf: LifeShelf?,
    canDelete: Boolean,
    shelfTasks: List<TaskItem> = emptyList(),
    onEditTask: ((TaskItem) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (name: String, emoji: String, aiRule: String, isQuiet: Boolean) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    var name by remember(initialShelf) { mutableStateOf(initialShelf?.name ?: "") }
    var emoji by remember(initialShelf) { mutableStateOf(initialShelf?.emoji ?: "📌") }
    var aiRule by remember(initialShelf) { mutableStateOf(initialShelf?.aiRule ?: "") }
    var isQuiet by remember(initialShelf) { mutableStateOf(initialShelf?.isQuiet ?: true) }
    val emojis = listOf("📌", "🔥", "🔁", "📅", "💡", "🛒", "🎨", "📚", "🎸", "🌿")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initialShelf == null) "New Custom Shelf" else "Edit Shelf") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    emojis.forEach { e ->
                        FilterChip(selected = emoji == e, onClick = { emoji = e }, label = { Text(e) })
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Shelf Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = aiRule,
                    onValueChange = { aiRule = it },
                    label = { Text("What should AI put here? (1-line rule)") },
                    placeholder = { Text("e.g. Art supplies & sketching ideas") },
                    singleLine = false,
                    minLines = 2,
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Quiet Shelf", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            "Hide from Today's active focus to reduce overwhelm",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = isQuiet, onCheckedChange = { isQuiet = it })
                }
                if (initialShelf != null && onEditTask != null) {
                    HorizontalDivider()
                    Text(
                        text = "Tasks on this shelf (${shelfTasks.size}) — tap to edit",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (shelfTasks.isEmpty()) {
                        Text(
                            text = "No active tasks on this shelf yet.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        shelfTasks.forEach { task ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onEditTask(task) }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = task.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${task.bucket.shortLabel} • ${task.category} • ${task.estimatedMinutes}m",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit task",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                if (initialShelf != null && canDelete && onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(4.dp))
                        Text("Delete Shelf (items stay safe)", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), emoji, aiRule.trim(), isQuiet) },
                enabled = name.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun EditTaskDialog(
    task: TaskItem,
    shelves: List<LifeShelf>,
    onDismiss: () -> Unit,
    onSave: (TaskItem) -> Unit,
    onDelete: () -> Unit
) {
    var title by remember(task.id) { mutableStateOf(task.title) }
    var details by remember(task.id) { mutableStateOf(task.details) }
    var bucket by remember(task.id) { mutableStateOf(task.bucket) }
    var category by remember(task.id) { mutableStateOf(task.category.ifBlank { "General" }) }
    var mins by remember(task.id) { mutableStateOf(task.estimatedMinutes) }
    var shelfId by remember(task.id) { mutableStateOf(task.shelfId ?: shelves.firstOrNull()?.id) }
    var isCritical by remember(task.id) { mutableStateOf(task.isCritical) }
    var repeatDaily by remember(task.id) { mutableStateOf(task.repeatDaily) }

    val categories = remember(task.category) {
        (listOf("General", "Study", "Drawing", "Music", "Life", "Health") + listOfNotNull(task.category.takeIf { it.isNotBlank() })).distinct()
    }
    val minuteChoices = remember(task.estimatedMinutes) {
        (listOf(5, 10, 15, 20, 30, 45, 60, 90, 120) + task.estimatedMinutes).distinct().sorted()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("✏️ Edit Task") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Task Title") },
                    singleLine = false,
                    maxLines = 3,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = details,
                    onValueChange = { details = it },
                    label = { Text("Notes / Details (optional)") },
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Type:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TaskBucket.entries.forEach { b ->
                        FilterChip(selected = bucket == b, onClick = { bucket = b }, label = { Text(b.shortLabel) })
                    }
                }

                Text("Category:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                    }
                }

                Text("Duration:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    minuteChoices.forEach { m ->
                        FilterChip(selected = mins == m, onClick = { mins = m }, label = { Text("${m}m") })
                    }
                }

                Text("Shelf:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    shelves.forEach { sh ->
                        FilterChip(
                            selected = shelfId == sh.id,
                            onClick = { shelfId = sh.id },
                            label = { Text("${sh.emoji} ${sh.name}") }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isCritical,
                        onClick = { isCritical = !isCritical },
                        label = { Text("🔥 Must-Do") }
                    )
                    FilterChip(
                        selected = repeatDaily,
                        onClick = { repeatDaily = !repeatDaily },
                        label = { Text("🔁 Repeat Daily") }
                    )
                }

                TextButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.width(4.dp))
                    Text("Delete Task", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanTitle = title.trim()
                    if (cleanTitle.isNotEmpty()) {
                        onSave(
                            task.copy(
                                title = cleanTitle,
                                details = details.trim(),
                                bucket = bucket,
                                category = category,
                                estimatedMinutes = mins.coerceIn(1, 480),
                                shelfId = shelfId,
                                isCritical = isCritical,
                                repeatDaily = repeatDaily
                            )
                        )
                    }
                },
                enabled = title.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun SprintAddDialog(
    shelves: List<LifeShelf>,
    onDismiss: () -> Unit,
    onConfirm: (groupName: String, taskTitle: String, shelfId: Long, bucket: TaskBucket, category: String, mins: Int, durationDays: Int?) -> Unit
) {
    var groupName by remember { mutableStateOf("Exam Sprint") }
    var title by remember { mutableStateOf("") }
    var mins by remember { mutableStateOf(60) }
    var days by remember { mutableStateOf<Int?>(7) }
    var chosenShelfId by remember(shelves) { mutableStateOf(shelves.firstOrNull()?.id ?: 1L) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("⌨️ Add Predictive Routine / Sprint") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Task / Subject (e.g. Physics Ch 3)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("Group (e.g. Exam Prep, Night Routine)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Duration:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(10, 20, 45, 60, 120).forEach { m ->
                        FilterChip(selected = mins == m, onClick = { mins = m }, label = { Text("${m}m") })
                    }
                }
                Text("Auto-expire after:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(null to "Forever", 7 to "7 Days", 14 to "14 Days", 30 to "30 Days").forEach { (d, lbl) ->
                        FilterChip(selected = days == d, onClick = { days = d }, label = { Text(lbl) })
                    }
                }
                Text("Target shelf:", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    shelves.forEach { sh ->
                        FilterChip(
                            selected = chosenShelfId == sh.id,
                            onClick = { chosenShelfId = sh.id },
                            label = { Text("${sh.emoji} ${sh.name}", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val bucket = if (mins >= 25) TaskBucket.DEEP_TASK else TaskBucket.MICRO_SPARK
                    onConfirm(groupName, title, chosenShelfId, bucket, "Study", mins, days)
                },
                enabled = title.isNotBlank()
            ) { Text("Add Chip ✓") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun SkipReasonDialog(
    actionLabel: String,
    onDismiss: () -> Unit,
    onPickReason: (String) -> Unit
) {
    val reasons = listOf(
        "😴 Tired / Low Energy",
        "🤯 Too Big or Vague",
        "🌀 Got Distracted",
        "⏰ Wrong Time"
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick Brain #2 Note (Optional)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Helps Brain #2 spot why friction happened—tap one or skip cleanly:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                reasons.forEach { r ->
                    OutlinedButton(
                        onClick = { onPickReason(r) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(r)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPickReason("") }) {
                Text("$actionLabel Quietly")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
