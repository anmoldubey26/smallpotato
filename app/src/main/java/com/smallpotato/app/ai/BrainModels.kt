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
    val category: String = "General",
    val estimatedMinutes: Int = 10,
    val remindAtMillis: Long? = null,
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
    val repeatDaily: Boolean? = null,
    val isCritical: Boolean? = null
)

data class ParsedMemoryDraft(
    val content: String,
    val tag: String = "Observation"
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
    val memoriesToSave: List<ParsedMemoryDraft> = emptyList(),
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
