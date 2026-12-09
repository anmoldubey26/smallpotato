package com.smallpotato.app.ui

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

enum class AppTab(val label: String) {
    CHAT("Chat"),
    TASKS("Sparks"),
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
    hasNotifPermission: Boolean,
    canExactAlarm: Boolean,
    onRequestNotifPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onStartVoiceTyping: () -> Unit
) {
    val tasks by viewModel.tasks.collectAsState()
    val memories by viewModel.memories.collectAsState()
    val messages by viewModel.messages.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val timerState by viewModel.timerState.collectAsState()
    val remainingMillis by viewModel.remainingMillis.collectAsState()
    val isThinking by viewModel.isThinking.collectAsState()
    val completedPrompt by viewModel.completedPrompt.collectAsState()
    val statusBanner by viewModel.statusBanner.collectAsState()
    val fetchedModels by viewModel.fetchedModels.collectAsState()
    val modelTestMessage by viewModel.modelTestMessage.collectAsState()
    val isTestingKey by viewModel.isTestingKey.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }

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
    ) { paddingValues ->
        androidx.compose.foundation.layout.Box(
            modifier = Modifier.padding(paddingValues)
        ) {
            when (selectedTab) {
                AppTab.CHAT -> ChatScreen(
                    messages = messages,
                    tasks = tasks,
                    settings = settings,
                    timerState = timerState,
                    remainingMillis = remainingMillis,
                    isThinking = isThinking,
                    draftText = draftText,
                    onDraftChange = onDraftChange,
                    hasNotifPermission = hasNotifPermission,
                    canExactAlarm = canExactAlarm,
                    onRequestNotifPermission = onRequestNotifPermission,
                    onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                    onSendMessage = { viewModel.sendChatMessage(it) },
                    onStartVoiceTyping = onStartVoiceTyping,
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
                    onOpenSettings = { onSelectTab(AppTab.SETTINGS) }
                )

                AppTab.TASKS -> TasksScreen(
                    tasks = tasks,
                    memories = memories,
                    settings = settings,
                    onStartTimer = { t ->
                        viewModel.startTimer(t, t.title, t.estimatedMinutes)
                        onSelectTab(AppTab.TIMER)
                    },
                    onMarkDone = { viewModel.markTaskDone(it) },
                    onDropTask = { viewModel.dropTask(it) },
                    onReopenTask = { viewModel.reopenTask(it) },
                    onDeleteTask = { viewModel.deleteTask(it) },
                    onReschedule = { id, millis -> viewModel.rescheduleTask(id, millis) },
                    onConvertToSpark = { viewModel.convertToSpark(it) },
                    onQuickAddOffline = { title, bucket, cat, mins ->
                        viewModel.quickAddOffline(title, bucket, cat, mins, null)
                    },
                    onAddMemory = { content, tag -> viewModel.addMemoryManually(content, tag) },
                    onDeleteMemory = { id -> viewModel.deleteMemory(id) }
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
                    fetchedModels = fetchedModels,
                    modelTestMessage = modelTestMessage,
                    isTestingKey = isTestingKey,
                    hasNotifPermission = hasNotifPermission,
                    canExactAlarm = canExactAlarm,
                    onUpdateSettings = { viewModel.updateSettings(it) },
                    onTestAndFetchModels = { viewModel.testAndFetchModels(it) },
                    onTriggerTestCheckIn = { viewModel.triggerTestCheckIn() },
                    onTriggerTestResurface = { viewModel.triggerTestResurface() },
                    onRequestNotifPermission = onRequestNotifPermission,
                    onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                    onOpenBatterySettings = onOpenBatterySettings,
                    onClearChat = { viewModel.clearChat() }
                )
            }
        }
    }
}
