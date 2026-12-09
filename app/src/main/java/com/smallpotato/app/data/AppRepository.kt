package com.smallpotato.app.data

import android.content.Context
import com.smallpotato.app.ai.BrainResult
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.notifications.ReminderScheduler
import com.smallpotato.app.widget.SmallPotatoWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppRepository(private val appContext: Context) {
    val db = SmallPotatoDb(appContext)
    val prefs = PrefsStore(appContext)

    private val _tasks = MutableStateFlow(db.getAllTasks())
    val tasks: StateFlow<List<TaskItem>> = _tasks.asStateFlow()

    private val _memories = MutableStateFlow(db.getAllMemories())
    val memories: StateFlow<List<MemoryItem>> = _memories.asStateFlow()

    private val _messages = MutableStateFlow(db.getMessages())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _settings = MutableStateFlow(prefs.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _timerState = MutableStateFlow(prefs.loadActiveTimer())
    val timerState: StateFlow<ActiveTimerState> = _timerState.asStateFlow()

    fun refreshAll() {
        _tasks.value = db.getAllTasks()
        _memories.value = db.getAllMemories()
        _messages.value = db.getMessages()
        _settings.value = prefs.loadSettings()
        _timerState.value = prefs.loadActiveTimer()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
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
    }

    fun deleteTask(taskId: Long) {
        ReminderScheduler.cancelTaskReminders(appContext, taskId)
        db.deleteTask(taskId)
        _tasks.value = db.getAllTasks()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
    }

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

    fun addMessage(
        sender: Sender,
        text: String,
        linkedTaskIds: List<Long> = emptyList(),
        savedMemories: List<String> = emptyList()
    ): ChatMessage {
        val msg = ChatMessage(
            sender = sender,
            text = text,
            createdAtMillis = System.currentTimeMillis(),
            linkedTaskIds = linkedTaskIds,
            savedMemories = savedMemories
        )
        val id = db.insertMessage(msg)
        val saved = msg.copy(id = id)
        _messages.value = db.getMessages()
        return saved
    }

    fun clearChat() {
        db.clearChatHistory()
        _messages.value = db.getMessages()
    }

    /** Applies all side-effects returned by the AI/offline brain and saves the bot's reply. */
    fun applyBrainResult(result: BrainResult) {
        result.setEnergyMode?.let { setEnergyMode(it) }
        result.switchedToModel?.let { newModel ->
            updateSettings { it.copy(geminiModel = newModel) }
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
                    repeatDaily = draft.repeatDaily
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
                    deepWarmupSent = if (upd.remindAtMillis != null) false else existing.deepWarmupSent,
                    deepHalfwaySent = if (upd.remindAtMillis != null) false else existing.deepHalfwaySent
                )
                updateTask(updated)
                linkedIds.add(updated.id)
            }
        }

        result.completeTaskIds.forEach { markTaskStatus(it, TaskStatus.DONE) }
        result.dropTaskIds.forEach { markTaskStatus(it, TaskStatus.DROPPED) }

        addMessage(Sender.BOT, result.reply, linkedIds.distinct(), savedMemTexts)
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
        @Volatile
        private var instance: AppRepository? = null

        fun get(context: Context): AppRepository {
            return instance ?: synchronized(this) {
                instance ?: AppRepository(context.applicationContext).also { instance = it }
            }
        }
    }
}
