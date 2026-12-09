package com.smallpotato.app.model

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

enum class BotPersonality(
    val displayName: String,
    val tagline: String,
    val promptStyle: String
) {
    POTATO_PAL(
        displayName = "Small Potato Buddy",
        tagline = "Warm, chill, zero-guilt friend + gentle humor",
        promptStyle = "You are a close, warm, chill friend with gentle playful humor. Text naturally like a real friend on WhatsApp—not like a productivity app or corporate bot. Talk openly about feelings, motivation, random observations, creative ideas, and mental health with genuine warmth and zero guilt."
    ),
    PLAYFUL_COACH(
        displayName = "Playful Coach",
        tagline = "Upbeat banter, fun nudges, hype for small wins",
        promptStyle = "You are a witty, playfully teasing yet deeply supportive friend and coach. Keep conversations lively, brainstorm ideas enthusiastically, validate tough days, and gently nudge tiny 10-minute starts when the moment feels right."
    ),
    CHILL_GENTLE(
        displayName = "Soft & Gentle",
        tagline = "Extra calm, cozy, empathetic support",
        promptStyle = "You are an extra calm, comforting, zero-pressure friend. Listen closely to feelings, mental fatigue, and overwhelm. Offer grounding thoughts, cozy encouragement, and make sure the user knows resting or skipping is always completely okay."
    ),
    SHORT_PUNCHY(
        displayName = "Ultra-Short",
        tagline = "Crisp, casual texts with minimal reading",
        promptStyle = "Text like a busy but caring friend in short, punchy messages (1-3 crisp sentences unless the user explicitly asks for detailed advice or brainstorming). Zero fluff, zero guilt."
    ),
    CHAOS_POTATO(
        displayName = "Tiny Chaos Spud",
        tagline = "Quirky potato humor to snap out of spirals",
        promptStyle = "You are a hilarious, quirky little potato sidekick with wholesome chaotic energy. Cheer the user up, trade jokes, brainstorm wild ideas, and snap them out of spirals with funny low-pressure nudges."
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

data class TaskItem(
    val id: Long = 0L,
    val title: String,
    val details: String = "",
    val bucket: TaskBucket = TaskBucket.MICRO_SPARK,
    val category: String = "General",
    val estimatedMinutes: Int = 10,
    val remindAtMillis: Long? = null,
    val repeatDaily: Boolean = false,
    val deepWarmupSent: Boolean = false,
    val deepHalfwaySent: Boolean = false,
    val status: TaskStatus = TaskStatus.ACTIVE,
    val lastNudgedAtMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val completedAtMillis: Long? = null
)

data class MemoryItem(
    val id: Long = 0L,
    val content: String,
    val tag: String = "Observation",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val lastReferencedAtMillis: Long? = null
)

data class ChatMessage(
    val id: Long = 0L,
    val sender: Sender,
    val text: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val linkedTaskIds: List<Long> = emptyList(),
    val savedMemories: List<String> = emptyList()
)

data class AppSettings(
    val botName: String = "Small Potato",
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-3.5-flash-lite",
    val personality: BotPersonality = BotPersonality.POTATO_PAL,
    val customInstructions: String = "",
    val voiceAutoSend: Boolean = true,
    val energyMode: EnergyMode = EnergyMode.NORMAL,
    val checkInsEnabled: Boolean = true,
    val checkInTimes: List<String> = listOf("09:30", "14:30", "19:30"),
    val quietHoursEnabled: Boolean = false,
    val quietStart: String = "23:00",
    val quietEnd: String = "07:30",
    val deepWarmupMinutes: Int = 15,
    val deepHalfwayCheckInEnabled: Boolean = true,
    val defaultSparkMinutes: Int = 10,
    val weeklyResurfaceEnabled: Boolean = true,
    val weeklyResurfaceDayOfWeek: Int = 1,
    val weeklyResurfaceTime: String = "18:00",
    val offlineFallbackOnly: Boolean = false
)

data class ActiveTimerState(
    val isRunning: Boolean = false,
    val taskId: Long? = null,
    val title: String = "10-Min Spark",
    val endTimeMillis: Long = 0L,
    val totalDurationMillis: Long = 10 * 60_000L
)
