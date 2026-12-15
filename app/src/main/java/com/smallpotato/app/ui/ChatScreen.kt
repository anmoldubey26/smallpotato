package com.smallpotato.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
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
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.ChatThread
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.notifications.TimerForegroundService
import com.smallpotato.app.ui.theme.PotatoMotion
import com.smallpotato.app.ui.theme.rememberReducedMotion
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ChatScreen(
    threads: List<ChatThread>,
    currentThreadId: Long,
    messages: List<ChatMessage>,
    hasOlderMessages: Boolean,
    tasks: List<TaskItem>,
    settings: AppSettings,
    timerState: ActiveTimerState,
    remainingMillis: Long,
    isThinking: Boolean,
    streamingReply: String,
    isRecordingAudio: Boolean,
    isTranscribing: Boolean,
    draftText: String,
    onDraftChange: (String) -> Unit,
    hasNotifPermission: Boolean,
    canExactAlarm: Boolean,
    onRequestNotifPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onSendMessage: (String) -> Unit,
    onVoiceTap: () -> Unit,
    onPickGalleryPhoto: () -> Unit,
    onTakeCameraPhoto: () -> Unit,
    onSelectThread: (Long) -> Unit,
    onCreateThread: (ChatMode) -> Unit,
    onRenameThread: (Long, String) -> Unit,
    onDeleteThread: (Long) -> Unit,
    onLoadOlderMessages: () -> Unit,
    onSwitchPersonality: (BotPersonality) -> Unit,
    onToggleEnergy: () -> Unit,
    onStartTimer: (TaskItem) -> Unit,
    onStopTimer: () -> Unit,
    onAddTimer5m: () -> Unit,
    onMarkDone: (Long) -> Unit,
    onQuickAddOffline: (String, TaskBucket, String, Int) -> Unit,
    onSurpriseMe: () -> Unit,
    onOpenSettings: () -> Unit,
    onCopied: () -> Unit
) {
    val listState = rememberLazyListState()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var personalityMenuOpen by remember { mutableStateOf(false) }
    var quickAddBucket by remember { mutableStateOf<TaskBucket?>(null) }
    var showPhotoMenu by remember { mutableStateOf(false) }
    var showNewChatDialog by remember { mutableStateOf(false) }
    var renamingThread by remember { mutableStateOf<ChatThread?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    val isKeyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val reducedMotion = rememberReducedMotion()
    val currentThread = remember(threads, currentThreadId) {
        threads.firstOrNull { it.id == currentThreadId }
    }

    LaunchedEffect(messages.size, isThinking, streamingReply.length, isKeyboardOpen, currentThreadId) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    val taskById = remember(tasks) { tasks.associateBy { it.id } }
    val hasAnyApiKey = settings.geminiApiKey.isNotBlank() ||
        settings.groqApiKey.isNotBlank() ||
        settings.openRouterApiKey.isNotBlank() ||
        settings.mistralApiKey.isNotBlank()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Text(
                        text = "🥔 Chats & Modes",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { showNewChatDialog = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Chat / Mode")
                    }
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(Modifier.height(8.dp))

                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(threads, key = { it.id }) { thread ->
                            NavigationDrawerItem(
                                selected = thread.id == currentThreadId,
                                onClick = {
                                    onSelectThread(thread.id)
                                    scope.launch { drawerState.close() }
                                },
                                label = {
                                    Column {
                                        Text(
                                            text = "${thread.mode.emoji} ${thread.title}",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = thread.mode.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                badge = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                renamingThread = thread
                                                renameDraft = thread.title
                                            },
                                            modifier = Modifier.size(28.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.Edit,
                                                contentDescription = "Rename chat",
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                        if (threads.size > 1) {
                                            IconButton(
                                                onClick = { onDeleteThread(thread.id) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    Icons.Rounded.Delete,
                                                    contentDescription = "Delete chat",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Header
            Surface(
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Rounded.Menu, contentDescription = "Open chat list")
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        currentThread?.let {
                                            renamingThread = it
                                            renameDraft = it.title
                                        }
                                    }
                                    .padding(vertical = 1.dp)
                            ) {
                                Text(
                                    text = "${currentThread?.mode?.emoji ?: "🥔"} ${currentThread?.title ?: settings.botName.ifBlank { "Small Potato" }}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (currentThread != null) {
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Rename chat",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            }
                            Box {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { personalityMenuOpen = true }
                                        .padding(vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${settings.personality.displayName} • ${currentThread?.mode?.displayName ?: "Companion"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
                            selected = settings.energyMode == EnergyMode.LOW_ENERGY,
                            onClick = onToggleEnergy,
                            label = {
                                Text(
                                    text = "${settings.energyMode.emoji} ${if (settings.energyMode == EnergyMode.LOW_ENERGY) "Low" else "Normal"}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }

                    if (!hasAnyApiKey) {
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
                                text = "Offline mode — tap here to add a free Groq, Gemini, or OpenRouter key",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !hasNotifPermission || !canExactAlarm,
                enter = expandVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut)) + fadeIn(),
                exit = shrinkVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST)) + fadeOut()
            ) {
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
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (!hasNotifPermission) {
                                    "Allow notifications so reminders and alarms reach you"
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

            AnimatedVisibility(
                visible = timerState.isRunning && remainingMillis > 0L,
                enter = expandVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut)) + fadeIn(),
                exit = shrinkVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST)) + fadeOut()
            ) {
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
                        TextButton(onClick = onAddTimer5m) { Text("+5m") }
                        IconButton(onClick = onStopTimer, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Stop, contentDescription = "Stop timer")
                        }
                    }
                }
            }

            // Paginated Chat List
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hasOlderMessages) {
                    item(key = "load_older") {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = onLoadOlderMessages) {
                                Text("Load earlier messages")
                            }
                        }
                    }
                }

                items(messages, key = { it.id }) { msg ->
                    val linkedTasks = msg.linkedTaskIds.mapNotNull { taskById[it] }
                    ChatBubble(
                        message = msg,
                        linkedTasks = linkedTasks,
                        onStartTimer = onStartTimer,
                        onMarkDone = onMarkDone,
                        onCopied = onCopied
                    )
                }

                if (isThinking) {
                    item(key = "thinking_or_streaming") {
                        if (streamingReply.isNotBlank()) {
                            StreamingReplyBubble(text = streamingReply)
                        } else {
                            ThinkingTypingBubble(reducedMotion = reducedMotion)
                        }
                    }
                }
            }

            // Quick Conversation & Tool Strip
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
                    onClick = { showNewChatDialog = true },
                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null, Modifier.size(16.dp)) },
                    label = { Text("Switch mode") }
                )
            }

            // Isolated Bottom Composer (fast typing!)
            ChatComposerBar(
                botName = settings.botName,
                draftText = draftText,
                isThinking = isThinking,
                isRecordingAudio = isRecordingAudio,
                isTranscribing = isTranscribing,
                reducedMotion = reducedMotion,
                onDraftChange = onDraftChange,
                onSend = {
                    onSendMessage(draftText)
                    onDraftChange("")
                },
                onVoiceTap = onVoiceTap,
                onPhotoTap = { showPhotoMenu = true }
            )
        }
    }

    if (showPhotoMenu) {
        AlertDialog(
            onDismissRequest = { showPhotoMenu = false },
            title = { Text("📷 Scan Notebook List") },
            text = { Text("Snap a photo or pick one from your gallery—AI will read your handwritten notes and detect tasks.") },
            confirmButton = {
                Button(
                    onClick = {
                        showPhotoMenu = false
                        onTakeCameraPhoto()
                    }
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Camera")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        showPhotoMenu = false
                        onPickGalleryPhoto()
                    }
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Gallery")
                }
            }
        )
    }

    if (showNewChatDialog) {
        AlertDialog(
            onDismissRequest = { showNewChatDialog = false },
            title = { Text("Start New Chat") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChatMode.entries.forEach { mode ->
                        Card(
                            onClick = {
                                onCreateThread(mode)
                                showNewChatDialog = false
                                scope.launch { drawerState.close() }
                            },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("${mode.emoji} ${mode.displayName}", fontWeight = FontWeight.Bold)
                                Text(
                                    text = mode.instruction,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showNewChatDialog = false }) { Text("Close") }
            }
        )
    }

    renamingThread?.let { target ->
        AlertDialog(
            onDismissRequest = { renamingThread = null },
            title = { Text("Rename Chat") },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { if (it.length <= 50) renameDraft = it },
                    label = { Text("Chat name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            val clean = renameDraft.trim()
                            if (clean.isNotEmpty()) {
                                onRenameThread(target.id, clean)
                                renamingThread = null
                            }
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = renameDraft.trim()
                        if (clean.isNotEmpty()) {
                            onRenameThread(target.id, clean)
                            renamingThread = null
                        }
                    },
                    enabled = renameDraft.trim().isNotEmpty()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingThread = null }) { Text("Cancel") }
            }
        )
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
private fun ChatComposerBar(
    botName: String,
    draftText: String,
    isThinking: Boolean,
    isRecordingAudio: Boolean,
    isTranscribing: Boolean,
    reducedMotion: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onVoiceTap: () -> Unit,
    onPhotoTap: () -> Unit
) {
    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (isRecordingAudio || isTranscribing) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (isRecordingAudio) {
                            "🔴 Recording... pause to think anytime, tap ■ when done"
                        } else {
                            "✨ Transcribing voice note..."
                        },
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                IconButton(
                    onClick = onPhotoTap,
                    enabled = !isThinking && !isRecordingAudio,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.Rounded.CameraAlt, contentDescription = "Upload notebook photo")
                }

                OutlinedTextField(
                    value = draftText,
                    onValueChange = onDraftChange,
                    placeholder = { Text("Text ${botName.ifBlank { "Small Potato" }} anything...") },
                    singleLine = false,
                    maxLines = 6,
                    shape = RoundedCornerShape(22.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                    modifier = Modifier.weight(1f)
                )

                Spacer(Modifier.width(6.dp))

                FilledIconButton(
                    onClick = onVoiceTap,
                    enabled = !isTranscribing,
                    colors = if (isRecordingAudio) {
                        IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)
                    } else {
                        IconButtonDefaults.filledIconButtonColors()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                ) {
                    Icon(
                        imageVector = if (isRecordingAudio) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isRecordingAudio) "Stop recording" else "Voice typing"
                    )
                }

                AnimatedVisibility(
                    visible = draftText.isNotBlank(),
                    enter = fadeIn(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST, easing = PotatoMotion.EaseOut)) +
                        scaleIn(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST, easing = PotatoMotion.EaseOut), initialScale = 0.85f),
                    exit = fadeOut(tween(if (reducedMotion) 0 else 100)) +
                        scaleOut(tween(if (reducedMotion) 0 else 100), targetScale = 0.85f)
                ) {
                    Row {
                        Spacer(Modifier.width(6.dp))
                        FilledIconButton(
                            onClick = onSend,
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
    }
}

@Composable
private fun StreamingReplyBubble(text: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 4.dp, bottomEnd = 18.dp),
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun ThinkingTypingBubble(reducedMotion: Boolean) {
    val transition = rememberInfiniteTransition(label = "typing_pulse")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (reducedMotion) 1200 else 650, easing = PotatoMotion.EaseInOut),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
            Text(
                text = "🥔 typing...",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .alpha(if (reducedMotion) 1f else pulse)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubble(
    message: ChatMessage,
    linkedTasks: List<TaskItem>,
    onStartTimer: (TaskItem) -> Unit,
    onMarkDone: (Long) -> Unit,
    onCopied: () -> Unit
) {
    val isUser = message.sender == Sender.USER
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }
    val reducedMotion = rememberReducedMotion()
    val appear = remember(message.id) { Animatable(if (reducedMotion) 1f else 0f) }
    val clipboard = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current

    fun copyMessage() {
        clipboard.setText(AnnotatedString(message.text))
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        onCopied()
    }

    LaunchedEffect(message.id) {
        if (!reducedMotion && appear.value < 1f) {
            appear.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut)
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear.value
                translationY = if (reducedMotion) 0f else (1f - appear.value) * 14f
            }
            .animateContentSize(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST)),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
    ) {
        val bubbleShape = RoundedCornerShape(
            topStart = 18.dp,
            topEnd = 18.dp,
            bottomStart = if (isUser) 18.dp else 4.dp,
            bottomEnd = if (isUser) 4.dp else 18.dp
        )
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            shape = bubbleShape,
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(bubbleShape)
                .combinedClickable(onClick = {}, onLongClick = { copyMessage() })
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = timeFmt.format(Date(message.createdAtMillis)),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isUser) {
                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        }
                    )
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy message",
                        tint = if (isUser) {
                            MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.75f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        },
                        modifier = Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .clickable { copyMessage() }
                    )
                }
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
                                text = (if (t.isCritical) "🔥 " else "") + t.title,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${t.bucket.shortLabel} • ${t.category} • ${t.estimatedMinutes}m" +
                                    if (t.repeatDaily) " • 🔁 Daily" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (t.status == TaskStatus.ACTIVE) {
                            IconButton(onClick = { onStartTimer(t) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Start timer", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { onMarkDone(t.id) }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Rounded.Check, contentDescription = "Mark done", tint = MaterialTheme.colorScheme.secondary)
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
        mutableStateOf(if (initialBucket == TaskBucket.DEEP_TASK) 60 else defaultSparkMins)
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
                    singleLine = false,
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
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
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                    }
                }
                if (bucket != TaskBucket.IDEA_VAULT) {
                    val minuteOptions = if (bucket == TaskBucket.DEEP_TASK) listOf(30, 60, 90, 120) else listOf(5, 10, 15, 20)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        minuteOptions.forEach { m ->
                            FilterChip(selected = mins == m, onClick = { mins = m }, label = { Text("${m}m") })
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(title, bucket, category, mins) }, enabled = title.isNotBlank()) { Text("Save") }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
