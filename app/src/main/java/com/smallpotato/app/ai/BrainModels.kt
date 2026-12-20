package com.smallpotato.app.ai

import com.smallpotato.app.model.AggressiveReminderLevel
import com.smallpotato.app.model.AiProvider
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.TaskBucket

data class ParsedTaskDraft(
    val title: String,
    val details: String = "",
    val bucket: TaskBucket = TaskBucket.MICRO_SPARK,
    val targetShelfId: Long? = null,
    val targetShelfName: String? = null,
    val category: String = "General",
    val estimatedMinutes: Int = 10,
    val remindAtMillis: Long? = null,
    val remindInMinutes: Int? = null,
    val repeatDaily: Boolean = false,
    val isCritical: Boolean = false
)

data class ParsedTaskUpdate(
    val id: Long,
    val title: String? = null,
    val details: String? = null,
    val bucket: TaskBucket? = null,
    val category: String? = null,
    val estimatedMinutes: Int? = null,
    val remindAtMillis: Long? = null,
    val remindInMinutes: Int? = null,
    val repeatDaily: Boolean? = null,
    val isCritical: Boolean? = null
)

data class ParsedMemoryDraft(
    val content: String,
    val tag: String = "Observation",
    val dailyOnly: Boolean = false,
    val linkedTaskId: Long? = null
)

data class ParsedAlarmAction(
    val label: String,
    val triggerAtMillis: Long,
    val repeatDaily: Boolean = false
)

data class ParsedTimerAction(
    val taskId: Long? = null,
    val title: String = "10-Min Spark",
    val minutes: Int = 10
)

data class BrainResult(
    val reply: String,
    val setEnergyMode: EnergyMode? = null,
    val setPersonality: BotPersonality? = null,
    val setAggressiveLevel: AggressiveReminderLevel? = null,
    val updatedLearnedProfile: String? = null,
    val setCustomInstructions: String? = null,
    val memoriesToSave: List<ParsedMemoryDraft> = emptyList(),
    val archiveMemoryIds: List<Long> = emptyList(),
    val forgetTopics: List<String> = emptyList(),
    val tasksToCreate: List<ParsedTaskDraft> = emptyList(),
    val tasksToUpdate: List<ParsedTaskUpdate> = emptyList(),
    val completeTaskIds: List<Long> = emptyList(),
    val dropTaskIds: List<Long> = emptyList(),
    val alarmsToSet: List<ParsedAlarmAction> = emptyList(),
    val timerToStart: ParsedTimerAction? = null,
    val suggestedThreadTitle: String? = null,
    val switchedProvider: AiProvider? = null,
    val switchedModel: String? = null,
    val usedFallback: Boolean = false,
    val promptTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedTokens: Int = 0,
    val savedByLocal: Boolean = false
)

data class ProviderDiscoveryResult(
    val provider: AiProvider,
    val availableModels: List<String>,
    val workingModel: String?,
    val statusMessage: String
)

data class ParsedShelfAction(
    val action: String, // CREATE, RENAME, DELETE, UPDATE_RULE, TOGGLE_QUIET
    val shelfId: Long? = null,
    val name: String? = null,
    val emoji: String? = null,
    val aiRule: String? = null,
    val isQuiet: Boolean? = null
)

data class ParsedMoveTaskAction(
    val taskId: Long,
    val targetShelfId: Long? = null,
    val targetShelfName: String? = null
)

data class ParsedSprintDraft(
    val groupName: String,
    val taskTitle: String,
    val shelfName: String? = null,
    val category: String = "Study",
    val estimatedMinutes: Int = 60,
    val durationDays: Int? = null // null = permanent daily routine
)

data class SortProposedTask(
    val sourceThoughtId: Long,
    val originalThought: String,
    val title: String,
    val details: String = "",
    val bucket: TaskBucket = TaskBucket.MICRO_SPARK,
    val targetShelfId: Long? = null,
    val suggestedNewShelfName: String? = null,
    val suggestedNewShelfEmoji: String = "📌",
    val suggestedNewShelfRule: String = "",
    val category: String = "General",
    val estimatedMinutes: Int = 10,
    val remindAtMillis: Long? = null,
    val wakeUpAtMillis: Long? = null,
    val repeatDaily: Boolean = false,
    val isCritical: Boolean = false,
    val selected: Boolean = true
)

data class SortProposedMemory(
    val sourceThoughtId: Long,
    val content: String,
    val tag: String = "Observation",
    val selected: Boolean = true
)

data class BrainSortPlan(
    val summary: String,
    val proposedTasks: List<SortProposedTask> = emptyList(),
    val proposedMemories: List<SortProposedMemory> = emptyList(),
    val discardedThoughtIds: List<Long> = emptyList(),
    val suggestedShelves: List<ParsedShelfAction> = emptyList(),
    val updatedTaskIds: List<ParsedTaskUpdate> = emptyList(),
    val usedFallback: Boolean = false,
    val promptTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedTokens: Int = 0
)

data class BubbleCommandResult(
    val reply: String,
    val shelfActions: List<ParsedShelfAction> = emptyList(),
    val moveTasks: List<ParsedMoveTaskAction> = emptyList(),
    val sprintsToCreate: List<ParsedSprintDraft> = emptyList(),
    val tasksToCreate: List<ParsedTaskDraft> = emptyList(),
    val highlightTitle: String? = null,
    val setEnergyMode: EnergyMode? = null,
    val setPersonality: BotPersonality? = null,
    val usedFallback: Boolean = false,
    val savedByLocal: Boolean = false,
    val promptTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedTokens: Int = 0
)
