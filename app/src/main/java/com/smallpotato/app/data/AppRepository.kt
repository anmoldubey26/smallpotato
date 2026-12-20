package com.smallpotato.app.data

import android.content.Context
import com.smallpotato.app.ai.BrainResult
import com.smallpotato.app.ai.BrainSortPlan
import com.smallpotato.app.ai.BubbleCommandResult
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BehaviorMetrics
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.ChatThread
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LifeShelf
import com.smallpotato.app.model.LoudAlarmItem
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.ParkedThought
import com.smallpotato.app.model.PredictiveChip
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.SprintRule
import com.smallpotato.app.model.TaskBucket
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

    private val _shelves = MutableStateFlow(db.getAllShelves())
    val shelves: StateFlow<List<LifeShelf>> = _shelves.asStateFlow()

    private val _parkedThoughts = MutableStateFlow(db.getUnsortedParkedThoughts())
    val parkedThoughts: StateFlow<List<ParkedThought>> = _parkedThoughts.asStateFlow()

    private val _sprints = MutableStateFlow(loadAndCleanSprints())
    val sprints: StateFlow<List<SprintRule>> = _sprints.asStateFlow()

    private val _dismissedChipsToday = MutableStateFlow(prefs.getDismissedChipsToday())

    private val _predictiveChips = MutableStateFlow<List<PredictiveChip>>(emptyList())
    val predictiveChips: StateFlow<List<PredictiveChip>> = _predictiveChips.asStateFlow()

    private val _behaviorMetrics = MutableStateFlow(prefs.loadBehaviorMetrics())
    val behaviorMetrics: StateFlow<BehaviorMetrics> = _behaviorMetrics.asStateFlow()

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

    init {
        rolloverPastIncompleteTasks()
        rebuildPredictiveChips()
        ReminderScheduler.reschedulePeriodicAlarms(appContext)
    }

    private fun resolveInitialThreadId(): Long {
        val saved = prefs.getCurrentThreadId()
        val all = db.getAllThreads()
        return if (all.any { it.id == saved }) saved else (all.firstOrNull()?.id ?: 1L)
    }

    fun refreshAll() {
        rolloverIncompleteTasksToToday(appContext, db, _settings.value)
        _threads.value = db.getAllThreads()
        val tid = resolveInitialThreadId()
        _currentThreadId.value = tid
        _tasks.value = db.getAllTasks()
        _memories.value = db.getAllMemories()
        _alarms.value = db.getAllAlarms()
        _shelves.value = db.getAllShelves()
        _parkedThoughts.value = db.getUnsortedParkedThoughts()
        _sprints.value = loadAndCleanSprints()
        _dismissedChipsToday.value = prefs.getDismissedChipsToday()
        val loaded = db.getRecentMessages(tid, PAGE_SIZE)
        _messages.value = loaded
        _hasOlderMessages.value = db.getMessageCount(tid) > loaded.size
        _settings.value = prefs.loadSettings()
        _patternProfile.value = prefs.loadPatternProfile()
        _behaviorMetrics.value = prefs.loadBehaviorMetrics()
        _tokenUsage.value = prefs.loadTokenUsageStats()
        _timerState.value = prefs.loadActiveTimer()
        rebuildPredictiveChips()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
    }

    fun rolloverPastIncompleteTasks() {
        if (rolloverIncompleteTasksToToday(appContext, db, _settings.value)) {
            _tasks.value = db.getAllTasks()
            rebuildPredictiveChips()
            SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
        }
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

    fun renameThread(threadId: Long, newTitle: String) {
        val clean = newTitle.trim().take(50)
        if (clean.isEmpty()) return
        db.updateThread(threadId, title = clean, touch = false)
        _threads.value = db.getAllThreads()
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
        val resolvedShelfId = task.shelfId ?: defaultShelfIdFor(task.bucket, task.repeatDaily)
        val toInsert = task.copy(shelfId = resolvedShelfId)
        val newId = db.insertTask(toInsert)
        val saved = toInsert.copy(id = newId)
        ReminderScheduler.scheduleTaskReminders(appContext, saved, _settings.value)
        _tasks.value = db.getAllTasks()
        rebuildPredictiveChips()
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
        rebuildPredictiveChips()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
    }

    fun markTaskStatus(taskId: Long, status: TaskStatus, skipReason: String = "") {
        val existing = db.getTaskById(taskId) ?: return
        val updated = existing.copy(
            status = status,
            skipReasonTag = if (skipReason.isNotBlank()) skipReason else existing.skipReasonTag,
            completedAtMillis = if (status == TaskStatus.DONE) System.currentTimeMillis() else null
        )
        updateTask(updated)
        if (status == TaskStatus.DONE) {
            recordTaskCompletion()
            db.archiveMemoriesByTaskId(taskId)
            _memories.value = db.getAllMemories()
            existing.sprintId?.let { sid ->
                db.updateSprintStats(sid, completedDelta = 1)
                _sprints.value = loadAndCleanSprints()
            }
        } else if (status == TaskStatus.DROPPED) {
            db.archiveMemoriesByTaskId(taskId)
            _memories.value = db.getAllMemories()
            existing.sprintId?.let { sid ->
                db.updateSprintStats(sid, missedDelta = 1)
                _sprints.value = loadAndCleanSprints()
            }
            if (skipReason.isNotBlank()) recordSkipReasonOnly(skipReason)
        }
    }

    fun recordSnooze(taskId: Long, skipReason: String = "") {
        val existing = db.getTaskById(taskId) ?: return
        val current = _patternProfile.value
        val nextProfile = current.copy(totalSnoozed = current.totalSnoozed + 1)
        prefs.savePatternProfile(nextProfile)
        _patternProfile.value = nextProfile

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val bh = _behaviorMetrics.value
        val nextSnoozeHrs = bh.snoozedByHour.toMutableMap().apply { put(hour, (get(hour) ?: 0) + 1) }
        val nextReasons = bh.skipReasons.toMutableMap()
        if (skipReason.isNotBlank()) {
            nextReasons[skipReason] = (nextReasons[skipReason] ?: 0) + 1
        }
        val nextBh = bh.copy(snoozedByHour = nextSnoozeHrs, skipReasons = nextReasons)
        prefs.saveBehaviorMetrics(nextBh)
        _behaviorMetrics.value = nextBh

        existing.sprintId?.let { sid ->
            db.updateSprintStats(sid, missedDelta = 1)
            _sprints.value = loadAndCleanSprints()
        }

        updateTask(
            existing.copy(
                snoozeCount = existing.snoozeCount + 1,
                skipReasonTag = if (skipReason.isNotBlank()) skipReason else existing.skipReasonTag
            )
        )
    }

    private fun recordSkipReasonOnly(reason: String) {
        val bh = _behaviorMetrics.value
        val nextReasons = bh.skipReasons.toMutableMap().apply { put(reason, (get(reason) ?: 0) + 1) }
        val nextBh = bh.copy(skipReasons = nextReasons)
        prefs.saveBehaviorMetrics(nextBh)
        _behaviorMetrics.value = nextBh
    }

    fun deleteTask(taskId: Long) {
        ReminderScheduler.cancelTaskReminders(appContext, taskId)
        db.deleteTask(taskId)
        _tasks.value = db.getAllTasks()
        rebuildPredictiveChips()
        SmallPotatoWidgetProvider.refreshAllWidgets(appContext)
    }

    // ---- Shelves, Brain Park & Sprints ----

    private fun defaultShelfIdFor(bucket: TaskBucket, repeatDaily: Boolean): Long {
        val all = _shelves.value.ifEmpty { db.getAllShelves() }
        if (repeatDaily) {
            return all.firstOrNull { it.isDailyRoutineShelf }?.id ?: all.firstOrNull()?.id ?: 1L
        }
        if (bucket == TaskBucket.IDEA_VAULT) {
            return all.firstOrNull { it.name.contains("Idea", ignoreCase = true) || it.isQuiet }?.id
                ?: all.firstOrNull()?.id ?: 1L
        }
        return all.firstOrNull()?.id ?: 1L
    }

    fun createShelf(name: String, emoji: String = "📌", aiRule: String = "", isQuiet: Boolean = false): Long {
        val clean = name.trim()
        if (clean.isEmpty()) return 1L
        val id = db.insertShelf(
            LifeShelf(
                name = clean,
                emoji = emoji.ifBlank { "📌" },
                aiRule = aiRule.trim(),
                isQuiet = isQuiet
            )
        )
        _shelves.value = db.getAllShelves()
        return id
    }

    fun updateShelf(shelf: LifeShelf) {
        db.updateShelf(shelf)
        _shelves.value = db.getAllShelves()
    }

    fun deleteShelf(shelfId: Long) {
        db.deleteShelfSafely(shelfId)
        _shelves.value = db.getAllShelves()
        _tasks.value = db.getAllTasks()
        _sprints.value = loadAndCleanSprints()
        rebuildPredictiveChips()
    }

    fun moveTaskToShelf(taskId: Long, targetShelfId: Long) {
        val existing = db.getTaskById(taskId) ?: return
        updateTask(existing.copy(shelfId = targetShelfId))
    }

    fun setDailyHighlight(taskId: Long) {
        val target = db.getTaskById(taskId) ?: return
        db.clearDailyHighlights()
        val firstShelf = _shelves.value.firstOrNull { !it.isQuiet }?.id ?: 1L
        updateTask(target.copy(isDailyHighlight = true, shelfId = target.shelfId ?: firstShelf, status = TaskStatus.ACTIVE))
    }

    fun clearDailyHighlight(taskId: Long) {
        val target = db.getTaskById(taskId) ?: return
        updateTask(target.copy(isDailyHighlight = false))
    }

    fun addParkedThought(rawText: String) {
        val clean = rawText.trim()
        if (clean.isEmpty()) return
        db.insertParkedThought(clean)
        _parkedThoughts.value = db.getUnsortedParkedThoughts()
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val bh = _behaviorMetrics.value
        val nextParked = bh.parkedByHour.toMutableMap().apply { put(hour, (get(hour) ?: 0) + 1) }
        val nextBh = bh.copy(parkedByHour = nextParked)
        prefs.saveBehaviorMetrics(nextBh)
        _behaviorMetrics.value = nextBh
    }

    fun deleteParkedThought(thoughtId: Long) {
        db.deleteParkedThought(thoughtId)
        _parkedThoughts.value = db.getUnsortedParkedThoughts()
    }

    fun addSprintRule(
        groupName: String,
        taskTitle: String,
        shelfId: Long,
        bucket: TaskBucket = TaskBucket.DEEP_TASK,
        category: String = "Study",
        estimatedMinutes: Int = 60,
        durationDays: Int? = null
    ): Long {
        val now = System.currentTimeMillis()
        val expires = durationDays?.takeIf { it > 0 }?.let { now + it.toLong() * 24L * 3600_000L }
        val id = db.insertSprintRule(
            SprintRule(
                groupName = groupName.ifBlank { if (expires != null) "Sprint" else "Daily Routine" },
                taskTitle = taskTitle.trim(),
                shelfId = shelfId,
                bucket = bucket,
                category = category,
                estimatedMinutes = estimatedMinutes,
                startDayMillis = now,
                expiresAtMillis = expires,
                isActive = true
            )
        )
        _sprints.value = loadAndCleanSprints()
        rebuildPredictiveChips()
        return id
    }

    fun deleteSprintRule(sprintId: Long) {
        db.deleteSprintRule(sprintId)
        _sprints.value = loadAndCleanSprints()
        rebuildPredictiveChips()
    }

    fun applyPredictiveChip(chip: PredictiveChip, customMinutes: Int? = null) {
        val mins = (customMinutes ?: chip.estimatedMinutes).coerceIn(1, 480)
        val suffix = if (chip.isMiniRescue) " (Mini 5m 🌱)" else ""
        addTask(
            TaskItem(
                title = chip.taskTitle + suffix,
                bucket = if (chip.isMiniRescue) TaskBucket.MICRO_SPARK else chip.bucket,
                shelfId = chip.shelfId,
                category = chip.category,
                estimatedMinutes = mins,
                sprintId = chip.sprintId,
                repeatDaily = false
            )
        )
        _dismissedChipsToday.value = prefs.dismissChipForToday(chip.id)
        recordLocalTokenSave()
        rebuildPredictiveChips()
    }

    fun dismissPredictiveChip(chipId: String) {
        _dismissedChipsToday.value = prefs.dismissChipForToday(chipId)
        rebuildPredictiveChips()
    }

    private fun loadAndCleanSprints(): List<SprintRule> {
        val now = System.currentTimeMillis()
        val all = db.getAllSprints()
        all.forEach { r ->
            if (r.isActive && r.expiresAtMillis != null && r.expiresAtMillis <= now) {
                db.updateSprintStats(r.id, isActive = false)
            }
        }
        return db.getAllSprints()
    }

    private fun rebuildPredictiveChips() {
        val now = System.currentTimeMillis()
        val startOfDayCal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val todayStart = startOfDayCal.timeInMillis
        val dismissed = _dismissedChipsToday.value
        val activeOrDoneToday = _tasks.value.filter {
            it.status == TaskStatus.ACTIVE || it.createdAtMillis >= todayStart
        }

        val chips = mutableListOf<PredictiveChip>()
        val activeSprints = _sprints.value.filter {
            it.isActive && (it.expiresAtMillis == null || it.expiresAtMillis > now)
        }

        for (r in activeSprints) {
            val baseChipId = "sprint_${r.id}"
            val miniChipId = "sprint_mini_${r.id}"
            val alreadyInToday = activeOrDoneToday.any {
                it.sprintId == r.id || it.title.equals(r.taskTitle, ignoreCase = true)
            }
            if (alreadyInToday) continue

            val badge = r.expiresAtMillis?.let { exp ->
                val dayNum = (((now - r.startDayMillis) / 86_400_000L).toInt() + 1).coerceAtLeast(1)
                val totalDays = (((exp - r.startDayMillis) / 86_400_000L).toInt()).coerceAtLeast(dayNum)
                "Day $dayNum/$totalDays"
            } ?: "Daily"

            if (!dismissed.contains(baseChipId)) {
                chips.add(
                    PredictiveChip(
                        id = baseChipId,
                        sprintId = r.id,
                        label = "${r.taskTitle} (${r.estimatedMinutes}m)",
                        taskTitle = r.taskTitle,
                        shelfId = r.shelfId,
                        bucket = r.bucket,
                        category = r.category,
                        estimatedMinutes = r.estimatedMinutes,
                        isMiniRescue = false,
                        badgeText = badge
                    )
                )
            }

            val isStruggling = r.missedCount >= 2 && r.missedCount >= r.completedCount
            if (isStruggling && r.estimatedMinutes >= 15 && !dismissed.contains(miniChipId)) {
                chips.add(
                    PredictiveChip(
                        id = miniChipId,
                        sprintId = r.id,
                        label = "Mini ${r.taskTitle} (5m) 🌱",
                        taskTitle = r.taskTitle,
                        shelfId = r.shelfId,
                        bucket = TaskBucket.MICRO_SPARK,
                        category = r.category,
                        estimatedMinutes = 5,
                        isMiniRescue = true,
                        badgeText = "Rescue"
                    )
                )
            }
        }

        // Also offer repeating daily routine tasks that got dropped/completed earlier if not active now
        val routineTemplates = _tasks.value.filter { it.repeatDaily }.distinctBy { it.title.lowercase() }
        for (rt in routineTemplates) {
            val cid = "routine_${rt.id}"
            val isAlreadyActive = _tasks.value.any {
                it.status == TaskStatus.ACTIVE && it.title.equals(rt.title, ignoreCase = true)
            }
            if (isAlreadyActive || dismissed.contains(cid)) continue
            if (activeSprints.any { it.taskTitle.equals(rt.title, ignoreCase = true) }) continue

            chips.add(
                PredictiveChip(
                    id = cid,
                    sprintId = rt.sprintId,
                    label = "${rt.title} (${rt.estimatedMinutes}m)",
                    taskTitle = rt.title,
                    shelfId = rt.shelfId ?: 2L,
                    bucket = rt.bucket,
                    category = rt.category,
                    estimatedMinutes = rt.estimatedMinutes,
                    badgeText = "Routine"
                )
            )
            if (rt.snoozeCount >= 2 && !dismissed.contains("routine_mini_${rt.id}")) {
                chips.add(
                    PredictiveChip(
                        id = "routine_mini_${rt.id}",
                        sprintId = rt.sprintId,
                        label = "Mini ${rt.title} (5m) 🌱",
                        taskTitle = rt.title,
                        shelfId = rt.shelfId ?: 2L,
                        bucket = TaskBucket.MICRO_SPARK,
                        category = rt.category,
                        estimatedMinutes = 5,
                        isMiniRescue = true,
                        badgeText = "Rescue"
                    )
                )
            }
        }
        _predictiveChips.value = chips.take(12)
    }

    fun applyBubbleCommandResult(cmd: BubbleCommandResult) {
        if (cmd.savedByLocal) recordLocalTokenSave()
        else if (!cmd.usedFallback) recordApiUsage(cmd.promptTokens, cmd.outputTokens, cmd.cachedTokens)

        cmd.setEnergyMode?.let { setEnergyMode(it) }
        cmd.setPersonality?.let { p -> updateSettings { it.copy(personality = p) } }

        val currentShelves = _shelves.value.toMutableList()
        cmd.shelfActions.forEach { act ->
            when (act.action.uppercase()) {
                "CREATE" -> {
                    val nm = act.name?.trim().orEmpty()
                    if (nm.isNotEmpty()) {
                        val id = db.insertShelf(
                            LifeShelf(
                                name = nm,
                                emoji = act.emoji ?: "📌",
                                aiRule = act.aiRule ?: "",
                                isQuiet = act.isQuiet ?: false
                            )
                        )
                        currentShelves.add(LifeShelf(id, nm, act.emoji ?: "📌", act.aiRule ?: "", act.isQuiet ?: false))
                    }
                }
                "DELETE" -> {
                    val target = act.shelfId?.let { id -> currentShelves.firstOrNull { it.id == id } }
                        ?: act.name?.let { nm -> currentShelves.firstOrNull { it.name.equals(nm, true) } }
                    if (target != null && currentShelves.size > 1) {
                        db.deleteShelfSafely(target.id)
                    }
                }
                "RENAME", "UPDATE_RULE", "TOGGLE_QUIET" -> {
                    val target = act.shelfId?.let { id -> db.getAllShelves().firstOrNull { it.id == id } }
                        ?: act.name?.let { nm -> db.getAllShelves().firstOrNull { it.name.equals(nm, true) } }
                    if (target != null) {
                        db.updateShelf(
                            target.copy(
                                name = if (act.action.equals("RENAME", true) && !act.name.isNullOrBlank()) act.name.trim() else target.name,
                                emoji = act.emoji ?: target.emoji,
                                aiRule = act.aiRule ?: target.aiRule,
                                isQuiet = act.isQuiet ?: target.isQuiet
                            )
                        )
                    }
                }
            }
        }
        _shelves.value = db.getAllShelves()

        val refreshedShelves = _shelves.value
        cmd.moveTasks.forEach { mv ->
            val destShelfId = mv.targetShelfId
                ?: mv.targetShelfName?.let { nm -> refreshedShelves.firstOrNull { it.name.equals(nm, true) }?.id }
            if (destShelfId != null) {
                moveTaskToShelf(mv.taskId, destShelfId)
            }
        }

        cmd.sprintsToCreate.forEach { sp ->
            val shelfId = sp.shelfName?.let { nm -> refreshedShelves.firstOrNull { it.name.equals(nm, true) }?.id }
                ?: refreshedShelves.firstOrNull()?.id ?: 1L
            addSprintRule(
                groupName = sp.groupName,
                taskTitle = sp.taskTitle,
                shelfId = shelfId,
                bucket = if (sp.estimatedMinutes >= 20) TaskBucket.DEEP_TASK else TaskBucket.MICRO_SPARK,
                category = sp.category,
                estimatedMinutes = sp.estimatedMinutes,
                durationDays = sp.durationDays
            )
        }

        cmd.tasksToCreate.forEach { draft ->
            val saved = addTask(
                TaskItem(
                    title = draft.title,
                    details = draft.details,
                    bucket = draft.bucket,
                    category = draft.category,
                    estimatedMinutes = draft.estimatedMinutes,
                    remindAtMillis = draft.remindAtMillis,
                    repeatDaily = draft.repeatDaily,
                    isCritical = draft.isCritical,
                    isDailyHighlight = cmd.highlightTitle?.equals(draft.title, ignoreCase = true) == true
                )
            )
            if (cmd.highlightTitle != null && saved.title.equals(cmd.highlightTitle, ignoreCase = true)) {
                setDailyHighlight(saved.id)
            }
        }

        if (!cmd.highlightTitle.isNullOrBlank() && cmd.tasksToCreate.none { it.title.equals(cmd.highlightTitle, true) }) {
            val match = _tasks.value.firstOrNull { it.status == TaskStatus.ACTIVE && it.title.contains(cmd.highlightTitle, ignoreCase = true) }
            if (match != null) {
                setDailyHighlight(match.id)
            } else {
                val created = addTask(
                    TaskItem(
                        title = cmd.highlightTitle.trim(),
                        bucket = TaskBucket.DEEP_TASK,
                        shelfId = refreshedShelves.firstOrNull()?.id ?: 1L,
                        isCritical = true,
                        isDailyHighlight = true
                    )
                )
                setDailyHighlight(created.id)
            }
        }

        _tasks.value = db.getAllTasks()
        rebuildPredictiveChips()
    }

    fun applyBrainSortPlan(plan: BrainSortPlan) {
        if (!plan.usedFallback) {
            recordApiUsage(plan.promptTokens, plan.outputTokens, plan.cachedTokens)
        }

        // Create any AI-proposed new shelves first
        val shelfNameToId = _shelves.value.associate { it.name.lowercase() to it.id }.toMutableMap()
        plan.suggestedShelves.filter { it.action.equals("CREATE", true) }.forEach { sa ->
            val nm = sa.name?.trim().orEmpty()
            if (nm.isNotEmpty() && !shelfNameToId.containsKey(nm.lowercase())) {
                val id = createShelf(nm, sa.emoji ?: "📌", sa.aiRule ?: "", sa.isQuiet ?: true)
                shelfNameToId[nm.lowercase()] = id
            }
        }

        val sortedThoughtIds = mutableListOf<Long>()
        plan.proposedTasks.filter { it.selected }.forEach { pt ->
            var shelfId = pt.targetShelfId
            if (shelfId == null && !pt.suggestedNewShelfName.isNullOrBlank()) {
                val key = pt.suggestedNewShelfName.trim().lowercase()
                shelfId = shelfNameToId[key] ?: createShelf(
                    name = pt.suggestedNewShelfName.trim(),
                    emoji = pt.suggestedNewShelfEmoji,
                    aiRule = pt.suggestedNewShelfRule,
                    isQuiet = true
                ).also { shelfNameToId[key] = it }
            }
            addTask(
                TaskItem(
                    title = pt.title,
                    details = pt.details,
                    bucket = pt.bucket,
                    shelfId = shelfId ?: defaultShelfIdFor(pt.bucket, pt.repeatDaily),
                    category = pt.category,
                    estimatedMinutes = pt.estimatedMinutes,
                    remindAtMillis = pt.remindAtMillis,
                    wakeUpAtMillis = pt.wakeUpAtMillis,
                    repeatDaily = pt.repeatDaily,
                    isCritical = pt.isCritical
                )
            )
            if (pt.sourceThoughtId > 0L) sortedThoughtIds.add(pt.sourceThoughtId)
        }

        plan.proposedMemories.filter { it.selected }.forEach { pm ->
            addMemory(pm.content, pm.tag)
            if (pm.sourceThoughtId > 0L) sortedThoughtIds.add(pm.sourceThoughtId)
        }

        plan.updatedTaskIds.forEach { upd ->
            db.getTaskById(upd.id)?.let { existing ->
                updateTask(
                    existing.copy(
                        details = upd.details ?: existing.details,
                        remindAtMillis = upd.remindAtMillis ?: existing.remindAtMillis,
                        repeatDaily = upd.repeatDaily ?: existing.repeatDaily,
                        isCritical = upd.isCritical ?: existing.isCritical
                    )
                )
            }
        }

        sortedThoughtIds.addAll(plan.discardedThoughtIds.filter { it > 0L })
        if (sortedThoughtIds.isNotEmpty()) {
            db.markThoughtsSorted(sortedThoughtIds.distinct())
        }
        _parkedThoughts.value = db.getUnsortedParkedThoughts()
        _shelves.value = db.getAllShelves()
        _tasks.value = db.getAllTasks()
        rebuildPredictiveChips()
    }

    fun savePrivateBehaviorReport(reportText: String) {
        val bh = _behaviorMetrics.value
        val next = bh.copy(
            lastPrivateReport = reportText.trim(),
            lastReportGeneratedAtMillis = System.currentTimeMillis()
        )
        prefs.saveBehaviorMetrics(next)
        _behaviorMetrics.value = next
    }

    fun buildPrivacySafeMetricsSummary(): String {
        val s = _settings.value
        val pat = _patternProfile.value
        val bh = _behaviorMetrics.value
        val shelvesNow = _shelves.value
        val tasksNow = _tasks.value
        val sprintsNow = _sprints.value

        fun topHours(map: Map<Int, Int>): String = map.entries
            .sortedByDescending { it.value }
            .take(4)
            .joinToString(", ") { "${it.key}:00(${it.value}x)" }
            .ifBlank { "none yet" }

        val shelfLoad = shelvesNow.joinToString(", ") { sh ->
            val count = tasksNow.count { it.status == TaskStatus.ACTIVE && it.shelfId == sh.id }
            "${sh.name}(active=$count,quiet=${sh.isQuiet})"
        }
        val sprintStats = sprintsNow.take(8).joinToString("; ") { sp ->
            "${sp.groupName}:${sp.category} ${sp.estimatedMinutes}m done=${sp.completedCount} missed=${sp.missedCount}"
        }.ifBlank { "none" }
        val reasons = bh.skipReasons.entries.joinToString(", ") { "${it.key}=${it.value}" }.ifBlank { "none" }

        return """
            Metrics Snapshot (Privacy-Safe, No Personal Chat Logs):
            - Completed tasks: ${pat.totalCompleted} | Snoozed: ${pat.totalSnoozed}
            - Peak completion hours: ${topHours(bh.completedByHour)}
            - Peak snooze hours: ${topHours(bh.snoozedByHour)}
            - Peak distraction/Brain-Park hours: ${topHours(bh.parkedByHour)}
            - Active chat hours: ${topHours(pat.activeHourCounts)}
            - Self-tagged skip reasons: $reasons
            - Sprints & routines performance: $sprintStats
            - Shelves count=${shelvesNow.size}: $shelfLoad
            - Settings: Energy=${s.energyMode.name}, Personality=${s.personality.name}, Aggressive=${s.aggressiveLevel.name}(${s.aggressiveIntervalMinutes}m), AutoSort=${s.autoApplyBrainSort}
        """.trimIndent()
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

    fun addMemory(
        content: String,
        tag: String = "Observation",
        validForDayKey: String? = null,
        linkedTaskId: Long? = null
    ): MemoryItem {
        val clean = content.trim()
        val low = clean.lowercase()
        val isMetaJunk = low.contains("organized all current tasks") ||
            low.contains("clean backup and continuity") ||
            low == "which model are you"
        if (clean.isEmpty() || isMetaJunk) {
            return MemoryItem(content = clean, tag = tag)
        }
        val inferredDayKey = validForDayKey ?: if (isEphemeralDailyObservation(low)) todayDayKey() else null
        val mem = MemoryItem(
            content = clean,
            tag = tag.trim().ifEmpty { "Observation" },
            validForDayKey = inferredDayKey,
            linkedTaskId = linkedTaskId
        )
        val id = db.insertMemory(mem)
        _memories.value = db.getAllMemories()
        return mem.copy(id = id)
    }

    private fun isEphemeralDailyObservation(lower: String): Boolean {
        return lower.contains("steps today") ||
            lower.contains("000 steps") ||
            lower.contains("woke up around") ||
            lower.contains("just woke up") ||
            lower.contains("today's step") ||
            lower.contains("achieved only ")
    }

    private fun todayDayKey(): String {
        return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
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

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val bh = _behaviorMetrics.value
        val nextComp = bh.completedByHour.toMutableMap().apply { put(hour, (get(hour) ?: 0) + 1) }
        val nextBh = bh.copy(completedByHour = nextComp)
        prefs.saveBehaviorMetrics(nextBh)
        _behaviorMetrics.value = nextBh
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
        if (!result.setCustomInstructions.isNullOrBlank()) {
            updateSettings { it.copy(customInstructions = result.setCustomInstructions.trim()) }
        }

        if (result.archiveMemoryIds.isNotEmpty() || result.forgetTopics.isNotEmpty()) {
            result.archiveMemoryIds.forEach { db.archiveMemory(it) }
            result.forgetTopics.forEach { db.archiveMemoriesMatchingTopic(it) }
            _memories.value = db.getAllMemories()
        }

        val todayKey = todayDayKey()
        val savedMemTexts = result.memoriesToSave.mapNotNull { mem ->
            val dayKey = if (mem.dailyOnly) todayKey else null
            val savedMem = addMemory(
                content = mem.content,
                tag = mem.tag,
                validForDayKey = dayKey,
                linkedTaskId = mem.linkedTaskId
            )
            if (savedMem.id > 0L) savedMem.content else null
        }

        val linkedIds = mutableListOf<Long>()
        val currentShelves = _shelves.value
        result.tasksToCreate.forEach { draft ->
            val resolvedShelfId = draft.targetShelfId ?: draft.targetShelfName?.let { nm ->
                currentShelves.firstOrNull {
                    it.name.equals(nm, ignoreCase = true) || it.name.contains(nm, ignoreCase = true)
                }?.id
            }
            val resolvedRemindAt = draft.remindInMinutes?.let { System.currentTimeMillis() + it * 60_000L }
                ?: draft.remindAtMillis
            val saved = addTask(
                TaskItem(
                    title = draft.title,
                    details = draft.details,
                    bucket = draft.bucket,
                    shelfId = resolvedShelfId,
                    category = draft.category,
                    estimatedMinutes = draft.estimatedMinutes,
                    remindAtMillis = resolvedRemindAt,
                    repeatDaily = draft.repeatDaily,
                    isCritical = draft.isCritical,
                    sourceThreadId = threadId
                )
            )
            linkedIds.add(saved.id)
        }

        result.tasksToUpdate.forEach { upd ->
            db.getTaskById(upd.id)?.let { existing ->
                val resolvedRemindAt = upd.remindInMinutes?.let { System.currentTimeMillis() + it * 60_000L }
                    ?: upd.remindAtMillis
                val remindChanged = resolvedRemindAt != null
                val updated = existing.copy(
                    title = upd.title ?: existing.title,
                    details = upd.details ?: existing.details,
                    bucket = upd.bucket ?: existing.bucket,
                    category = upd.category ?: existing.category,
                    estimatedMinutes = upd.estimatedMinutes ?: existing.estimatedMinutes,
                    remindAtMillis = resolvedRemindAt ?: existing.remindAtMillis,
                    repeatDaily = upd.repeatDaily ?: existing.repeatDaily,
                    isCritical = upd.isCritical ?: existing.isCritical,
                    lastNudgedAtMillis = if (remindChanged) null else existing.lastNudgedAtMillis,
                    deepWarmupSent = if (remindChanged) false else existing.deepWarmupSent,
                    deepHalfwaySent = if (remindChanged) false else existing.deepHalfwaySent
                )
                updateTask(updated)
                linkedIds.add(updated.id)
            }
        }

        result.completeTaskIds.forEach { id ->
            markTaskStatus(id, TaskStatus.DONE)
            linkedIds.add(id)
        }
        result.dropTaskIds.forEach { id ->
            markTaskStatus(id, TaskStatus.DROPPED)
            linkedIds.add(id)
        }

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

        val falseCompletionClaim = result.completeTaskIds.isEmpty() && result.dropTaskIds.isEmpty() &&
            FALSE_COMPLETION_CLAIM_REGEX.containsMatchIn(result.reply)
        val finalReply = if (falseCompletionClaim) {
            "${result.reply}\n\n⚠️ (Heads-up: no task was actually marked Done in the database—tap Done on the card or tell me the exact task name to mark it.)"
        } else {
            result.reply
        }

        addMessage(
            sender = Sender.BOT,
            text = finalReply,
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
        private val FALSE_COMPLETION_CLAIM_REGEX = Regex(
            "\\b(?:i['’]?(?:ve|ll)|have|is)?\\s*(?:marked|ticked|checked)\\b.{0,45}\\b(?:done|completed|complete|off)\\b",
            RegexOption.IGNORE_CASE
        )

        @Volatile
        private var instance: AppRepository? = null

        fun get(context: Context): AppRepository {
            return instance ?: synchronized(this) {
                instance ?: AppRepository(context.applicationContext).also { instance = it }
            }
        }

        /**
         * Rolls any incomplete (ACTIVE) task whose scheduled date is from a previous calendar day
         * forward to today at the same time-of-day, updating in-place with zero duplicates.
         */
        fun rolloverIncompleteTasksToToday(
            context: Context,
            db: SmallPotatoDb,
            settings: AppSettings
        ): Boolean {
            val todayStart = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startOfTodayMillis = todayStart.timeInMillis
            var changed = false

            for (task in db.getActiveTasks()) {
                val oldRemind = task.remindAtMillis
                val oldWake = task.wakeUpAtMillis
                val remindPastDay = oldRemind != null && oldRemind < startOfTodayMillis
                val wakePastDay = oldWake != null && oldWake < startOfTodayMillis
                if (!remindPastDay && !wakePastDay) continue

                val newRemind = if (remindPastDay && oldRemind != null) {
                    if (task.repeatDaily) {
                        shiftMillisToDay(oldRemind, todayStart)
                    } else {
                        // Do not re-arm one-off past reminders every single morning forever; keep task visible untimed
                        null
                    }
                } else {
                    oldRemind
                }
                val newWake = if (wakePastDay && oldWake != null) {
                    null
                } else {
                    oldWake
                }

                val updated = task.copy(
                    status = TaskStatus.ACTIVE,
                    remindAtMillis = newRemind,
                    wakeUpAtMillis = newWake,
                    lastNudgedAtMillis = if (remindPastDay && task.repeatDaily) null else task.lastNudgedAtMillis,
                    deepWarmupSent = if (remindPastDay) false else task.deepWarmupSent,
                    deepHalfwaySent = if (remindPastDay) false else task.deepHalfwaySent
                )
                db.updateTask(updated)
                if (newRemind != null) {
                    ReminderScheduler.scheduleTaskReminders(context, updated, settings)
                } else {
                    ReminderScheduler.cancelTaskReminders(context, updated.id)
                }
                changed = true
            }
            return changed
        }

        private fun shiftMillisToDay(sourceMillis: Long, targetDayCal: Calendar): Long {
            val src = Calendar.getInstance().apply { timeInMillis = sourceMillis }
            return (targetDayCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, src.get(Calendar.HOUR_OF_DAY))
                set(Calendar.MINUTE, src.get(Calendar.MINUTE))
                set(Calendar.SECOND, src.get(Calendar.SECOND))
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        }
    }
}
