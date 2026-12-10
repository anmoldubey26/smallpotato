package com.smallpotato.app.ui

import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LoudAlarmItem
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.ui.theme.PotatoMotion
import com.smallpotato.app.ui.theme.rememberReducedMotion
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class TaskTab(val label: String) {
    MEMORIES("Memories"),
    SPARKS("10m Sparks"),
    TIMED("Timed"),
    DEEP("Deep"),
    ALARMS("Alarms"),
    VAULT("Idea Vault"),
    DONE("Done")
}

@Composable
fun TasksScreen(
    tasks: List<TaskItem>,
    memories: List<MemoryItem>,
    alarms: List<LoudAlarmItem>,
    settings: AppSettings,
    onStartTimer: (TaskItem) -> Unit,
    onMarkDone: (Long) -> Unit,
    onDropTask: (Long) -> Unit,
    onReopenTask: (Long) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onToggleCritical: (Long) -> Unit,
    onReschedule: (Long, Long?) -> Unit,
    onConvertToSpark: (Long) -> Unit,
    onQuickAddOffline: (String, TaskBucket, String, Int) -> Unit,
    onAddMemory: (String, String) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onAddManualAlarm: (String, Long, Boolean) -> Unit,
    onToggleAlarm: (Long, Boolean) -> Unit,
    onDeleteAlarm: (Long) -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    var selectedTab by remember { mutableStateOf(TaskTab.MEMORIES) }
    var selectedCategory by remember { mutableStateOf("All") }
    var pickedSpark by remember { mutableStateOf<TaskItem?>(null) }
    var showAddTaskDialog by remember { mutableStateOf(false) }
    var showAddMemoryDialog by remember { mutableStateOf(false) }
    var showAddAlarmDialog by remember { mutableStateOf(false) }

    val categories = remember(tasks) {
        listOf("All") + tasks.map { it.category }.distinct().sorted()
    }

    val filteredTasks = remember(tasks, selectedTab, selectedCategory) {
        tasks.filter { task ->
            val tabMatch = when (selectedTab) {
                TaskTab.MEMORIES, TaskTab.ALARMS -> false
                TaskTab.TIMED -> task.status == TaskStatus.ACTIVE && task.remindAtMillis != null
                TaskTab.SPARKS -> task.status == TaskStatus.ACTIVE && task.bucket == TaskBucket.MICRO_SPARK
                TaskTab.DEEP -> task.status == TaskStatus.ACTIVE && task.bucket == TaskBucket.DEEP_TASK
                TaskTab.VAULT -> task.status == TaskStatus.ACTIVE && task.bucket == TaskBucket.IDEA_VAULT
                TaskTab.DONE -> task.status == TaskStatus.DONE || task.status == TaskStatus.DROPPED
            }
            val catMatch = selectedCategory == "All" || task.category == selectedCategory
            tabMatch && catMatch
        }
    }

    val availableSparks = remember(tasks, settings.energyMode) {
        tasks.filter {
            it.status == TaskStatus.ACTIVE &&
                (it.bucket == TaskBucket.MICRO_SPARK ||
                    (settings.energyMode == EnergyMode.NORMAL && it.bucket == TaskBucket.IDEA_VAULT))
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    when (selectedTab) {
                        TaskTab.MEMORIES -> showAddMemoryDialog = true
                        TaskTab.ALARMS -> showAddAlarmDialog = true
                        else -> showAddTaskDialog = true
                    }
                }
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add")
            }
        }
    ) { innerPad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPad)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = "💭 Memory, Sparks & Alarms",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (settings.energyMode == EnergyMode.LOW_ENERGY) {
                    Text(
                        text = "🪫 Low Energy mode: random check-ins skip heavy Deep Tasks",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(8.dp))

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        val shown = pickedSpark?.takeIf { s -> availableSparks.any { it.id == s.id } }
                            ?: availableSparks.firstOrNull()
                        AnimatedContent(
                            targetState = shown,
                            transitionSpec = {
                                val dur = if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL
                                (fadeIn(tween(dur, easing = PotatoMotion.EaseOut)) +
                                    if (reducedMotion) fadeIn(tween(0)) else slideInVertically(tween(dur, easing = PotatoMotion.EaseOut)) { 10 })
                                    .togetherWith(fadeOut(tween(if (reducedMotion) 0 else 120)))
                            },
                            label = "hero_spark_swap"
                        ) { targetSpark ->
                            if (targetSpark != null) {
                                Column {
                                    Text(
                                        text = "Got ${targetSpark.estimatedMinutes} minutes right now?",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                    Text(
                                        text = "${targetSpark.title} (${targetSpark.category})",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { onStartTimer(targetSpark) }) {
                                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Start ${targetSpark.estimatedMinutes}m")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                val others = availableSparks.filter { it.id != targetSpark.id }
                                                pickedSpark = (others.ifEmpty { availableSparks }).randomOrNull()
                                            }
                                        ) {
                                            Icon(Icons.Rounded.Shuffle, contentDescription = null, Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Swap")
                                        }
                                    }
                                }
                            } else {
                                Column {
                                    Text(
                                        text = "${memories.size} memories • ${alarms.count { it.enabled }} active alarms",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Just chat with ${settings.botName} naturally or snap a notebook photo.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TaskTab.entries.forEach { tab ->
                    FilterChip(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        label = { Text(tab.label) }
                    )
                }
            }

            if (selectedTab != TaskTab.MEMORIES && selectedTab != TaskTab.ALARMS && categories.size > 2) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (selectedTab) {
                    TaskTab.MEMORIES -> {
                        if (memories.isEmpty()) {
                            item {
                                Text(
                                    text = "No saved memories yet! Mention feelings, random observations, or things you notice in Chat and Small Potato will remember them here.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            items(memories, key = { it.id }) { mem ->
                                MemoryCard(memory = mem, onDelete = { onDeleteMemory(mem.id) })
                            }
                        }
                    }

                    TaskTab.ALARMS -> {
                        if (alarms.isEmpty()) {
                            item {
                                Text(
                                    text = "No loud alarms set yet! Tell the chatbot \"ring an alarm in 10 mins\" or \"set an alarm for 11:00 PM\", or tap + below.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            items(alarms, key = { it.id }) { alarm ->
                                LoudAlarmCard(
                                    alarm = alarm,
                                    onToggle = { enabled -> onToggleAlarm(alarm.id, enabled) },
                                    onDelete = { onDeleteAlarm(alarm.id) }
                                )
                            }
                        }
                    }

                    else -> {
                        if (filteredTasks.isEmpty()) {
                            item {
                                Text(
                                    text = "Nothing here yet — and that's totally fine.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            items(filteredTasks, key = { it.id }) { task ->
                                TaskCard(
                                    task = task,
                                    onStartTimer = { onStartTimer(task) },
                                    onMarkDone = { onMarkDone(task.id) },
                                    onDrop = { onDropTask(task.id) },
                                    onReopen = { onReopenTask(task.id) },
                                    onDelete = { onDeleteTask(task.id) },
                                    onToggleCritical = { onToggleCritical(task.id) },
                                    onMakeSpark = { onConvertToSpark(task.id) },
                                    onPickTime = {
                                        val cal = Calendar.getInstance()
                                        TimePickerDialog(
                                            context,
                                            { _, hour, minute ->
                                                val target = Calendar.getInstance().apply {
                                                    set(Calendar.HOUR_OF_DAY, hour)
                                                    set(Calendar.MINUTE, minute)
                                                    set(Calendar.SECOND, 0)
                                                }
                                                if (target.timeInMillis <= System.currentTimeMillis()) {
                                                    target.add(Calendar.DAY_OF_YEAR, 1)
                                                }
                                                onReschedule(task.id, target.timeInMillis)
                                            },
                                            cal.get(Calendar.HOUR_OF_DAY),
                                            cal.get(Calendar.MINUTE),
                                            false
                                        ).show()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddTaskDialog) {
        QuickOfflineTaskDialog(
            initialBucket = when (selectedTab) {
                TaskTab.DEEP -> TaskBucket.DEEP_TASK
                TaskTab.VAULT -> TaskBucket.IDEA_VAULT
                else -> TaskBucket.MICRO_SPARK
            },
            defaultSparkMins = settings.defaultSparkMinutes,
            onDismiss = { showAddTaskDialog = false },
            onConfirm = { title, bucket, cat, mins ->
                onQuickAddOffline(title, bucket, cat, mins)
                showAddTaskDialog = false
            }
        )
    }

    if (showAddMemoryDialog) {
        AddMemoryDialog(
            onDismiss = { showAddMemoryDialog = false },
            onConfirm = { content, tag ->
                onAddMemory(content, tag)
                showAddMemoryDialog = false
            }
        )
    }

    if (showAddAlarmDialog) {
        AddAlarmDialog(
            onDismiss = { showAddAlarmDialog = false },
            onConfirm = { label, millis, daily ->
                onAddManualAlarm(label, millis, daily)
                showAddAlarmDialog = false
            }
        )
    }
}

@Composable
private fun LoudAlarmCard(
    alarm: LoudAlarmItem,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("EEE, MMM d • h:mm a", Locale.getDefault()) }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Alarm, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(alarm.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = fmt.format(Date(alarm.triggerAtMillis)) + if (alarm.repeatDaily) " • 🔁 Daily" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = alarm.enabled, onCheckedChange = onToggle)
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete alarm")
            }
        }
    }
}

@Composable
private fun AddAlarmDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, Long, Boolean) -> Unit
) {
    val context = LocalContext.current
    var label by remember { mutableStateOf("Small Potato Alarm") }
    var repeatDaily by remember { mutableStateOf(false) }
    var chosenMillis by remember { mutableStateOf(System.currentTimeMillis() + 10 * 60_000L) }
    val fmt = remember { SimpleDateFormat("EEE h:mm a", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("⏰ Set Loud Alarm") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Alarm label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance()
                        TimePickerDialog(
                            context,
                            { _, h, m ->
                                val t = Calendar.getInstance().apply {
                                    set(Calendar.HOUR_OF_DAY, h)
                                    set(Calendar.MINUTE, m)
                                    set(Calendar.SECOND, 0)
                                }
                                if (t.timeInMillis <= System.currentTimeMillis()) t.add(Calendar.DAY_OF_YEAR, 1)
                                chosenMillis = t.timeInMillis
                            },
                            cal.get(Calendar.HOUR_OF_DAY),
                            cal.get(Calendar.MINUTE),
                            false
                        ).show()
                    }
                ) {
                    Text("Time: ${fmt.format(Date(chosenMillis))}")
                }
                FilterChip(
                    selected = repeatDaily,
                    onClick = { repeatDaily = !repeatDaily },
                    label = { Text("Repeat Daily") }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(label, chosenMillis, repeatDaily) }) { Text("Set Alarm") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun MemoryCard(
    memory: MemoryItem,
    onDelete: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("MMM d • h:mm a", Locale.getDefault()) }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "💭 ${memory.content}", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${memory.tag} • ${fmt.format(Date(memory.createdAtMillis))}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete memory")
            }
        }
    }
}

@Composable
private fun AddMemoryDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var content by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("Observation") }
    val tags = listOf("Observation", "Feeling", "Idea", "Preference", "Life")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save a Memory / Thought") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("What should Small Potato remember?") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    tags.forEach { t ->
                        FilterChip(selected = tag == t, onClick = { tag = t }, label = { Text(t) })
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(content, tag) }, enabled = content.isNotBlank()) { Text("Remember") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun TaskCard(
    task: TaskItem,
    onStartTimer: () -> Unit,
    onMarkDone: () -> Unit,
    onDrop: () -> Unit,
    onReopen: () -> Unit,
    onDelete: () -> Unit,
    onToggleCritical: () -> Unit,
    onMakeSpark: () -> Unit,
    onPickTime: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("EEE, MMM d • h:mm a", Locale.getDefault()) }
    val now = System.currentTimeMillis()

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = (if (task.isCritical) "🔥 " else "") + task.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${task.bucket.label} • ${task.category} • ${task.estimatedMinutes}m" +
                            (if (task.repeatDaily) " • 🔁 Daily" else "") +
                            (if (task.isCritical) " • Must-Do" else ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (task.details.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = task.details,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (task.status == TaskStatus.ACTIVE) {
                    IconButton(onClick = onStartTimer, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Start timer", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = onMarkDone, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Check, contentDescription = "Done", tint = MaterialTheme.colorScheme.secondary)
                    }
                    IconButton(onClick = onDrop, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Let go")
                    }
                } else {
                    IconButton(onClick = onReopen, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Restore")
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete")
                    }
                }
            }

            task.remindAtMillis?.let { r ->
                Spacer(Modifier.height(4.dp))
                val label = if (r < now && task.status == TaskStatus.ACTIVE) {
                    "Earlier (${fmt.format(Date(r))}) — Still want this?"
                } else {
                    "⏰ ${fmt.format(Date(r))}"
                }
                Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }

            if (task.status == TaskStatus.ACTIVE) {
                Row(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = onPickTime, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Set Time", style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onClick = onToggleCritical, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(
                            Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = if (task.isCritical) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (task.isCritical) "Must-Do ✓" else "Mark Must-Do",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    if (task.bucket != TaskBucket.MICRO_SPARK) {
                        TextButton(onClick = onMakeSpark, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("Shrink to 10m Spark", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
