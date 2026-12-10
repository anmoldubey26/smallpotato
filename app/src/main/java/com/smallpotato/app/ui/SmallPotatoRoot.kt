package com.smallpotato.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import com.smallpotato.app.ui.theme.PotatoMotion
import com.smallpotato.app.ui.theme.rememberReducedMotion

enum class AppTab(val label: String) {
    CHAT("Chat"),
    TASKS("Memory"),
    TIMER("Timer"),
    SETTINGS("Settings")
}

@Composable
fun SmallPotatoRoot(
    viewModel: MainViewModel,
    selectedTab: AppTab,
    onSelectTab: (AppTab) -> Unit,
    draftText: String,
    onDraftChange: (String) -> Unit,
    isRecordingAudio: Boolean,
    hasNotifPermission: Boolean,
    canExactAlarm: Boolean,
    onRequestNotifPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onVoiceTap: () -> Unit,
    onPickGalleryPhoto: () -> Unit,
    onTakeCameraPhoto: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    val threads by viewModel.threads.collectAsState()
    val currentThreadId by viewModel.currentThreadId.collectAsState()
    val tasks by viewModel.tasks.collectAsState()
    val memories by viewModel.memories.collectAsState()
    val alarms by viewModel.alarms.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val hasOlderMessages by viewModel.hasOlderMessages.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val patternProfile by viewModel.patternProfile.collectAsState()
    val tokenUsage by viewModel.tokenUsage.collectAsState()
    val timerState by viewModel.timerState.collectAsState()
    val remainingMillis by viewModel.remainingMillis.collectAsState()
    val isThinking by viewModel.isThinking.collectAsState()
    val streamingReply by viewModel.streamingReply.collectAsState()
    val isTranscribing by viewModel.isTranscribing.collectAsState()
    val completedPrompt by viewModel.completedPrompt.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val fetchedModelsByProvider by viewModel.fetchedModelsByProvider.collectAsState()
    val providerTestMessages by viewModel.providerTestMessages.collectAsState()
    val testingProvider by viewModel.testingProvider.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    val isKeyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val reducedMotion = rememberReducedMotion()

    LaunchedEffect(statusBanner) {
        val msg = statusBanner
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    LaunchedEffect(completedPrompt) {
        if (completedPrompt != null && selectedTab != AppTab.TIMER) {
            onSelectTab(AppTab.TIMER)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            AnimatedVisibility(
                visible = !isKeyboardOpen,
                enter = fadeIn(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST, easing = PotatoMotion.EaseOut)) +
                    slideInVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST, easing = PotatoMotion.EaseOut)) { it / 2 },
                exit = fadeOut(tween(if (reducedMotion) 0 else 100)) +
                    slideOutVertically(tween(if (reducedMotion) 0 else 100)) { it / 2 }
            ) {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == AppTab.CHAT,
                        onClick = { onSelectTab(AppTab.CHAT) },
                        icon = { Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null) },
                        label = { Text("Chat") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == AppTab.TASKS,
                        onClick = { onSelectTab(AppTab.TASKS) },
                        icon = { Icon(Icons.Rounded.Checklist, contentDescription = null) },
                        label = { Text("Memory") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == AppTab.TIMER,
                        onClick = { onSelectTab(AppTab.TIMER) },
                        icon = { Icon(Icons.Rounded.Timer, contentDescription = null) },
                        label = { Text(if (timerState.isRunning) "⏱ Live" else "Timer") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == AppTab.SETTINGS,
                        onClick = { onSelectTab(AppTab.SETTINGS) },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        label = { Text("Settings") }
                    )
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding()
        ) {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val dur = if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL
                    (fadeIn(tween(dur, easing = PotatoMotion.EaseOut)) +
                        if (reducedMotion) fadeIn(tween(0)) else slideInVertically(tween(dur, easing = PotatoMotion.EaseOut)) { 14 })
                        .togetherWith(fadeOut(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST)))
                },
                label = "tab_transition"
            ) { tab ->
                when (tab) {
                    AppTab.CHAT -> ChatScreen(
                        threads = threads,
                        currentThreadId = currentThreadId,
                        messages = messages,
                        hasOlderMessages = hasOlderMessages,
                        tasks = tasks,
                        settings = settings,
                        timerState = timerState,
                        remainingMillis = remainingMillis,
                        isThinking = isThinking,
                        streamingReply = streamingReply,
                        isRecordingAudio = isRecordingAudio,
                        isTranscribing = isTranscribing,
                        draftText = draftText,
                        onDraftChange = onDraftChange,
                        hasNotifPermission = hasNotifPermission,
                        canExactAlarm = canExactAlarm,
                        onRequestNotifPermission = onRequestNotifPermission,
                        onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                        onSendMessage = { viewModel.sendChatMessage(it) },
                        onVoiceTap = onVoiceTap,
                        onPickGalleryPhoto = onPickGalleryPhoto,
                        onTakeCameraPhoto = onTakeCameraPhoto,
                        onSelectThread = { viewModel.selectThread(it) },
                        onCreateThread = { mode -> viewModel.createThread(mode) },
                        onDeleteThread = { viewModel.deleteThread(it) },
                        onLoadOlderMessages = { viewModel.loadOlderMessages() },
                        onSwitchPersonality = { viewModel.switchPersonality(it) },
                        onToggleEnergy = { viewModel.toggleEnergyMode() },
                        onStartTimer = { t ->
                            viewModel.startTimer(t, t.title, t.estimatedMinutes)
                            onSelectTab(AppTab.TIMER)
                        },
                        onStopTimer = { viewModel.stopTimer() },
                        onAddTimer5m = { viewModel.addTimerMinutes(5) },
                        onMarkDone = { viewModel.markTaskDone(it) },
                        onQuickAddOffline = { title, bucket, cat, mins ->
                            viewModel.quickAddOffline(title, bucket, cat, mins, null)
                        },
                        onSurpriseMe = { viewModel.requestRandomSparksInChat() },
                        onOpenSettings = { onSelectTab(AppTab.SETTINGS) },
                        onCopied = { viewModel.showBanner("Copied to clipboard") }
                    )

                    AppTab.TASKS -> TasksScreen(
                        tasks = tasks,
                        memories = memories,
                        alarms = alarms,
                        settings = settings,
                        onStartTimer = { t ->
                            viewModel.startTimer(t, t.title, t.estimatedMinutes)
                            onSelectTab(AppTab.TIMER)
                        },
                        onMarkDone = { viewModel.markTaskDone(it) },
                        onDropTask = { viewModel.dropTask(it) },
                        onReopenTask = { viewModel.reopenTask(it) },
                        onDeleteTask = { viewModel.deleteTask(it) },
                        onToggleCritical = { viewModel.toggleTaskCritical(it) },
                        onReschedule = { id, millis -> viewModel.rescheduleTask(id, millis) },
                        onConvertToSpark = { viewModel.convertToSpark(it) },
                        onQuickAddOffline = { title, bucket, cat, mins ->
                            viewModel.quickAddOffline(title, bucket, cat, mins, null)
                        },
                        onAddMemory = { content, tag -> viewModel.addMemoryManually(content, tag) },
                        onDeleteMemory = { id -> viewModel.deleteMemory(id) },
                        onAddManualAlarm = { label, millis, daily -> viewModel.addManualAlarm(label, millis, daily) },
                        onToggleAlarm = { id, enabled -> viewModel.toggleLoudAlarm(id, enabled) },
                        onDeleteAlarm = { id -> viewModel.deleteLoudAlarm(id) }
                    )

                    AppTab.TIMER -> TimerScreen(
                        tasks = tasks,
                        settings = settings,
                        timerState = timerState,
                        remainingMillis = remainingMillis,
                        completedPrompt = completedPrompt,
                        onStartTimer = { task, title, mins -> viewModel.startTimer(task, title, mins) },
                        onStopTimer = { viewModel.stopTimer() },
                        onAddMinutes = { viewModel.addTimerMinutes(it) },
                        onMarkDone = { viewModel.markTaskDone(it) },
                        onDismissComplete = { viewModel.dismissCompletionPrompt() }
                    )

                    AppTab.SETTINGS -> SettingsScreen(
                        settings = settings,
                        patternProfile = patternProfile,
                        tokenUsage = tokenUsage,
                        fetchedModelsByProvider = fetchedModelsByProvider,
                        providerTestMessages = providerTestMessages,
                        testingProvider = testingProvider,
                        hasNotifPermission = hasNotifPermission,
                        canExactAlarm = canExactAlarm,
                        onUpdateSettings = { viewModel.updateSettings(it) },
                        onTestProvider = { prov, key -> viewModel.testProvider(prov, key) },
                        onRefreshPatternsNow = { viewModel.refreshPatternProfileNow() },
                        onExportBackup = onExportBackup,
                        onImportBackup = onImportBackup,
                        onTriggerTestCheckIn = { viewModel.triggerTestCheckIn() },
                        onTriggerTestResurface = { viewModel.triggerTestResurface() },
                        onRequestNotifPermission = onRequestNotifPermission,
                        onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                        onOpenBatterySettings = onOpenBatterySettings,
                        onClearCurrentChat = { viewModel.clearCurrentThread() }
                    )
                }
            }
        }
    }
}
