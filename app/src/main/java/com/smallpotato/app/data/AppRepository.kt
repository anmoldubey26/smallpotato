package com.smallpotato.app.data

import android.content.Context
import com.smallpotato.app.ai.BrainResult
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.ChatThread
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LoudAlarmItem
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.model.TokenUsageStats
import com.smallpotato.app.model.UserPatternProfile
import com.smallpotato.app.notifications.ReminderScheduler
import com.smallpotato.app.notifications.TimerForegroundService
import com.smallpotato.app.widget.SmallPotatoWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar

class AppRepository(private val appContext: Context) {
    val db = SmallPotatoDb(appContext)
    val prefs = PrefsStore(appContext)

    private val _threads = MutableStateFlow(db.getAllThreads())
    val threads: StateFlow<List<ChatThread>> = _threads.asStateFlow()

    private val _currentThreadId = MutableStateFlow(resolveInitialThreadId())
    val currentThreadId: StateFlow<Long> = _currentThreadId.asStateFlow()

    private val _tasks = MutableStateFlow(db.getAllTasks())
    val tasks: StateFlow<List<TaskItem>> = _tasks.asStateFlow()

    private val _memories = MutableStateFlow(db.getAllMemories())
    val memories: StateFlow<List<MemoryItem>> = _memories.asStateFlow()

    private val _alarms = MutableStateFlow(db.getAllAlarms())
    val alarms: StateFlow<List<LoudAlarmItem>> = _alarms.asStateFlow()

    private val _messages = MutableStateFlow(db.getRecentMessages(_currentThreadId.value, PAGE_SIZE))
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _hasOlderMessages = MutableStateFlow(
        db.getMessageCount(_currentThreadId.value) > _messages.value.size
    )
    val hasOlderMessages: StateFlow<Boolean> = _hasOlderMessages.asStateFlow()

    private val _settings = MutableStateFlow(prefs.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _patternProfile = MutableStateFlow(prefs.loadPatternProfile())
    val patternProfile: StateFlow<UserPatternProfile> = _patternProfile.asStateFlow()

    private val _tokenUsage = MutableStateFlow(prefs.loadTokenUsageStats())
    val tokenUsage: StateFlow<TokenUsageStats> = _tokenUsage.asStateFlow()

    private val _timerState = MutableStateFlow(prefs.loadActiveTimer())
    val timerState: StateFlow<ActiveTimerState> = _timerState.asStateFlow()

    private fun resolveInitialThreadId(): Long {
        val saved = prefs.getCurrentThreadId()
        val all = db.getAllThreads()
        return if (all.any { it.id == saved }) saved else (all.firstOrNull()?.id ?: 1L)
    }

    fun refreshAll() {
        _threads.value = db.getAllThreads()
        val tid = resolveInitialThreadId()
        _currentThreadId.value = tid
        _tasks.value = db.getAllTasks()
        _memories.value = db.getAllMemories()
        _alarms.value = db.getAllAlarms()
        val loaded = db.getRecentMessages(tid, PAGE_SIZE)
        _messages.value = loaded
        _hasOlderMessages.value = db.getMessageCount(tid) > loaded.size
        _settings.value = prefs.loadSettings()
        _patternProfile.value = prefs.loadPatternProfile()
        _tokenUsage.value = prefs.loadTokenUsageStats()
        _timerState.value = prefs.loadActiveTimer()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
    }

    fun selectThread(threadId: Long) {
        prefs.setCurrentThreadId(threadId)
        _currentThreadId.value = threadId
        val loaded = db.getRecentMessages(threadId, PAGE_SIZE)
        _messages.value = loaded
        _hasOlderMessages.value = db.getMessageCount(threadId) > loaded.size
    }

    fun createThread(title: String, mode: ChatMode): Long {
        val id = db.createThread(title, mode)
        _threads.value = db.getAllThreads()
        selectThread(id)
        return id
    }

    fun deleteThread(threadId: Long) {
        val currentThreads = db.getAllThreads()
        if (currentThreads.size <= 1) {
            // Keep at least one thread; clear it instead
            val mode = currentThreads.firstOrNull()?.mode ?: ChatMode.COMPANION
            db.clearThreadHistory(threadId, mode)
            selectThread(threadId)
            return
        }
        db.deleteThread(threadId)
        val remaining = db.getAllThreads()
        _threads.value = remaining
        if (_currentThreadId.value == threadId) {
            selectThread(remaining.first().id)
        }
    }

    fun loadOlderMessages() {
        val tid = _currentThreadId.value
        val currentList = _messages.value
        val firstId = currentList.firstOrNull()?.id ?: return
        val older = db.getOlderMessages(tid, firstId, PAGE_SIZE)
        if (older.isNotEmpty()) {
            val combined = older + currentList
            _messages.value = combined
            _hasOlderMessages.value = db.getMessageCount(tid) > combined.size
        } else {
            _hasOlderMessages.value = false
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_settings.value)
        prefs.saveSettings(updated)
        _settings.value = updated
        ReminderScheduler.reschedulePeriodicAlarms(appContext)
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
    }

    fun setEnergyMode(mode: EnergyMode) {
        updateSettings { it.copy(energyMode = mode) }
    }

    fun addTask(task: TaskItem): TaskItem {
        val newId = db.insertTask(task)
        val saved = task.copy(id = newId)
        ReminderScheduler.scheduleTaskReminders(appContext, saved, _settings.value)
        _tasks.value = db.getAllTasks()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
        return saved
    }

    fun updateTask(task: TaskItem) {
        db.updateTask(task)
        if (task.status == TaskStatus.ACTIVE) {
            ReminderScheduler.scheduleTaskReminders(appContext, task, _settings.value)
        } else {
            ReminderScheduler.cancelTaskReminders(appContext, task.id)
        }
        _tasks.value = db.getAllTasks()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
    }

    fun markTaskStatus(taskId: Long, status: TaskStatus) {
        val existing = db.getTaskById(taskId) ?: return
        val updated = existing.copy(
            status = status,
            completedAtMillis = if (status == TaskStatus.DONE) System.currentTimeMillis() else null
        )
        updateTask(updated)
        if (status == TaskStatus.DONE) {
            recordTaskCompletion()
        }
    }

    fun recordSnooze(taskId: Long) {
        val existing = db.getTaskById(taskId) ?: return
        val current = _patternProfile.value
        val nextProfile = current.copy(totalSnoozed = current.totalSnoozed + 1)
        prefs.savePatternProfile(nextProfile)
        _patternProfile.value = nextProfile
        updateTask(existing.copy(snoozeCount = existing.snoozeCount + 1))
    }

    fun deleteTask(taskId: Long) {
        ReminderScheduler.cancelTaskReminders(appContext, taskId)
        db.deleteTask(taskId)
        _tasks.value = db.getAllTasks()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
    }

    // ---- Loud Alarms ----

    fun addLoudAlarm(label: String, triggerAtMillis: Long, repeatDaily: Boolean): LoudAlarmItem {
        val item = LoudAlarmItem(
            label = label.ifBlank { "Small Potato Alarm" },
            triggerAtMillis = triggerAtMillis,
            repeatDaily = repeatDaily,
            enabled = true
        )
        val id = db.insertAlarm(item)
        val saved = item.copy(id = id)
        ReminderScheduler.scheduleLoudAlarm(appContext, saved)
        _alarms.value = db.getAllAlarms()
        return saved
    }

    fun toggleLoudAlarm(alarmId: Long, enabled: Boolean) {
        val existing = db.getAlarmById(alarmId) ?: return
        val updated = existing.copy(enabled = enabled)
        db.updateAlarm(updated)
        if (enabled) ReminderScheduler.scheduleLoudAlarm(appContext, updated)
        else ReminderScheduler.cancelLoudAlarm(appContext, alarmId)
        _alarms.value = db.getAllAlarms()
    }

    fun deleteLoudAlarm(alarmId: Long) {
        ReminderScheduler.cancelLoudAlarm(appContext, alarmId)
        db.deleteAlarm(alarmId)
        _alarms.value = db.getAllAlarms()
    }

    // ---- Memories & Pattern Profile ----

    fun addMemory(content: String, tag: String = "Observation"): MemoryItem {
        val mem = MemoryItem(content = content.trim(), tag = tag.trim().ifEmpty { "Observation" })
        val id = db.insertMemory(mem)
        _memories.value = db.getAllMemories()
        return mem.copy(id = id)
    }

    fun deleteMemory(memoryId: Long) {
        db.deleteMemory(memoryId)
        _memories.value = db.getAllMemories()
    }

    fun recordUserActivityHour() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val cur = _patternProfile.value
        val updatedMap = cur.activeHourCounts.toMutableMap()
        updatedMap[hour] = (updatedMap[hour] ?: 0) + 1
        val next = cur.copy(
            activeHourCounts = updatedMap,
            messagesSinceLastSynthesis = cur.messagesSinceLastSynthesis + 1
        )
        prefs.savePatternProfile(next)
        _patternProfile.value = next
    }

    fun recordTaskCompletion() {
        val cur = _patternProfile.value
        val next = cur.copy(totalCompleted = cur.totalCompleted + 1)
        prefs.savePatternProfile(next)
        _patternProfile.value = next
    }

    fun updateLearnedSummary(summary: String, resetCounter: Boolean = true) {
        val cur = _patternProfile.value
        val next = cur.copy(
            learnedSummary = summary.trim(),
            messagesSinceLastSynthesis = if (resetCounter) 0 else cur.messagesSinceLastSynthesis
        )
        prefs.savePatternProfile(next)
        _patternProfile.value = next
    }

    // ---- Messages ----

    fun addMessage(
        sender: Sender,
        text: String,
        threadId: Long = _currentThreadId.value,
        linkedTaskIds: List<Long> = emptyList(),
        savedMemories: List<String> = emptyList(),
        imageNote: String = ""
    ): ChatMessage {
        val msg = ChatMessage(
            threadId = threadId,
            sender = sender,
            text = text,
            createdAtMillis = System.currentTimeMillis(),
            linkedTaskIds = linkedTaskIds,
            savedMemories = savedMemories,
            imageNote = imageNote
        )
        val id = db.insertMessage(msg)
        val saved = msg.copy(id = id)
        _threads.value = db.getAllThreads()
        if (threadId == _currentThreadId.value) {
            _messages.value = (_messages.value + saved).takeLast(MAX_IN_MEMORY_MESSAGES)
            _hasOlderMessages.value = db.getMessageCount(threadId) > _messages.value.size
        }
        return saved
    }

    fun clearCurrentThread() {
        val tid = _currentThreadId.value
        val mode = db.getThreadById(tid)?.mode ?: ChatMode.COMPANION
        db.clearThreadHistory(tid, mode)
        selectThread(tid)
    }

    fun recordApiUsage(promptTokens: Int, outputTokens: Int, cachedTokens: Int) {
        _tokenUsage.value = prefs.recordApiUsage(promptTokens, outputTokens, cachedTokens)
    }

    fun recordLocalTokenSave() {
        _tokenUsage.value = prefs.recordSavedCall()
    }

    fun applyBrainResult(result: BrainResult, threadId: Long = _currentThreadId.value) {
        if (result.savedByLocal) {
            recordLocalTokenSave()
        } else if (!result.usedFallback) {
            recordApiUsage(result.promptTokens, result.outputTokens, result.cachedTokens)
        }
        result.setEnergyMode?.let { setEnergyMode(it) }
        result.setPersonality?.let { p -> updateSettings { it.copy(personality = p) } }
        result.setAggressiveLevel?.let { lvl -> updateSettings { it.copy(aggressiveLevel = lvl) } }

        if (result.switchedProvider != null && result.switchedModel != null) {
            val prov = result.switchedProvider
            val model = result.switchedModel
            updateSettings { s ->
                when (prov) {
                    com.smallpotato.app.model.AiProvider.GEMINI -> s.copy(primaryProvider = prov, geminiModel = model)
                    com.smallpotato.app.model.AiProvider.GROQ -> s.copy(primaryProvider = prov, groqModel = model)
                    com.smallpotato.app.model.AiProvider.OPENROUTER -> s.copy(primaryProvider = prov, openRouterModel = model)
                    com.smallpotato.app.model.AiProvider.MISTRAL -> s.copy(primaryProvider = prov, mistralModel = model)
                }
            }
        } else if (result.switchedModel != null) {
            val model = result.switchedModel
            updateSettings { s ->
                when (s.primaryProvider) {
                    com.smallpotato.app.model.AiProvider.GEMINI -> s.copy(geminiModel = model)
                    com.smallpotato.app.model.AiProvider.GROQ -> s.copy(groqModel = model)
                    com.smallpotato.app.model.AiProvider.OPENROUTER -> s.copy(openRouterModel = model)
                    com.smallpotato.app.model.AiProvider.MISTRAL -> s.copy(mistralModel = model)
                }
            }
        }

        if (!result.updatedLearnedProfile.isNullOrBlank()) {
            updateLearnedSummary(result.updatedLearnedProfile, resetCounter = true)
        }

        val savedMemTexts = result.memoriesToSave.map { mem ->
            addMemory(mem.content, mem.tag)
            mem.content
        }

        val linkedIds = mutableListOf<Long>()
        result.tasksToCreate.forEach { draft ->
            val saved = addTask(
                TaskItem(
                    title = draft.title,
                    details = draft.details,
                    bucket = draft.bucket,
                    category = draft.category,
                    estimatedMinutes = draft.estimatedMinutes,
                    remindAtMillis = draft.remindAtMillis,
                    repeatDaily = draft.repeatDaily,
                    isCritical = draft.isCritical
                )
            )
            linkedIds.add(saved.id)
        }

        result.tasksToUpdate.forEach { upd ->
            db.getTaskById(upd.id)?.let { existing ->
                val updated = existing.copy(
                    title = upd.title ?: existing.title,
                    details = upd.details ?: existing.details,
                    bucket = upd.bucket ?: existing.bucket,
                    category = upd.category ?: existing.category,
                    estimatedMinutes = upd.estimatedMinutes ?: existing.estimatedMinutes,
                    remindAtMillis = upd.remindAtMillis ?: existing.remindAtMillis,
                    repeatDaily = upd.repeatDaily ?: existing.repeatDaily,
                    isCritical = upd.isCritical ?: existing.isCritical,
                    deepWarmupSent = if (upd.remindAtMillis != null) false else existing.deepWarmupSent,
                    deepHalfwaySent = if (upd.remindAtMillis != null) false else existing.deepHalfwaySent
                )
                updateTask(updated)
                linkedIds.add(updated.id)
            }
        }

        result.completeTaskIds.forEach { markTaskStatus(it, TaskStatus.DONE) }
        result.dropTaskIds.forEach { markTaskStatus(it, TaskStatus.DROPPED) }

        result.alarmsToSet.forEach { alarm ->
            addLoudAlarm(alarm.label, alarm.triggerAtMillis, alarm.repeatDaily)
        }

        result.timerToStart?.let { t ->
            TimerForegroundService.startTimer(appContext, t.taskId, t.title, t.minutes)
        }

        result.suggestedThreadTitle?.takeIf { it.isNotBlank() }?.let { newTitle ->
            val thread = db.getThreadById(threadId)
            if (thread != null && (thread.title == "Main Chat" || thread.title == "New Chat" || thread.title == thread.mode.displayName)) {
                db.updateThread(threadId, title = newTitle.trim(), touch = false)
                _threads.value = db.getAllThreads()
            }
        }

        addMessage(
            sender = Sender.BOT,
            text = result.reply,
            threadId = threadId,
            linkedTaskIds = linkedIds.distinct(),
            savedMemories = savedMemTexts
        )
    }

    fun setTimerState(state: ActiveTimerState) {
        if (state.isRunning) {
            prefs.saveActiveTimer(state)
        } else {
            prefs.clearActiveTimer()
        }
        _timerState.value = state
    }

    companion object {
        private const val PAGE_SIZE = 60
        private const val MAX_IN_MEMORY_MESSAGES = 180

        @Volatile
        private var instance: AppRepository? = null

        fun get(context: Context): AppRepository {
            return instance ?: synchronized(this) {
                instance ?: AppRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
