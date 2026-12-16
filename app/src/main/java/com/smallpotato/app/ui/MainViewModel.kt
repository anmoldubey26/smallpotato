package com.smallpotato.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.smallpotato.app.ai.AiRouter
import com.smallpotato.app.ai.BrainSortPlan
import com.smallpotato.app.ai.ImageCompressor
import com.smallpotato.app.ai.LocalParser
import com.smallpotato.app.ai.OpenAiCompatClient
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.data.BackupManager
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AiProvider
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LifeShelf
import com.smallpotato.app.model.LoudAlarmItem
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.PredictiveChip
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.notifications.NotificationHelper
import com.smallpotato.app.notifications.ReminderScheduler
import com.smallpotato.app.notifications.TimerForegroundService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class TimerCompletedPrompt(
    val taskId: Long?,
    val title: String,
    val minutes: Int
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = AppRepository.get(application)
    private val appContext get() = getApplication<Application>()

    val threads = repo.threads
    val currentThreadId = repo.currentThreadId
    val tasks: StateFlow<List<TaskItem>> = repo.tasks
    val memories: StateFlow<List<MemoryItem>> = repo.memories
    val alarms: StateFlow<List<LoudAlarmItem>> = repo.alarms
    val shelves = repo.shelves
    val parkedThoughts = repo.parkedThoughts
    val sprints = repo.sprints
    val predictiveChips = repo.predictiveChips
    val behaviorMetrics = repo.behaviorMetrics
    val messages = repo.messages
    val hasOlderMessages = repo.hasOlderMessages
    val settings: StateFlow<AppSettings> = repo.settings
    val patternProfile = repo.patternProfile
    val tokenUsage = repo.tokenUsage
    val timerState: StateFlow<ActiveTimerState> = repo.timerState

    private val _pendingSortPlan = MutableStateFlow<BrainSortPlan?>(null)
    val pendingSortPlan: StateFlow<BrainSortPlan?> = _pendingSortPlan.asStateFlow()

    private val _isBubbleBusy = MutableStateFlow(false)
    val isBubbleBusy: StateFlow<Boolean> = _isBubbleBusy.asStateFlow()

    private val _bubbleLastReply = MutableStateFlow<String?>(null)
    val bubbleLastReply: StateFlow<String?> = _bubbleLastReply.asStateFlow()

    private val _isOrganizing = MutableStateFlow(false)
    val isOrganizing: StateFlow<Boolean> = _isOrganizing.asStateFlow()

    private val _isGeneratingBehaviorReport = MutableStateFlow(false)
    val isGeneratingBehaviorReport: StateFlow<Boolean> = _isGeneratingBehaviorReport.asStateFlow()

    private val _forceShowTutorial = MutableStateFlow(false)
    val forceShowTutorial: StateFlow<Boolean> = _forceShowTutorial.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _streamingReply = MutableStateFlow("")
    val streamingReply: StateFlow<String> = _streamingReply.asStateFlow()

    private val _isTranscribing = MutableStateFlow(false)
    val isTranscribing: StateFlow<Boolean> = _isTranscribing.asStateFlow()

    private val _remainingMillis = MutableStateFlow(0L)
    val remainingMillis: StateFlow<Long> = _remainingMillis.asStateFlow()

    private val _completedPrompt = MutableStateFlow<TimerCompletedPrompt?>(null)
    val completedPrompt: StateFlow<TimerCompletedPrompt?> = _completedPrompt.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _fetchedModelsByProvider = MutableStateFlow<Map<AiProvider, List<String>>>(emptyMap())
    val fetchedModelsByProvider: StateFlow<Map<AiProvider, List<String>>> = _fetchedModelsByProvider.asStateFlow()

    private val _providerTestMessages = MutableStateFlow<Map<AiProvider, String>>(emptyMap())
    val providerTestMessages: StateFlow<Map<AiProvider, String>> = _providerTestMessages.asStateFlow()

    private val _testingProvider = MutableStateFlow<AiProvider?>(null)
    val testingProvider: StateFlow<AiProvider?> = _testingProvider.asStateFlow()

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

        val threadId = repo.currentThreadId.value
        val threadMode = repo.db.getThreadById(threadId)?.mode ?: ChatMode.COMPANION

        repo.recordUserActivityHour()
        repo.addMessage(Sender.USER, text, threadId = threadId)
        _isThinking.value = true
        _streamingReply.value = ""

        viewModelScope.launch {
            try {
                val currentSettings = repo.settings.value
                val pattern = repo.patternProfile.value
                val activeTasks = withContext(Dispatchers.IO) { repo.db.getActiveTasks() }
                val allMemories = withContext(Dispatchers.IO) { repo.db.getAllMemories() }
                val recentMessages = withContext(Dispatchers.IO) { repo.db.getRecentMessages(threadId, 40) }
                val earliestUsers = withContext(Dispatchers.IO) { repo.db.getEarliestUserMessages(threadId, 4) }
                val threadLinkedIds = withContext(Dispatchers.IO) { repo.db.getThreadLinkedTaskIds(threadId) }

                val result = AiRouter.processUserMessageStreaming(
                    userText = text,
                    chatMode = threadMode,
                    settings = currentSettings,
                    patternProfile = pattern,
                    activeTasks = activeTasks,
                    memories = allMemories,
                    recentMessages = recentMessages,
                    shelves = repo.shelves.value,
                    currentThreadId = threadId,
                    threadLinkedTaskIds = threadLinkedIds,
                    earliestUserMessages = earliestUsers,
                    onPartialReply = { partial ->
                        _streamingReply.value = partial
                    }
                )

                _streamingReply.value = ""
                repo.applyBrainResult(result, threadId)

                // Periodically refresh learned user habit summary in background (much less often in Eco mode)
                val synthThreshold = if (repo.settings.value.ecoTokenSaver) 35 else 12
                if (repo.patternProfile.value.messagesSinceLastSynthesis >= synthThreshold) {
                    launch(Dispatchers.IO) {
                        val updatedSummary = AiRouter.synthesizeUserPatternSync(
                            settings = repo.settings.value,
                            currentProfile = repo.patternProfile.value,
                            tasks = repo.db.getAllTasks(),
                            memories = repo.db.getAllMemories(),
                            recentMessages = repo.db.getRecentMessages(threadId, 20)
                        )
                        if (!updatedSummary.isNullOrBlank()) {
                            repo.updateLearnedSummary(updatedSummary, resetCounter = true)
                        }
                    }
                }
            } finally {
                _streamingReply.value = ""
                _isThinking.value = false
            }
        }
    }

    fun transcribeAudioFileAndHandle(audioFile: File, onDraftReady: (String) -> Unit) {
        val groqKey = repo.settings.value.groqApiKey.trim()
        if (groqKey.isBlank()) {
            audioFile.delete()
            _statusBanner.value = "Add a free Groq key in Settings for Whisper voice—or turn Whisper off to use Android mic."
            return
        }
        _isTranscribing.value = true
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                try {
                    OpenAiCompatClient.transcribeAudioWithGroq(groqKey, audioFile)
                } finally {
                    audioFile.delete()
                }
            }
            _isTranscribing.value = false
            res.onSuccess { text ->
                if (repo.settings.value.voiceAutoSend) {
                    sendChatMessage(text)
                } else {
                    onDraftReady(text)
                }
            }.onFailure { err ->
                _statusBanner.value = "Voice note error: ${err.message}"
            }
        }
    }

    fun scanNotebookPhoto(uri: Uri, hint: String = "") {
        if (_isThinking.value) return
        val threadId = repo.currentThreadId.value
        _isThinking.value = true
        _streamingReply.value = "Reading your handwritten notebook page..."
        repo.addMessage(
            Sender.USER,
            if (hint.isBlank()) "📷 Uploaded a notebook photo" else "📷 Notebook photo: $hint",
            threadId = threadId,
            imageNote = "photo"
        )

        viewModelScope.launch {
            try {
                val compressed = withContext(Dispatchers.IO) {
                    try {
                        ImageCompressor.compressUriToBase64Jpeg(appContext, uri)
                    } finally {
                        if (uri.scheme.equals("file", ignoreCase = true)) {
                            uri.path?.let { path ->
                                val f = File(path)
                                val capturedDir = File(appContext.filesDir, "captured")
                                if (f.parentFile?.absolutePath == capturedDir.absolutePath) {
                                    f.delete()
                                }
                            }
                        }
                    }
                }
                if (compressed.isFailure) {
                    repo.addMessage(
                        Sender.BOT,
                        "Couldn't read that photo: ${compressed.exceptionOrNull()?.message ?: "unknown error"}",
                        threadId = threadId
                    )
                    return@launch
                }
                val activeTasks = withContext(Dispatchers.IO) { repo.db.getActiveTasks() }
                val res = AiRouter.analyzeNotebookPhoto(
                    base64Jpeg = compressed.getOrThrow(),
                    captionHint = hint,
                    settings = repo.settings.value,
                    activeTasks = activeTasks
                )
                repo.applyBrainResult(res, threadId)
            } finally {
                _streamingReply.value = ""
                _isThinking.value = false
            }
        }
    }

    fun refreshPatternProfileNow() {
        viewModelScope.launch {
            _statusBanner.value = "Updating what I've learned about your habits..."
            val summary = withContext(Dispatchers.IO) {
                AiRouter.synthesizeUserPatternSync(
                    settings = repo.settings.value,
                    currentProfile = repo.patternProfile.value,
                    tasks = repo.db.getAllTasks(),
                    memories = repo.db.getAllMemories(),
                    recentMessages = repo.db.getRecentMessages(repo.currentThreadId.value, 20)
                )
            }
            if (!summary.isNullOrBlank()) {
                repo.updateLearnedSummary(summary, resetCounter = true)
                _statusBanner.value = "Updated your adaptive profile!"
            } else {
                _statusBanner.value = "Could not reach an online AI model right now."
            }
        }
    }

    fun selectThread(threadId: Long) = repo.selectThread(threadId)

    fun createThread(mode: ChatMode) {
        repo.createThread(mode.displayName, mode)
    }

    fun renameThread(threadId: Long, newTitle: String) = repo.renameThread(threadId, newTitle)

    fun deleteThread(threadId: Long) = repo.deleteThread(threadId)

    fun loadOlderMessages() = repo.loadOlderMessages()

    fun quickAddOffline(
        title: String,
        bucket: TaskBucket,
        category: String,
        minutes: Int,
        remindAtMillis: Long?,
        isCritical: Boolean = false,
        sourceThreadId: Long? = null
    ) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        val saved = repo.addTask(
            TaskItem(
                title = clean,
                bucket = bucket,
                category = category.ifBlank { "General" },
                estimatedMinutes = minutes,
                remindAtMillis = remindAtMillis,
                isCritical = isCritical,
                sourceThreadId = sourceThreadId
            )
        )
        repo.addMessage(
            Sender.BOT,
            "🥔 Added \"${saved.title}\" (${saved.bucket.shortLabel} • ${saved.estimatedMinutes}m).",
            threadId = sourceThreadId ?: repo.currentThreadId.value,
            linkedTaskIds = listOf(saved.id)
        )
    }

    fun requestRandomSparksInChat() {
        val current = repo.settings.value
        val picks = repo.db.getSparkSuggestions(current.energyMode, limit = 3)
        if (picks.isEmpty()) {
            repo.addMessage(
                Sender.BOT,
                "No 10-min sparks saved yet! Tell me 2–3 tiny things you enjoy or snap a photo of your notebook list."
            )
            return
        }
        val listStr = picks.joinToString("\n") { "• ${it.title} (${it.category} • ${it.estimatedMinutes}m)" }
        repo.addMessage(
            Sender.BOT,
            "Got a few minutes? Pick one small potato step:\n\n$listStr",
            linkedTaskIds = picks.map { it.id }
        )
    }

    fun switchPersonality(personality: BotPersonality) {
        repo.updateSettings { it.copy(personality = personality) }
        _statusBanner.value = "Switched to ${personality.displayName}"
    }

    fun toggleEnergyMode() {
        val next = if (repo.settings.value.energyMode == EnergyMode.NORMAL) EnergyMode.LOW_ENERGY else EnergyMode.NORMAL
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

    fun stopTimer() = TimerForegroundService.stopTimer(appContext)
    fun addTimerMinutes(minutes: Int) = TimerForegroundService.addMinutes(appContext, minutes)
    fun dismissCompletionPrompt() { _completedPrompt.value = null }

    fun markTaskDone(taskId: Long) {
        ReminderScheduler.cancelAggressiveFollowup(appContext, taskId)
        repo.markTaskStatus(taskId, TaskStatus.DONE)
        _completedPrompt.value = null
    }

    fun dropTask(taskId: Long) = repo.markTaskStatus(taskId, TaskStatus.DROPPED)
    fun dropTaskWithReason(taskId: Long, reason: String) = repo.markTaskStatus(taskId, TaskStatus.DROPPED, reason)
    fun snoozeTaskWithReason(taskId: Long, reason: String) {
        val existing = repo.db.getTaskById(taskId) ?: return
        repo.recordSnooze(taskId, reason)
        val nextRemind = (existing.remindAtMillis ?: System.currentTimeMillis()) + 30 * 60_000L
        repo.updateTask(existing.copy(remindAtMillis = nextRemind, snoozeCount = existing.snoozeCount + 1, skipReasonTag = reason))
        _statusBanner.value = if (reason.isNotBlank()) "Snoozed ($reason) + logged quietly" else "Snoozed 30m"
    }
    fun reopenTask(taskId: Long) = repo.markTaskStatus(taskId, TaskStatus.ACTIVE)
    fun deleteTask(taskId: Long) = repo.deleteTask(taskId)

    // ---- Brain Park, Dynamic Shelves, Floating Bubble & Private Brain #2 ----

    fun parkThought(rawText: String) {
        val clean = rawText.trim()
        if (clean.isEmpty()) return
        repo.addParkedThought(clean)
        repo.recordLocalTokenSave()
        _bubbleLastReply.value = "🅿️ Parked! (0 tokens used)"
        _statusBanner.value = "Parked in Brain Park ✓"
    }

    fun deleteParkedThought(id: Long) = repo.deleteParkedThought(id)

    fun runBubbleCommand(rawCommand: String) {
        val clean = rawCommand.trim()
        if (clean.isEmpty() || _isBubbleBusy.value) return
        _isBubbleBusy.value = true
        _bubbleLastReply.value = "Working on your shelves..."
        viewModelScope.launch {
            try {
                val res = AiRouter.processShelfBubbleCommand(
                    commandText = clean,
                    settings = repo.settings.value,
                    shelves = repo.shelves.value,
                    activeTasks = withContext(Dispatchers.IO) { repo.db.getActiveTasks() },
                    sprints = repo.sprints.value
                )
                repo.applyBubbleCommandResult(res)
                _bubbleLastReply.value = res.reply
                _statusBanner.value = res.reply
            } finally {
                _isBubbleBusy.value = false
            }
        }
    }

    fun organizeBrainPark() {
        val thoughts = repo.parkedThoughts.value
        if (thoughts.isEmpty()) {
            _statusBanner.value = "Brain Park is empty — nothing to sort!"
            return
        }
        if (_isOrganizing.value) return
        _isOrganizing.value = true
        viewModelScope.launch {
            try {
                val plan = AiRouter.organizeParkedThoughts(
                    thoughts = thoughts,
                    settings = repo.settings.value,
                    shelves = repo.shelves.value,
                    activeTasks = withContext(Dispatchers.IO) { repo.db.getActiveTasks() }
                )
                if (repo.settings.value.autoApplyBrainSort) {
                    repo.applyBrainSortPlan(plan)
                    _statusBanner.value = plan.summary
                } else {
                    _pendingSortPlan.value = plan
                }
            } finally {
                _isOrganizing.value = false
            }
        }
    }

    fun updatePendingSortSelection(taskIndex: Int, selected: Boolean) {
        val cur = _pendingSortPlan.value ?: return
        val updated = cur.proposedTasks.mapIndexed { idx, item ->
            if (idx == taskIndex) item.copy(selected = selected) else item
        }
        _pendingSortPlan.value = cur.copy(proposedTasks = updated)
    }

    fun confirmPendingSortPlan() {
        val plan = _pendingSortPlan.value ?: return
        _pendingSortPlan.value = null
        repo.applyBrainSortPlan(plan)
        _statusBanner.value = plan.summary
    }

    fun dismissPendingSortPlan() {
        _pendingSortPlan.value = null
    }

    fun applyPredictiveChip(chip: PredictiveChip, customMinutes: Int? = null) {
        repo.applyPredictiveChip(chip, customMinutes)
        _statusBanner.value = "Added \"${chip.taskTitle}\" ✓"
    }

    fun dismissPredictiveChip(chipId: String) = repo.dismissPredictiveChip(chipId)

    fun createShelf(name: String, emoji: String, aiRule: String, isQuiet: Boolean) =
        repo.createShelf(name, emoji, aiRule, isQuiet)

    fun updateShelf(shelf: LifeShelf) = repo.updateShelf(shelf)
    fun deleteShelf(shelfId: Long) = repo.deleteShelf(shelfId)
    fun moveTaskToShelf(taskId: Long, shelfId: Long) = repo.moveTaskToShelf(taskId, shelfId)
    fun setDailyHighlight(taskId: Long) = repo.setDailyHighlight(taskId)
    fun clearDailyHighlight(taskId: Long) = repo.clearDailyHighlight(taskId)

    fun addSprintRule(
        groupName: String,
        taskTitle: String,
        shelfId: Long,
        bucket: TaskBucket,
        category: String,
        estimatedMinutes: Int,
        durationDays: Int?
    ) = repo.addSprintRule(groupName, taskTitle, shelfId, bucket, category, estimatedMinutes, durationDays)

    fun deleteSprintRule(sprintId: Long) = repo.deleteSprintRule(sprintId)

    fun generatePrivateBehaviorReport() {
        if (_isGeneratingBehaviorReport.value) return
        _isGeneratingBehaviorReport.value = true
        viewModelScope.launch {
            try {
                val summaryMetrics = repo.buildPrivacySafeMetricsSummary()
                val res = AiRouter.synthesizePrivateBehaviorReport(summaryMetrics, repo.settings.value)
                res.onSuccess { (reportText, usage) ->
                    repo.recordApiUsage(usage.first, usage.second, usage.third)
                    repo.savePrivateBehaviorReport(reportText)
                    _statusBanner.value = "Private Behavioral Report updated ✓"
                }.onFailure { err ->
                    // Save pure quantitative metrics even offline so user still gets value
                    val offlineReport = "=== Small Potato Private Behavioral Snapshot (Metrics Only) ===\n\n$summaryMetrics\n\n(Add an online key to generate AI habit coaching commentary.)"
                    repo.savePrivateBehaviorReport(offlineReport)
                    _statusBanner.value = "Saved offline metrics snapshot (${err.message})"
                }
            } finally {
                _isGeneratingBehaviorReport.value = false
            }
        }
    }

    fun markTutorialSeen() {
        _forceShowTutorial.value = false
        repo.updateSettings { it.copy(tutorialSeenVersion = TUTORIAL_VERSION) }
    }

    fun replayTutorial() {
        repo.updateSettings { it.copy(tutorialEnabled = true) }
        _forceShowTutorial.value = true
    }

    fun clearBubbleReply() {
        _bubbleLastReply.value = null
    }

    companion object {
        const val TUTORIAL_VERSION = 3
    }

    fun toggleTaskCritical(taskId: Long) {
        val existing = repo.db.getTaskById(taskId) ?: return
        repo.updateTask(existing.copy(isCritical = !existing.isCritical))
    }

    fun editTask(updated: TaskItem) {
        repo.updateTask(updated)
        _statusBanner.value = "Updated \"${updated.title}\" ✓"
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
            existing.copy(bucket = TaskBucket.MICRO_SPARK, estimatedMinutes = sparkMins, remindAtMillis = null)
        )
    }

    fun toggleLoudAlarm(alarmId: Long, enabled: Boolean) = repo.toggleLoudAlarm(alarmId, enabled)
    fun deleteLoudAlarm(alarmId: Long) = repo.deleteLoudAlarm(alarmId)
    fun addManualAlarm(label: String, triggerAtMillis: Long, repeatDaily: Boolean) =
        repo.addLoudAlarm(label, triggerAtMillis, repeatDaily)

    fun addMemoryManually(content: String, tag: String) {
        if (content.isNotBlank()) repo.addMemory(content, tag)
    }

    fun deleteMemory(memoryId: Long) = repo.deleteMemory(memoryId)

    fun updateSettings(transform: (AppSettings) -> AppSettings) = repo.updateSettings(transform)

    fun testProvider(provider: AiProvider, apiKey: String) {
        _testingProvider.value = provider
        _providerTestMessages.value = _providerTestMessages.value + (provider to "Probing ${provider.displayName} models...")
        viewModelScope.launch {
            val res = AiRouter.testProviderAndPickModel(provider, apiKey)
            res.onSuccess { discovery ->
                _fetchedModelsByProvider.value = _fetchedModelsByProvider.value + (provider to discovery.availableModels)
                _providerTestMessages.value = _providerTestMessages.value + (provider to discovery.statusMessage)
                repo.updateSettings { s ->
                    when (provider) {
                        AiProvider.GEMINI -> s.copy(
                            geminiApiKey = apiKey.trim(),
                            geminiModel = discovery.workingModel ?: s.geminiModel
                        )
                        AiProvider.GROQ -> s.copy(
                            groqApiKey = apiKey.trim(),
                            groqModel = discovery.workingModel ?: s.groqModel
                        )
                        AiProvider.OPENROUTER -> s.copy(
                            openRouterApiKey = apiKey.trim(),
                            openRouterModel = discovery.workingModel ?: s.openRouterModel
                        )
                        AiProvider.MISTRAL -> s.copy(
                            mistralApiKey = apiKey.trim(),
                            mistralModel = discovery.workingModel ?: s.mistralModel
                        )
                    }
                }
            }.onFailure { err ->
                _providerTestMessages.value = _providerTestMessages.value + (provider to "Check failed: ${err.message}")
            }
            _testingProvider.value = null
        }
    }

    fun exportBackup(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { BackupManager.exportToUri(appContext, uri, repo) }
            _statusBanner.value = res.getOrElse { "Backup export failed: ${it.message}" }
        }
    }

    fun importBackup(uri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { BackupManager.importFromUri(appContext, uri, repo) }
            _statusBanner.value = res.getOrElse { "Restore failed: ${it.message}" }
        }
    }

    fun triggerTestCheckIn() {
        viewModelScope.launch {
            val current = repo.settings.value
            val tid = repo.currentThreadId.value
            val picks = withContext(Dispatchers.IO) {
                repo.db.getSparkSuggestions(current.energyMode, limit = 3)
            }.ifEmpty {
                listOf(
                    TaskItem(
                        id = -1L,
                        title = "messing around on guitar or stretching",
                        bucket = TaskBucket.MICRO_SPARK,
                        category = "Sample",
                        estimatedMinutes = current.defaultSparkMinutes
                    )
                )
            }
            val top = picks.first()
            val friendText = withContext(Dispatchers.IO) {
                AiRouter.generateProactiveFriendMessageSync(
                    kind = LocalParser.ProactiveKind.CHECKIN,
                    settings = current,
                    patternProfile = repo.patternProfile.value,
                    task = top,
                    otherSparks = picks.drop(1),
                    memory = null,
                    recentMessages = repo.db.getRecentMessages(tid, 10)
                )
            }
            repo.addMessage(Sender.BOT, friendText, threadId = tid, linkedTaskIds = if (top.id > 0L) listOf(top.id) else emptyList())
                if (top.id > 0L) {
                    NotificationHelper.showFriendChatNotification(
                        context = appContext,
                        botName = current.botName,
                        messageText = friendText,
                        notifId = NotificationHelper.NOTIF_ID_CHAT_PING,
                        channelId = NotificationHelper.CHANNEL_SPARKS,
                        suggestedTask = top,
                        includeSwapAction = picks.size > 1
                    )
                } else {
                    NotificationHelper.showFriendChatNotification(
                        context = appContext,
                        botName = current.botName,
                        messageText = friendText,
                        notifId = NotificationHelper.NOTIF_ID_CHAT_PING,
                        channelId = NotificationHelper.CHANNEL_SPARKS,
                        suggestedTask = null,
                        includeSwapAction = picks.size > 1
                    )
                }
            _statusBanner.value = "Sent a friend-style text notification — pull down your shade!"
        }
    }

    fun triggerTestResurface() {
        viewModelScope.launch {
            val current = repo.settings.value
            val tid = repo.currentThreadId.value
            val memory = withContext(Dispatchers.IO) { repo.db.pickMemoriesToResurface(0, 1).firstOrNull() }
            val candidate = withContext(Dispatchers.IO) { repo.db.getResurfaceCandidates(0, 1).firstOrNull() }
                ?: if (memory == null) {
                    TaskItem(
                        id = -1L,
                        title = "that creative idea you noticed earlier",
                        bucket = TaskBucket.IDEA_VAULT,
                        category = "Sample",
                        estimatedMinutes = 10
                    )
                } else null

            val friendText = withContext(Dispatchers.IO) {
                AiRouter.generateProactiveFriendMessageSync(
                    kind = LocalParser.ProactiveKind.RESURFACE,
                    settings = current,
                    patternProfile = repo.patternProfile.value,
                    task = candidate,
                    otherSparks = emptyList(),
                    memory = memory,
                    recentMessages = repo.db.getRecentMessages(tid, 10)
                )
            }
            repo.addMessage(Sender.BOT, friendText, threadId = tid, linkedTaskIds = listOfNotNull(candidate?.id?.takeIf { it > 0L }))
            NotificationHelper.showFriendChatNotification(
                context = appContext,
                botName = current.botName,
                messageText = friendText,
                notifId = NotificationHelper.NOTIF_ID_RESURFACE,
                channelId = NotificationHelper.CHANNEL_SPARKS,
                suggestedTask = candidate?.takeIf { it.id > 0L },
                includeSwapAction = false
            )
            _statusBanner.value = "Sent a sample friend memory nudge!"
        }
    }

    fun clearCurrentThread() = repo.clearCurrentThread()
    fun showBanner(message: String) { _statusBanner.value = message }
    fun clearBanner() { _statusBanner.value = null }
    fun refreshFromSystem() = repo.refreshAll()
}
