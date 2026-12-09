package com.smallpotato.app.ui

import android.app.TimePickerDialog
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class TaskTab(val label: String) {
    TIMED("Timed"),
    SPARKS("10m Sparks"),
    DEEP("Deep"),
    VAULT("Idea Vault"),
    DONE("Done")
}

@Composable
fun TasksScreen(
    tasks: List<TaskItem>,
    settings: AppSettings,
    onStartTimer: (TaskItem) -> Unit,
    onMarkDone: (Long) -> Unit,
    onDropTask: (Long) -> Unit,
    onReopenTask: (Long) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onReschedule: (Long, Long?) -> Unit,
    onConvertToSpark: (Long) -> Unit,
    onQuickAddOffline: (String, TaskBucket, String, Int) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(TaskTab.SPARKS) }
    var selectedCategory by remember { mutableStateOf("All") }
    var pickedSpark by remember { mutableStateOf<TaskItem?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val categories = remember(tasks) {
        listOf("All") + tasks.map { it.category }.distinct().sorted()
    }

    val filtered = remember(tasks, selectedTab, selectedCategory, settings.energyMode) {
        tasks.filter { task ->
            val tabMatch = when (selectedTab) {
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
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Rounded.Add, contentDescription = "Add task")
            }
        }
    ) { innerPad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPad)
        ) {
            // Header + Random Spark Hero
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = "🥔 Sparks & Tasks",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                if (settings.energyMode == EnergyMode.LOW_ENERGY) {
                    Text(
                        text = "🪫 Low Energy mode: random suggestions skip heavy Deep Tasks",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(8.dp))

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        val shown = pickedSpark?.takeIf { s -> availableSparks.any { it.id == s.id } }
                            ?: availableSparks.firstOrNull()
                        if (shown != null) {
                            Text(
                                text = "Got ${shown.estimatedMinutes} minutes right now?",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                text = "${shown.title} (${shown.category})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onStartTimer(shown) }) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Start ${shown.estimatedMinutes}m")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val others = availableSparks.filter { it.id != shown.id }
                                        pickedSpark = (others.ifEmpty { availableSparks }).randomOrNull()
                                    }
                                ) {
                                    Icon(Icons.Rounded.Shuffle, contentDescription = null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Swap")
                                }
                            }
                        } else {
                            Text(
                                text = "Your 10-min Spark pool is empty!",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Dump small things like 'guitar 10 mins' or 'quick sketch' and tap + below.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            // Tab Strip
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

            // Category Filter Strip
            if (categories.size > 2) {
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

            // Task List
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 84.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            text = "Nothing here yet — and that's totally fine.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                } else {
                    items(filtered, key = { it.id }) { task ->
                        TaskCard(
                            task = task,
                            onStartTimer = { onStartTimer(task) },
                            onMarkDone = { onMarkDone(task.id) },
                            onDrop = { onDropTask(task.id) },
                            onReopen = { onReopenTask(task.id) },
                            onDelete = { onDeleteTask(task.id) },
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

    if (showAddDialog) {
        QuickOfflineTaskDialog(
            initialBucket = when (selectedTab) {
                TaskTab.DEEP -> TaskBucket.DEEP_TASK
                TaskTab.VAULT -> TaskBucket.IDEA_VAULT
                else -> TaskBucket.MICRO_SPARK
            },
            defaultSparkMins = settings.defaultSparkMinutes,
            onDismiss = { showAddDialog = false },
            onConfirm = { title, bucket, cat, mins ->
                onQuickAddOffline(title, bucket, cat, mins)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun TaskCard(
    task: TaskItem,
    onStartTimer: () -> Unit,
    onMarkDone: () -> Unit,
    onDrop: () -> Unit,
    onReopen: () -> Unit,
    onDelete: () -> Unit,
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${task.bucket.label} • ${task.category} • ${task.estimatedMinutes}m",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (task.status == TaskStatus.ACTIVE) {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = onPickTime, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Set Time", style = MaterialTheme.typography.labelSmall)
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
