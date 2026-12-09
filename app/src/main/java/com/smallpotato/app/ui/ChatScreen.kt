package com.smallpotato.app.ui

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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.notifications.TimerForegroundService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    messages: List<ChatMessage>,
    tasks: List<TaskItem>,
    settings: AppSettings,
    timerState: ActiveTimerState,
    remainingMillis: Long,
    isThinking: Boolean,
    draftText: String,
    onDraftChange: (String) -> Unit,
    hasNotifPermission: Boolean,
    canExactAlarm: Boolean,
    onRequestNotifPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onSendMessage: (String) -> Unit,
    onStartVoiceTyping: () -> Unit,
    onSwitchPersonality: (BotPersonality) -> Unit,
    onToggleEnergy: () -> Unit,
    onStartTimer: (TaskItem) -> Unit,
    onStopTimer: () -> Unit,
    onAddTimer5m: () -> Unit,
    onMarkDone: (Long) -> Unit,
    onQuickAddOffline: (String, TaskBucket, String, Int) -> Unit,
    onSurpriseMe: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val listState = rememberLazyListState()
    var personalityMenuOpen by remember { mutableStateOf(false) }
    var quickAddBucket by remember { mutableStateOf<TaskBucket?>(null) }

    LaunchedEffect(messages.size, isThinking) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val taskById = remember(tasks) { tasks.associateBy { it.id } }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Header with Personality Switcher & Energy Mode
        Surface(
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "🥔 ${settings.botName.ifBlank { "Small Potato" }}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { personalityMenuOpen = true }
                                    .padding(vertical = 2.dp)
                            ) {
                                Text(
                                    text = "Mode: ${settings.personality.displayName}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDropDown,
                                    contentDescription = "Switch personality",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            DropdownMenu(
                                expanded = personalityMenuOpen,
                                onDismissRequest = { personalityMenuOpen = false }
                            ) {
                                BotPersonality.entries.forEach { p ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(
                                                    text = p.displayName + if (p == settings.personality) " ✓" else "",
                                                    fontWeight = if (p == settings.personality) FontWeight.Bold else FontWeight.Normal
                                                )
                                                Text(
                                                    text = p.tagline,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            onSwitchPersonality(p)
                                            personalityMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    FilterChip(
                        selected = settings.energyMode == com.smallpotato.app.model.EnergyMode.LOW_ENERGY,
                        onClick = onToggleEnergy,
                        label = {
                            Text(
                                text = "${settings.energyMode.emoji} ${if (settings.energyMode == com.smallpotato.app.model.EnergyMode.LOW_ENERGY) "Low" else "Normal"}",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    )
                }

                if (settings.geminiApiKey.isBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .clickable { onOpenSettings() }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Offline mode active — tap here to paste your Gemini key in Settings",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Permission strip if notifications or exact alarms aren't enabled yet
        if (!hasNotifPermission || !canExactAlarm) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = if (!hasNotifPermission) {
                                "Allow notifications so reminders can reach you"
                            } else {
                                "Allow exact alarms so reminders ring on time"
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    TextButton(
                        onClick = {
                            if (!hasNotifPermission) onRequestNotifPermission()
                            else onOpenExactAlarmSettings()
                        }
                    ) {
                        Text("Allow", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Live running 10m timer banner
        if (timerState.isRunning && remainingMillis > 0L) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "⏱ ${TimerForegroundService.formatMmSs(remainingMillis)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = timerState.title,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onAddTimer5m) {
                        Text("+5m")
                    }
                    IconButton(onClick = onStopTimer, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop timer")
                    }
                }
            }
        }

        // Chat List
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val linkedTasks = msg.linkedTaskIds.mapNotNull { taskById[it] }
                ChatBubble(
                    message = msg,
                    linkedTasks = linkedTasks,
                    onStartTimer = onStartTimer,
                    onMarkDone = onMarkDone
                )
            }

            if (isThinking) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(
                                text = "🥔 thinking...",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }
        }

        // Quick Conversation Starters & Mood Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AssistChip(
                onClick = { onSendMessage("Hey, I'm feeling unmotivated today and have too much in my head.") },
                label = { Text("Low motivation") }
            )
            AssistChip(
                onClick = onSurpriseMe,
                leadingIcon = { Icon(Icons.Rounded.Shuffle, contentDescription = null, Modifier.size(16.dp)) },
                label = { Text("10m idea") }
            )
            AssistChip(
                onClick = { quickAddBucket = TaskBucket.MICRO_SPARK },
                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(16.dp)) },
                label = { Text("Quick reminder") }
            )
            AssistChip(
                onClick = { quickAddBucket = TaskBucket.IDEA_VAULT },
                leadingIcon = { Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(16.dp)) },
                label = { Text("Save thought") }
            )
        }

        // Bottom Chat Composer with Voice Typing Mic
        Surface(
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = onDraftChange,
                    placeholder = { Text("Text ${settings.botName.ifBlank { "Small Potato" }} anything...") },
                    maxLines = 4,
                    shape = RoundedCornerShape(22.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (draftText.isNotBlank()) {
                                onSendMessage(draftText)
                                onDraftChange("")
                            }
                        }
                    ),
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.width(6.dp))

                // Voice Typing Button
                FilledIconButton(
                    onClick = onStartVoiceTyping,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = "Voice typing")
                }

                if (draftText.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(
                        onClick = {
                            onSendMessage(draftText)
                            onDraftChange("")
                        },
                        enabled = !isThinking,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                    ) {
                        Icon(Icons.Rounded.Send, contentDescription = "Send")
                    }
                }
            }
        }
    }

    quickAddBucket?.let { bucket ->
        QuickOfflineTaskDialog(
            initialBucket = bucket,
            defaultSparkMins = settings.defaultSparkMinutes,
            onDismiss = { quickAddBucket = null },
            onConfirm = { title, chosenBucket, cat, mins ->
                onQuickAddOffline(title, chosenBucket, cat, mins)
                quickAddBucket = null
            }
        )
    }
}

@Composable
private fun ChatBubble(
    message: ChatMessage,
    linkedTasks: List<TaskItem>,
    onStartTimer: (TaskItem) -> Unit,
    onMarkDone: (Long) -> Unit
) {
    val isUser = message.sender == Sender.USER
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            color = if (isUser) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = timeFmt.format(Date(message.createdAtMillis)),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isUser) {
                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    }
                )
            }
        }

        if (message.savedMemories.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            message.savedMemories.forEach { mem ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .widthIn(max = 310.dp)
                        .padding(bottom = 2.dp)
                ) {
                    Text(
                        text = "💭 Remembered: $mem",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        if (linkedTasks.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            linkedTasks.forEach { t ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = CardDefaults.outlinedCardBorder(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .widthIn(max = 320.dp)
                        .padding(bottom = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = t.title,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${t.bucket.shortLabel} • ${t.category} • ${t.estimatedMinutes}m",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (t.status == TaskStatus.ACTIVE) {
                            IconButton(
                                onClick = { onStartTimer(t) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.PlayArrow,
                                    contentDescription = "Start timer",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = { onMarkDone(t.id) },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "Mark done",
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                            }
                        } else {
                            Text(
                                text = if (t.status == TaskStatus.DONE) "Done ✓" else "Let go",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun QuickOfflineTaskDialog(
    initialBucket: TaskBucket,
    defaultSparkMins: Int,
    onDismiss: () -> Unit,
    onConfirm: (String, TaskBucket, String, Int) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var bucket by remember { mutableStateOf(initialBucket) }
    var category by remember { mutableStateOf("General") }
    var mins by remember {
        mutableStateOf(
            if (initialBucket == TaskBucket.DEEP_TASK) 60 else defaultSparkMins
        )
    }

    val categories = listOf("General", "Study", "Drawing", "Music", "Life", "Health")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick Add (${bucket.shortLabel})") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("What's on your mind?") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TaskBucket.entries.forEach { b ->
                        FilterChip(
                            selected = bucket == b,
                            onClick = {
                                bucket = b
                                mins = if (b == TaskBucket.DEEP_TASK) 60 else defaultSparkMins
                            },
                            label = { Text(b.shortLabel) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                if (bucket != TaskBucket.IDEA_VAULT) {
                    val minuteOptions = if (bucket == TaskBucket.DEEP_TASK) {
                        listOf(30, 60, 90, 120)
                    } else {
                        listOf(5, 10, 15, 20)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        minuteOptions.forEach { m ->
                            FilterChip(
                                selected = mins == m,
                                onClick = { mins = m },
                                label = { Text("${m}m") }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title, bucket, category, mins) },
                enabled = title.isNotBlank()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
