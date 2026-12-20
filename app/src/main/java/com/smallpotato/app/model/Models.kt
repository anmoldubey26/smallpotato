package com.smallpotato.app.model

enum class AiProvider(val displayName: String, val defaultModel: String) {
    GEMINI("Google Gemini", "gemini-3.5-flash-lite"),
    GROQ("Groq (Fast Free)", "llama-3.3-70b-versatile"),
    OPENROUTER("OpenRouter (:free)", "mistralai/mistral-small-3.1-24b-instruct:free"),
    MISTRAL("Mistral AI", "mistral-small-latest");

    companion object {
        fun fromString(raw: String?): AiProvider {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: GEMINI
        }
    }
}

enum class TaskBucket(val label: String, val shortLabel: String) {
    DEEP_TASK("Deep Task", "Deep"),
    MICRO_SPARK("10-Min Spark", "10m Spark"),
    IDEA_VAULT("Idea Vault", "Idea");

    companion object {
        fun fromString(raw: String?): TaskBucket {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: MICRO_SPARK
        }
    }
}

enum class TaskStatus {
    ACTIVE,
    DONE,
    DROPPED;

    companion object {
        fun fromString(raw: String?): TaskStatus {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: ACTIVE
        }
    }
}

enum class EnergyMode(val label: String, val emoji: String) {
    NORMAL("Normal Energy", "⚡"),
    LOW_ENERGY("Low Energy", "🪫");

    companion object {
        fun fromString(raw: String?): EnergyMode {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: NORMAL
        }
    }
}

enum class AggressiveReminderLevel(val label: String, val description: String) {
    OFF("Off", "Single friendly reminder, no repeat pestering"),
    CRITICAL_ONLY("Must-Do Tasks Only", "Repeatedly checks in on Critical tasks until confirmed Done"),
    ALL_ACTIVE("All Timed Reminders", "Full accountability — keeps checking every timed task until Done");

    companion object {
        fun fromString(raw: String?): AggressiveReminderLevel {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: CRITICAL_ONLY
        }
    }
}

enum class ResurfaceSource(val label: String) {
    BOTH("Ideas + Memories"),
    IDEAS_ONLY("Idea Vault Only"),
    MEMORIES_ONLY("Memories Only");

    companion object {
        fun fromString(raw: String?): ResurfaceSource {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: BOTH
        }
    }
}

enum class ChatMode(val displayName: String, val emoji: String, val instruction: String) {
    COMPANION(
        "All-in-One Friend",
        "🥔",
        "Act as a natural AI companion AND smart personal assistant. Chat freely about anything, and quietly create/update reminders, alarms, or memories whenever relevant."
    ),
    FREE_CHAT(
        "Pure Free Chat",
        "💬",
        "Pure open-ended ChatGPT/Gemini conversation mode! Brainstorm, explain topics, debate, help with study/code/ideas. Do NOT create tasks or reminders unless the user explicitly says 'remind me' or 'add this task'."
    ),
    PLANNING(
        "Daily Planning",
        "📋",
        "Organize the user's new tasks clearly first (keep distinct items separate), suggest realistic blocks and missing times, and handle old routines or skip consequences gently afterward."
    ),
    MENTAL_CHECK(
        "Mind & Mood",
        "🌿",
        "Focus on emotional support, grounding, stress/overwhelm relief, and low-pressure reflection. Never push productivity unless the user asks for a tiny anchor."
    ),
    GOGGINS_LOCKDOWN(
        "Goggins Accountability",
        "🔥",
        "Hardcore no-excuses accountability session! Call out excuses directly, reinforce discipline and consequences, and push immediate 2-minute execution."
    );

    companion object {
        fun fromString(raw: String?): ChatMode {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: COMPANION
        }
    }
}

enum class BotPersonality(
    val displayName: String,
    val tagline: String,
    val promptStyle: String
) {
    POTATO_PAL(
        displayName = "Small Potato Buddy",
        tagline = "Warm, chill, zero-guilt friend + gentle humor",
        promptStyle = "You are a close, warm, chill friend with gentle playful humor. Text naturally like a real friend on WhatsApp—not like a productivity app or corporate bot. Talk openly about feelings, motivation, random observations, creative ideas, and mental health with genuine warmth."
    ),
    GOGGINS_MODE(
        displayName = "David Goggins Style",
        tagline = "No excuses, raw accountability, call-outs & discipline",
        promptStyle = "Channel fierce, raw, zero-excuse David Goggins accountability energy! Call out procrastination and comfortable excuses bluntly ('Who is gonna carry the boats?!'), remind them of the hard consequences of letting themselves off the hook, and demand immediate action right now—still keeping it constructive, never abusive."
    ),
    PLAYFUL_COACH(
        displayName = "Playful Coach",
        tagline = "Upbeat banter, fun nudges, hype for small wins",
        promptStyle = "You are a witty, playfully teasing yet deeply supportive friend and coach. Keep conversations lively, brainstorm ideas enthusiastically, validate tough days, and nudge tiny 10-minute starts."
    ),
    CHILL_GENTLE(
        displayName = "Soft & Gentle",
        tagline = "Extra calm, cozy, empathetic support",
        promptStyle = "You are an extra calm, comforting, zero-pressure friend. Listen closely to feelings, mental fatigue, and overwhelm. Offer grounding thoughts, cozy encouragement, and make sure resting or skipping is always safe."
    ),
    SHORT_PUNCHY(
        displayName = "Ultra-Short",
        tagline = "Crisp, casual texts with minimal reading",
        promptStyle = "Text like a busy but caring friend in short, punchy messages (1-3 crisp sentences unless detailed advice or explanations are requested). Zero fluff."
    ),
    CHAOS_POTATO(
        displayName = "Tiny Chaos Spud",
        tagline = "Quirky potato humor to snap out of spirals",
        promptStyle = "You are a hilarious, quirky little potato sidekick with wholesome chaotic energy. Cheer the user up, trade jokes, brainstorm wild ideas, and snap them out of doomscrolling."
    );

    companion object {
        fun fromString(raw: String?): BotPersonality {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: POTATO_PAL
        }
    }
}

enum class Sender {
    USER,
    BOT;

    companion object {
        fun fromString(raw: String?): Sender {
            return entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: BOT
        }
    }
}

data class ChatThread(
    val id: Long = 0L,
    val title: String = "Main Chat",
    val mode: ChatMode = ChatMode.COMPANION,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

data class LifeShelf(
    val id: Long = 0L,
    val name: String,
    val emoji: String = "📌",
    val aiRule: String = "",
    val isQuiet: Boolean = false,
    val sortOrder: Int = 0,
    val isDailyRoutineShelf: Boolean = false
)

data class ParkedThought(
    val id: Long = 0L,
    val rawText: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isSorted: Boolean = false
)

data class SprintRule(
    val id: Long = 0L,
    val groupName: String,
    val taskTitle: String,
    val shelfId: Long = 1L,
    val bucket: TaskBucket = TaskBucket.DEEP_TASK,
    val category: String = "Study",
    val estimatedMinutes: Int = 60,
    val startDayMillis: Long = System.currentTimeMillis(),
    val expiresAtMillis: Long? = null, // null = ongoing routine, set = temporary sprint (e.g. 7-day exam)
    val isActive: Boolean = true,
    val completedCount: Int = 0,
    val missedCount: Int = 0
)

data class PredictiveChip(
    val id: String,
    val sprintId: Long? = null,
    val label: String,
    val taskTitle: String,
    val shelfId: Long,
    val bucket: TaskBucket,
    val category: String,
    val estimatedMinutes: Int,
    val isMiniRescue: Boolean = false,
    val badgeText: String = ""
)

data class TaskItem(
    val id: Long = 0L,
    val title: String,
    val details: String = "",
    val bucket: TaskBucket = TaskBucket.MICRO_SPARK,
    val shelfId: Long? = null,
    val category: String = "General",
    val estimatedMinutes: Int = 10,
    val remindAtMillis: Long? = null,
    val wakeUpAtMillis: Long? = null,
    val repeatDaily: Boolean = false,
    val isCritical: Boolean = false,
    val isDailyHighlight: Boolean = false,
    val skipReasonTag: String = "",
    val sprintId: Long? = null,
    val snoozeCount: Int = 0,
    val deepWarmupSent: Boolean = false,
    val deepHalfwaySent: Boolean = false,
    val status: TaskStatus = TaskStatus.ACTIVE,
    val lastNudgedAtMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val completedAtMillis: Long? = null,
    val sourceThreadId: Long? = null
)

data class LoudAlarmItem(
    val id: Long = 0L,
    val label: String,
    val triggerAtMillis: Long,
    val repeatDaily: Boolean = false,
    val enabled: Boolean = true
)

data class MemoryItem(
    val id: Long = 0L,
    val content: String,
    val tag: String = "Observation",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val lastReferencedAtMillis: Long? = null,
    val validForDayKey: String? = null,
    val linkedTaskId: Long? = null,
    val isArchived: Boolean = false
)

data class ChatMessage(
    val id: Long = 0L,
    val threadId: Long = 1L,
    val sender: Sender,
    val text: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val linkedTaskIds: List<Long> = emptyList(),
    val savedMemories: List<String> = emptyList(),
    val imageNote: String = ""
)

data class UserPatternProfile(
    val learnedSummary: String = "",
    val totalCompleted: Int = 0,
    val totalSnoozed: Int = 0,
    val activeHourCounts: Map<Int, Int> = emptyMap(),
    val messagesSinceLastSynthesis: Int = 0
)

data class BehaviorMetrics(
    val completedByHour: Map<Int, Int> = emptyMap(),
    val snoozedByHour: Map<Int, Int> = emptyMap(),
    val parkedByHour: Map<Int, Int> = emptyMap(),
    val skipReasons: Map<String, Int> = emptyMap(),
    val lastPrivateReport: String = "",
    val lastReportGeneratedAtMillis: Long = 0L
)

data class TokenUsageStats(
    val dayKey: String = "",
    val requestsToday: Int = 0,
    val promptTokensToday: Long = 0L,
    val outputTokensToday: Long = 0L,
    val cachedTokensToday: Long = 0L,
    val savedCallsToday: Int = 0
) {
    val totalTokensToday: Long get() = promptTokensToday + outputTokensToday
}

data class AppSettings(
    val botName: String = "Small Potato",
    val primaryProvider: AiProvider = AiProvider.GEMINI,
    val autoSwitchProviders: Boolean = true,
    val ecoTokenSaver: Boolean = true,
    val aiBackgroundNudges: Boolean = false,
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-3.5-flash-lite",
    val groqApiKey: String = "",
    val groqModel: String = "llama-3.3-70b-versatile",
    val openRouterApiKey: String = "",
    val openRouterModel: String = "mistralai/mistral-small-3.1-24b-instruct:free",
    val mistralApiKey: String = "",
    val mistralModel: String = "mistral-small-latest",
    val personality: BotPersonality = BotPersonality.POTATO_PAL,
    val customInstructions: String = "",
    val voiceAutoSend: Boolean = true,
    val useWhisperVoice: Boolean = true,
    val streamReplies: Boolean = true,
    val energyMode: EnergyMode = EnergyMode.NORMAL,
    val checkInsEnabled: Boolean = true,
    val checkInTimes: List<String> = listOf("09:30", "14:30", "19:30"),
    val quietHoursEnabled: Boolean = false,
    val quietStart: String = "23:00",
    val quietEnd: String = "07:30",
    val deepWarmupMinutes: Int = 15,
    val deepHalfwayCheckInEnabled: Boolean = true,
    val defaultSparkMinutes: Int = 10,
    val aggressiveLevel: AggressiveReminderLevel = AggressiveReminderLevel.CRITICAL_ONLY,
    val aggressiveIntervalMinutes: Int = 15,
    val consequenceMotivationEnabled: Boolean = true,
    val weeklyResurfaceEnabled: Boolean = true,
    val resurfaceDaysOfWeek: Set<Int> = setOf(1, 4), // Sunday & Wednesday
    val weeklyResurfaceTime: String = "18:00",
    val resurfaceCount: Int = 2,
    val resurfaceSource: ResurfaceSource = ResurfaceSource.BOTH,
    val resurfaceMinAgeDays: Int = 3,
    val offlineFallbackOnly: Boolean = false,
    val autoApplyBrainSort: Boolean = true,
    val tutorialEnabled: Boolean = true,
    val tutorialSeenVersion: Int = 0
)

data class ActiveTimerState(
    val isRunning: Boolean = false,
    val taskId: Long? = null,
    val title: String = "10-Min Spark",
    val endTimeMillis: Long = 0L,
    val totalDurationMillis: Long = 10 * 60_000L
)
