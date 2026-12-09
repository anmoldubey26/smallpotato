package com.smallpotato.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smallpotato.app.ai.GeminiBrain
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.notifications.NotificationHelper
import com.smallpotato.app.notifications.TimerForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TimerCompletedPrompt(
    val taskId: Long?,
    val title: String,
    val minutes: Int
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = AppRepository.get(application)
    private val appContext get() = getApplication<Application>()

    val tasks: StateFlow<List<TaskItem>> = repo.tasks
    val messages = repo.messages
    val settings: StateFlow<AppSettings> = repo.settings
    val timerState: StateFlow<ActiveTimerState> = repo.timerState

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _remainingMillis = MutableStateFlow(0L)
    val remainingMillis: StateFlow<Long> = _remainingMillis.asStateFlow()

    private val _completedPrompt = MutableStateFlow<TimerCompletedPrompt?>(null)
    val completedPrompt: StateFlow<TimerCompletedPrompt?> = _completedPrompt.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _fetchedModels = MutableStateFlow<List<String>>(emptyList())
    val fetchedModels: StateFlow<List<String>> = _fetchedModels.asStateFlow()

    private val _modelTestMessage = MutableStateFlow<String?>(null)
    val modelTestMessage: StateFlow<String?> = _modelTestMessage.asStateFlow()

    private val _isTestingKey = MutableStateFlow(false)
    val isTestingKey: StateFlow<Boolean> = _isTestingKey.asStateFlow()

    init {
        viewModelScope.launch {
            var wasRunning = false
            var lastRunningState: ActiveTimerState? = null
            while (true) {
                val state = repo.timerState.value
                if (state.isRunning) {
                    val left = state.endTimeMillis - System.currentTimeMillis()
                    if (left > 0L) {
                        _remainingMillis.value = left
                        wasRunning = true
                        lastRunningState = state
                    } else {
                        _remainingMillis.value = 0L
                        if (wasRunning && lastRunningState != null) {
                            _completedPrompt.value = TimerCompletedPrompt(
                                taskId = lastRunningState.taskId,
                                title = lastRunningState.title,
                                minutes = (lastRunningState.totalDurationMillis / 60_000L).toInt().coerceAtLeast(1)
                            )
                            wasRunning = false
                            lastRunningState = null
                        }
                    }
                } else {
                    _remainingMillis.value = 0L
                    if (wasRunning && lastRunningState != null &&
                        System.currentTimeMillis() >= lastRunningState.endTimeMillis - 1500L
                    ) {
                        _completedPrompt.value = TimerCompletedPrompt(
                            taskId = lastRunningState.taskId,
                            title = lastRunningState.title,
                            minutes = (lastRunningState.totalDurationMillis / 60_000L).toInt().coerceAtLeast(1)
                        )
                    }
                    wasRunning = false
                    lastRunningState = null
                }
                delay(500L)
            }
        }
    }

    fun sendChatMessage(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty() || _isThinking.value) return

        repo.addMessage(Sender.USER, text)
        _isThinking.value = true

        viewModelScope.launch {
            try {
                val currentSettings = repo.settings.value
                val activeTasks = repo.db.getActiveTasks()
                val recentMessages = repo.db.getMessages()

                val result = GeminiBrain.processUserMessage(
                    userText = text,
                    settings = currentSettings,
                    activeTasks = activeTasks,
                    recentMessages = recentMessages
                )

                result.setEnergyMode?.let { mode ->
                    repo.setEnergyMode(mode)
                }

                val createdIds = mutableListOf<Long>()
                result.tasksToCreate.forEach { draft ->
                    val saved = repo.addTask(
                        TaskItem(
                            title = draft.title,
                            details = draft.details,
                            bucket = draft.bucket,
                            category = draft.category,
                            estimatedMinutes = draft.estimatedMinutes,
                            remindAtMillis = draft.remindAtMillis
                        )
                    )
                    createdIds.add(saved.id)
                }

                result.completeTaskIds.forEach { id ->
                    repo.markTaskStatus(id, TaskStatus.DONE)
                }
                result.dropTaskIds.forEach { id ->
                    repo.markTaskStatus(id, TaskStatus.DROPPED)
                }

                repo.addMessage(Sender.BOT, result.reply, createdIds)

                result.startTimerTaskId?.let { id ->
                    repo.db.getTaskById(id)?.let { t ->
                        startTimer(t, t.title, t.estimatedMinutes)
                    }
                }
            } finally {
                _isThinking.value = false
            }
        }
    }

    fun quickAddOffline(
        title: String,
        bucket: TaskBucket,
        category: String,
        minutes: Int,
        remindAtMillis: Long?
    ) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        val saved = repo.addTask(
            TaskItem(
                title = clean,
                bucket = bucket,
                category = category.ifBlank { "General" },
                estimatedMinutes = minutes,
                remindAtMillis = remindAtMillis
            )
        )
        repo.addMessage(
            Sender.BOT,
            "🥔 Added \"${saved.title}\" (${saved.bucket.shortLabel} • ${saved.estimatedMinutes}m).",
            listOf(saved.id)
        )
    }

    fun requestRandomSparksInChat() {
        val current = repo.settings.value
        val picks = repo.db.getSparkSuggestions(current.energyMode, limit = 3)
        if (picks.isEmpty()) {
            repo.addMessage(
                Sender.BOT,
                "🥔 No 10-min sparks saved yet! Tell me 2–3 tiny things you enjoy (like 'guitar 10m' or 'doodle 10m')."
            )
            return
        }
        val listStr = picks.mapIndexed { idx, t ->
            "${idx + 1}. ${t.title} (${t.category} • ${t.estimatedMinutes}m)"
        }.joinToString("\n")
        repo.addMessage(
            Sender.BOT,
            "Got a few minutes? Pick one small potato step:\n$listStr",
            picks.map { it.id }
        )
    }

    fun switchPersonality(personality: BotPersonality) {
        repo.updateSettings { it.copy(personality = personality) }
        _statusBanner.value = "Switched personality to ${personality.displayName}"
    }

    fun toggleEnergyMode() {
        val next = if (repo.settings.value.energyMode == EnergyMode.NORMAL) {
            EnergyMode.LOW_ENERGY
        } else {
            EnergyMode.NORMAL
        }
        repo.setEnergyMode(next)
        _statusBanner.value = if (next == EnergyMode.LOW_ENERGY) {
            "Low Energy mode ON — heavy tasks tucked away 🪫"
        } else {
            "Normal Energy mode ON ⚡"
        }
    }

    fun startTimer(task: TaskItem?, customTitle: String? = null, minutes: Int = 10) {
        val title = task?.title ?: customTitle?.ifBlank { "10-Min Spark" } ?: "10-Min Spark"
        val mins = minutes.coerceIn(1, 180)
        TimerForegroundService.startTimer(appContext, task?.id, title, mins)
        _completedPrompt.value = null
    }

    fun stopTimer() {
        TimerForegroundService.stopTimer(appContext)
    }

    fun addTimerMinutes(minutes: Int) {
        TimerForegroundService.addMinutes(appContext, minutes)
    }

    fun dismissCompletionPrompt() {
        _completedPrompt.value = null
    }

    fun markTaskDone(taskId: Long) {
        repo.markTaskStatus(taskId, TaskStatus.DONE)
        _completedPrompt.value = null
    }

    fun dropTask(taskId: Long) {
        repo.markTaskStatus(taskId, TaskStatus.DROPPED)
    }

    fun reopenTask(taskId: Long) {
        repo.markTaskStatus(taskId, TaskStatus.ACTIVE)
    }

    fun deleteTask(taskId: Long) {
        repo.deleteTask(taskId)
    }

    fun rescheduleTask(taskId: Long, remindAtMillis: Long?) {
        val existing = repo.db.getTaskById(taskId) ?: return
        repo.updateTask(
            existing.copy(
                remindAtMillis = remindAtMillis,
                deepWarmupSent = false,
                deepHalfwaySent = false,
                status = TaskStatus.ACTIVE
            )
        )
    }

    fun convertToSpark(taskId: Long) {
        val existing = repo.db.getTaskById(taskId) ?: return
        val sparkMins = repo.settings.value.defaultSparkMinutes
        repo.updateTask(
            existing.copy(
                bucket = TaskBucket.MICRO_SPARK,
                estimatedMinutes = sparkMins,
                remindAtMillis = null
            )
        )
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        repo.updateSettings(transform)
    }

    fun testAndFetchModels(apiKey: String) {
        _isTestingKey.value = true
        _modelTestMessage.value = null
        viewModelScope.launch {
            val res = GeminiBrain.fetchAvailableModels(apiKey)
            res.onSuccess { models ->
                _fetchedModels.value = models
                _modelTestMessage.value = "Key works! Found ${models.size} models."
                val currentModel = repo.settings.value.geminiModel
                if (!models.contains(currentModel) && models.isNotEmpty()) {
                    val preferred = models.firstOrNull { it.contains("flash", ignoreCase = true) }
                        ?: models.first()
                    repo.updateSettings { it.copy(geminiApiKey = apiKey.trim(), geminiModel = preferred) }
                } else {
                    repo.updateSettings { it.copy(geminiApiKey = apiKey.trim()) }
                }
            }.onFailure { err ->
                _modelTestMessage.value = "Check failed: ${err.message}"
            }
            _isTestingKey.value = false
        }
    }

    fun triggerTestCheckIn() {
        val current = repo.settings.value
        val picks = repo.db.getSparkSuggestions(current.energyMode, limit = 3).ifEmpty {
            listOf(
                TaskItem(
                    id = -1L,
                    title = "Stretch or grab water (Sample Spark)",
                    bucket = TaskBucket.MICRO_SPARK,
                    category = "Sample",
                    estimatedMinutes = current.defaultSparkMinutes
                )
            )
        }
        NotificationHelper.showSparkCheckInNotification(appContext, picks, current.personality)
        _statusBanner.value = "Sent a test spark notification — pull down your shade!"
    }

    fun triggerTestResurface() {
        val candidate = repo.db.getResurfaceCandidates(limit = 1).firstOrNull()
            ?: TaskItem(
                id = -1L,
                title = "Learn that song you saved (Sample Idea)",
                bucket = TaskBucket.IDEA_VAULT,
                category = "Sample",
                estimatedMinutes = 10
            )
        NotificationHelper.showWeeklyResurfaceNotification(appContext, candidate)
        _statusBanner.value = "Sent a sample weekly idea check-in!"
    }

    fun clearChat() {
        repo.clearChat()
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun refreshFromSystem() {
        repo.refreshAll()
    }
}
