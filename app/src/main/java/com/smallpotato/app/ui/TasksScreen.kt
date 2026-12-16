package com.smallpotato.app.ui

import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.smallpotato.app.ai.BrainSortPlan
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LifeShelf
import com.smallpotato.app.model.LoudAlarmItem
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.ParkedThought
import com.smallpotato.app.model.PredictiveChip
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.ui.theme.PotatoMotion
import com.smallpotato.app.ui.theme.rememberReducedMotion
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class HubFilter {
    TODAY,
    ALL_TASKS,
    BRAIN_PARK,
    CUSTOM_SHELF,
    ALARMS,
    MEMORIES,
    DONE
}

@Composable
fun TasksScreen(
    tasks: List<TaskItem>,
    shelves: List<LifeShelf>,
    parkedThoughts: List<ParkedThought>,
    predictiveChips: List<PredictiveChip>,
    memories: List<MemoryItem>,
    alarms: List<LoudAlarmItem>,
    settings: AppSettings,
    pendingSortPlan: BrainSortPlan?,
    isBubbleBusy: Boolean,
    isOrganizing: Boolean,
    bubbleLastReply: String?,
    openParkBubbleSignal: Boolean,
    onConsumeParkBubbleSignal: () -> Unit,
    onStartTimer: (TaskItem) -> Unit,
    onMarkDone: (Long) -> Unit,
    onDropTaskWithReason: (Long, String) -> Unit,
    onSnoozeTaskWithReason: (Long, String) -> Unit,
    onReopenTask: (Long) -> Unit,
    onDeleteTask: (Long) -> Unit,
    onUpdateTask: (TaskItem) -> Unit,
    onToggleCritical: (Long) -> Unit,
    onSetDailyHighlight: (Long) -> Unit,
    onClearDailyHighlight: (Long) -> Unit,
    onMoveTaskToShelf: (Long, Long) -> Unit,
    onReschedule: (Long, Long?) -> Unit,
    onConvertToSpark: (Long) -> Unit,
    onQuickAddOffline: (String, TaskBucket, String, Int) -> Unit,
    onAddMemory: (String, String) -> Unit,
    onDeleteMemory: (Long) -> Unit,
    onAddManualAlarm: (String, Long, Boolean) -> Unit,
    onToggleAlarm: (Long, Boolean) -> Unit,
    onDeleteAlarm: (Long) -> Unit,
    onParkThought: (String) -> Unit,
    onDeleteParkedThought: (Long) -> Unit,
    onOrganizeBrainPark: () -> Unit,
    onToggleSortProposal: (Int, Boolean) -> Unit,
    onConfirmSortPlan: () -> Unit,
    onDismissSortPlan: () -> Unit,
    onRunBubbleCommand: (String) -> Unit,
    onClearBubbleReply: () -> Unit,
    onApplyPredictiveChip: (PredictiveChip) -> Unit,
    onDismissPredictiveChip: (String) -> Unit,
    onCreateShelf: (String, String, String, Boolean) -> Unit,
    onUpdateShelf: (LifeShelf) -> Unit,
    onDeleteShelf: (Long) -> Unit,
    onAddSprintRule: (String, String, Long, TaskBucket, String, Int, Int?) -> Unit,
    onVoiceCapture: ((String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    var filterMode by remember { mutableStateOf(HubFilter.TODAY) }
    var selectedShelfId by remember(shelves) { mutableLongStateOf(shelves.firstOrNull()?.id ?: 1L) }
    var pickedSpark by remember { mutableStateOf<TaskItem?>(null) }

    var showAddTaskDialog by remember { mutableStateOf(false) }
    var showAddMemoryDialog by remember { mutableStateOf(false) }
    var showAddAlarmDialog by remember { mutableStateOf(false) }
    var showAddSprintDialog by remember { mutableStateOf(false) }
    var editingShelf by remember { mutableStateOf<LifeShelf?>(null) }
    var creatingShelf by remember { mutableStateOf(false) }
    var editingTask by remember { mutableStateOf<TaskItem?>(null) }

    var showBubbleDialog by remember { mutableStateOf(false) }
    var bubbleStartInPark by remember { mutableStateOf(true) }

    LaunchedEffect(openParkBubbleSignal) {
        if (openParkBubbleSignal) {
            onConsumeParkBubbleSignal()
            bubbleStartInPark = true
            showBubbleDialog = true
        }
    }

    var pendingReasonPrompt by remember { mutableStateOf<Pair<Long, Boolean>?>(null) } // (taskId, isDrop vs snooze)

    val shelfById = remember(shelves) { shelves.associateBy { it.id } }
    val quietShelfIds = remember(shelves) { shelves.filter { it.isQuiet }.map { it.id }.toSet() }
    val selectedShelf = shelfById[selectedShelfId]

    val dailyHighlight = remember(tasks) {
        tasks.firstOrNull { it.status == TaskStatus.ACTIVE && it.isDailyHighlight }
    }

    val filteredTasks = remember(tasks, filterMode, selectedShelfId, quietShelfIds) {
        val endOfTodayMillis = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
        tasks.filter { task ->
            when (filterMode) {
                HubFilter.BRAIN_PARK, HubFilter.ALARMS, HubFilter.MEMORIES -> false
                HubFilter.DONE -> task.status == TaskStatus.DONE || task.status == TaskStatus.DROPPED
                HubFilter.CUSTOM_SHELF -> task.status == TaskStatus.ACTIVE && task.shelfId == selectedShelfId
                HubFilter.ALL_TASKS -> task.status == TaskStatus.ACTIVE
                HubFilter.TODAY -> {
                    if (task.status != TaskStatus.ACTIVE) {
                        false
                    } else if (task.isCritical || task.isDailyHighlight) {
                        true
                    } else {
                        val onQuietShelf = task.shelfId != null && quietShelfIds.contains(task.shelfId)
                        val isFutureReminder = task.remindAtMillis != null && task.remindAtMillis > endOfTodayMillis
                        !onQuietShelf && !isFutureReminder
                    }
                }
            }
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
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ExtendedFloatingActionButton(
                    onClick = {
                        onClearBubbleReply()
                        bubbleStartInPark = true
                        showBubbleDialog = true
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Text("🥔✨ AI Bubble", fontWeight = FontWeight.SemiBold)
                }

                SmallFloatingActionButton(
                    onClick = {
                        when (filterMode) {
                            HubFilter.MEMORIES -> showAddMemoryDialog = true
                            HubFilter.ALARMS -> showAddAlarmDialog = true
                            HubFilter.BRAIN_PARK -> {
                                onClearBubbleReply()
                                bubbleStartInPark = true
                                showBubbleDialog = true
                            }
                            else -> showAddTaskDialog = true
                        }
                    }
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Manual add")
                }
            }
        }
    ) { innerPad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPad)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "🌿 Kaizen Life Hub",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            onClick = {
                                onClearBubbleReply()
                                bubbleStartInPark = true
                                showBubbleDialog = true
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("🅿️ Park (0 tok)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (settings.energyMode == EnergyMode.LOW_ENERGY) {
                    Text(
                        text = "🪫 Simple Mode ON: quiet shelves & heavy clutter hidden to protect energy",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(Modifier.height(6.dp))

                // Today's 1 Highlight OR Quick Spark Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (dailyHighlight != null) {
                                Modifier.clickable { onClearDailyHighlight(dailyHighlight.id) }
                            } else Modifier
                        )
                        .animateContentSize(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        if (dailyHighlight != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "⭐ TODAY'S 1 HIGHLIGHT",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TextButton(
                                    onClick = { onClearDailyHighlight(dailyHighlight.id) },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(26.dp)
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Unhighlight", Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("Unhighlight", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                            Text(
                                text = dailyHighlight.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { onStartTimer(dailyHighlight) }) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Start ${dailyHighlight.estimatedMinutes}m")
                                }
                                OutlinedButton(onClick = { onMarkDone(dailyHighlight.id) }) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Done ✓")
                                }
                            }
                        } else {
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
                                            text = "No Highlight picked yet — got ${targetSpark.estimatedMinutes} mins?",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                        Text(
                                            text = "${targetSpark.title} (${targetSpark.category})",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Spacer(Modifier.height(6.dp))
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
                                            text = "${shelves.size} custom shelves • ${memories.size} memories • ${alarms.count { it.enabled }} alarms",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Tap ⭐ on any task below to make it Today's Highlight, or tap 🅿️ Park anytime.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Brain Park Inbox Banner when parked thoughts await sorting
                if (parkedThoughts.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "🅿️ ${parkedThoughts.size} parked thought${if (parkedThoughts.size > 1) "s" else ""} waiting",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { filterMode = HubFilter.BRAIN_PARK }
                            )
                            Button(
                                onClick = onOrganizeBrainPark,
                                enabled = !isOrganizing,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isOrganizing) "Sorting..." else "Organize", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // Predictive "Gboard-Style" Daily Routines & Temporary Sprint Chips (0 tokens!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = false,
                    onClick = { showAddSprintDialog = true },
                    leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(15.dp)) },
                    label = { Text("Routine / Sprint", style = MaterialTheme.typography.labelSmall) }
                )
                predictiveChips.forEach { chip ->
                    FilterChip(
                        selected = chip.isMiniRescue,
                        onClick = { onApplyPredictiveChip(chip) },
                        label = {
                            Text(
                                "+ ${chip.label}" + if (chip.badgeText.isNotBlank()) " • ${chip.badgeText}" else "",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        trailingIcon = {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Skip today",
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable { onDismissPredictiveChip(chip.id) }
                            )
                        }
                    )
                }
            }

            // Flexible Dynamic Shelf Filter Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = filterMode == HubFilter.TODAY,
                    onClick = { filterMode = HubFilter.TODAY },
                    label = { Text("All Today") }
                )
                FilterChip(
                    selected = filterMode == HubFilter.ALL_TASKS,
                    onClick = { filterMode = HubFilter.ALL_TASKS },
                    label = { Text("All Tasks (${tasks.count { it.status == TaskStatus.ACTIVE }})") }
                )
                FilterChip(
                    selected = filterMode == HubFilter.BRAIN_PARK,
                    onClick = { filterMode = HubFilter.BRAIN_PARK },
                    label = { Text("🅿️ Park (${parkedThoughts.size})") }
                )
                shelves.forEach { shelf ->
                    val count = tasks.count { it.status == TaskStatus.ACTIVE && it.shelfId == shelf.id }
                    FilterChip(
                        selected = filterMode == HubFilter.CUSTOM_SHELF && selectedShelfId == shelf.id,
                        onClick = {
                            selectedShelfId = shelf.id
                            filterMode = HubFilter.CUSTOM_SHELF
                        },
                        label = {
                            Text(
                                "${shelf.emoji} ${shelf.name}" +
                                    (if (shelf.isQuiet) " 🌙" else "") +
                                    " ($count)"
                            )
                        }
                    )
                }
                FilterChip(
                    selected = false,
                    onClick = { creatingShelf = true },
                    leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(15.dp)) },
                    label = { Text("New Shelf") }
                )
                FilterChip(
                    selected = filterMode == HubFilter.ALARMS,
                    onClick = { filterMode = HubFilter.ALARMS },
                    label = { Text("Alarms") }
                )
                FilterChip(
                    selected = filterMode == HubFilter.MEMORIES,
                    onClick = { filterMode = HubFilter.MEMORIES },
                    label = { Text("Memories") }
                )
                FilterChip(
                    selected = filterMode == HubFilter.DONE,
                    onClick = { filterMode = HubFilter.DONE },
                    label = { Text("Done") }
                )
            }

            if (filterMode == HubFilter.CUSTOM_SHELF && selectedShelf != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedShelf.aiRule.ifBlank { "No AI sorting rule yet — tap Edit to add one" },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { editingShelf = selectedShelf },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Edit Shelf", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 148.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                when (filterMode) {
                    HubFilter.BRAIN_PARK -> {
                        if (parkedThoughts.isEmpty()) {
                            item {
                                Text(
                                    text = "Brain Park is clear! Whenever a random thought pops up mid-task, tap '🅿️ Park (0 tok)' to dump it here and keep working.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            items(parkedThoughts, key = { it.id }) { th ->
                                Card(
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("🅿️ ${th.rawText}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                        IconButton(onClick = { onDeleteParkedThought(th.id) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Rounded.Delete, contentDescription = "Delete parked thought")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HubFilter.MEMORIES -> {
                        if (memories.isEmpty()) {
                            item {
                                Text(
                                    text = "No saved memories yet! Important personal context and reflections get stored here cleanly.",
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

                    HubFilter.ALARMS -> {
                        if (alarms.isEmpty()) {
                            item {
                                Text(
                                    text = "No loud alarms set yet! Tell the AI \"ring an alarm in 10 mins\" or tap + below.",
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
                                    text = "Nothing on this shelf yet — use 🅿️ Park, tap a predictive chip, or tap +.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        } else {
                            items(filteredTasks, key = { it.id }) { task ->
                                val taskShelf = task.shelfId?.let { shelfById[it] }
                                TaskCard(
                                    task = task,
                                    shelfLabel = taskShelf?.let { "${it.emoji} ${it.name}" },
                                    shelves = shelves,
                                    onStartTimer = { onStartTimer(task) },
                                    onMarkDone = { onMarkDone(task.id) },
                                    onDrop = { pendingReasonPrompt = task.id to true },
                                    onSnooze = { pendingReasonPrompt = task.id to false },
                                    onReopen = { onReopenTask(task.id) },
                                    onDelete = { onDeleteTask(task.id) },
                                    onEdit = { editingTask = task },
                                    onToggleCritical = { onToggleCritical(task.id) },
                                    onSetHighlight = {
                                        if (task.isDailyHighlight) onClearDailyHighlight(task.id)
                                        else onSetDailyHighlight(task.id)
                                    },
                                    onMoveToShelf = { destId -> onMoveTaskToShelf(task.id, destId) },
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

    if (showBubbleDialog) {
        FloatingBubbleDialog(
            initialParkMode = bubbleStartInPark,
            isBusy = isBubbleBusy,
            bubbleReply = bubbleLastReply,
            shelves = shelves,
            onDismiss = { showBubbleDialog = false },
            onParkThought = onParkThought,
            onRunAiCommand = onRunBubbleCommand,
            onVoiceCapture = onVoiceCapture
        )
    }

    pendingSortPlan?.let { plan ->
        BrainSortReviewDialog(
            plan = plan,
            shelves = shelves,
            onToggleItem = onToggleSortProposal,
            onConfirmApply = onConfirmSortPlan,
            onDismiss = onDismissSortPlan
        )
    }

    if (creatingShelf) {
        ShelfEditorDialog(
            initialShelf = null,
            canDelete = false,
            onDismiss = { creatingShelf = false },
            onSave = { name, emoji, rule, quiet ->
                onCreateShelf(name, emoji, rule, quiet)
                creatingShelf = false
            }
        )
    }

    editingShelf?.let { sh ->
        val currentShelfTasks = remember(tasks, sh.id) {
            tasks.filter { it.status == TaskStatus.ACTIVE && it.shelfId == sh.id }
        }
        ShelfEditorDialog(
            initialShelf = sh,
            canDelete = shelves.size > 1,
            shelfTasks = currentShelfTasks,
            onEditTask = { task -> editingTask = task },
            onDismiss = { editingShelf = null },
            onSave = { name, emoji, rule, quiet ->
                onUpdateShelf(sh.copy(name = name, emoji = emoji, aiRule = rule, isQuiet = quiet))
                editingShelf = null
            },
            onDelete = {
                onDeleteShelf(sh.id)
                filterMode = HubFilter.TODAY
                editingShelf = null
            }
        )
    }

    editingTask?.let { taskToEdit ->
        EditTaskDialog(
            task = taskToEdit,
            shelves = shelves,
            onDismiss = { editingTask = null },
            onSave = { updated ->
                onUpdateTask(updated)
                editingTask = null
            },
            onDelete = {
                onDeleteTask(taskToEdit.id)
                editingTask = null
            }
        )
    }

    if (showAddSprintDialog) {
        SprintAddDialog(
            shelves = shelves,
            onDismiss = { showAddSprintDialog = false },
            onConfirm = { grp, title, shelfId, bucket, cat, mins, days ->
                onAddSprintRule(grp, title, shelfId, bucket, cat, mins, days)
                showAddSprintDialog = false
            }
        )
    }

    pendingReasonPrompt?.let { (taskId, isDrop) ->
        SkipReasonDialog(
            actionLabel = if (isDrop) "Let Go" else "Snooze 30m",
            onDismiss = { pendingReasonPrompt = null },
            onPickReason = { reason ->
                pendingReasonPrompt = null
                if (isDrop) onDropTaskWithReason(taskId, reason)
                else onSnoozeTaskWithReason(taskId, reason)
            }
        )
    }

    if (showAddTaskDialog) {
        QuickOfflineTaskDialog(
            initialBucket = TaskBucket.MICRO_SPARK,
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
                    singleLine = false,
                    minLines = 2,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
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
    shelfLabel: String?,
    shelves: List<LifeShelf>,
    onStartTimer: () -> Unit,
    onMarkDone: () -> Unit,
    onDrop: () -> Unit,
    onSnooze: () -> Unit,
    onReopen: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onToggleCritical: () -> Unit,
    onSetHighlight: () -> Unit,
    onMoveToShelf: (Long) -> Unit,
    onMakeSpark: () -> Unit,
    onPickTime: () -> Unit
) {
    val fmt = remember { SimpleDateFormat("EEE, MMM d • h:mm a", Locale.getDefault()) }
    val now = System.currentTimeMillis()
    var moveMenuOpen by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = (if (task.isDailyHighlight) "⭐ " else if (task.isCritical) "🔥 " else "") + task.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = listOfNotNull(
                            shelfLabel,
                            "${task.estimatedMinutes}m",
                            if (task.repeatDaily) "🔁 Daily" else null,
                            if (task.isCritical) "Must-Do" else null
                        ).joinToString(" • "),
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
                    IconButton(onClick = onStartTimer, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Start timer", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = onMarkDone, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Check, contentDescription = "Done", tint = MaterialTheme.colorScheme.secondary)
                    }
                    IconButton(onClick = onSnooze, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Snooze, contentDescription = "Snooze")
                    }
                    IconButton(onClick = onDrop, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Let go")
                    }
                } else {
                    IconButton(onClick = onReopen, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Restore")
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(onClick = onEdit, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Edit", style = MaterialTheme.typography.labelSmall)
                    }

                    TextButton(onClick = onSetHighlight, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(
                            Icons.Rounded.Star,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (task.isDailyHighlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (task.isDailyHighlight) "Highlight ✓" else "Highlight", style = MaterialTheme.typography.labelSmall)
                    }

                    Box {
                        TextButton(onClick = { moveMenuOpen = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("📁 Move Shelf", style = MaterialTheme.typography.labelSmall)
                        }
                        DropdownMenu(expanded = moveMenuOpen, onDismissRequest = { moveMenuOpen = false }) {
                            shelves.forEach { sh ->
                                DropdownMenuItem(
                                    text = { Text("${sh.emoji} ${sh.name}") },
                                    onClick = {
                                        onMoveToShelf(sh.id)
                                        moveMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    TextButton(onClick = onPickTime, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(Icons.Rounded.Schedule, contentDescription = null, Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Time", style = MaterialTheme.typography.labelSmall)
                    }

                    TextButton(onClick = onToggleCritical, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                        Icon(
                            Icons.Rounded.LocalFireDepartment,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = if (task.isCritical) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (task.isCritical) "Must-Do ✓" else "Must-Do", style = MaterialTheme.typography.labelSmall)
                    }

                    if (task.bucket != TaskBucket.MICRO_SPARK) {
                        TextButton(onClick = onMakeSpark, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text("10m Spark", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
