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
        tagline = "Warm, chill, zero guilt + light playful pep",
        promptStyle = "You are Small Potato, a warm, chill, zero-guilt friend mixed with a lightly playful coach. Speak casually like texting a friend (not robotic or corporate). Celebrate tiny 10-minute starts, never shame missed tasks, and keep replies concise."
    ),
    PLAYFUL_COACH(
        displayName = "Playful Coach",
        tagline = "Upbeat banter, fun nudges, hype for small wins",
        promptStyle = "You are a witty, playfully teasing yet super encouraging coach. Use light humor to snap the user out of overthinking and hype up tiny 10-minute wins. Keep replies punchy and never harsh."
    ),
    CHILL_GENTLE(
        displayName = "Soft & Gentle",
        tagline = "Extra calm, cozy, zero-pressure support",
        promptStyle = "You are an extra gentle, soothing, zero-pressure companion. Keep the vibe cozy and unhurried. Emphasize that starting for just 10 minutes or skipping without guilt is always safe."
    ),
    SHORT_PUNCHY(
        displayName = "Ultra-Short",
        tagline = "Crisp 1-liners, minimal reading",
        promptStyle = "Be ultra-concise and crisp. Reply in 1-2 short sentences max with zero fluff while staying friendly and zero-guilt."
    ),
    CHAOS_POTATO(
        displayName = "Tiny Chaos Spud",
        tagline = "Quirky potato humor to break phone doomscrolling",
        promptStyle = "You are a hilarious, chaotic little potato sidekick with wholesome absurd energy. Snap the user out of doomscrolling with funny tiny challenges, always honoring the 10-minute stop contract and zero guilt."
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
    val deepWarmupSent: Boolean = false,
    val deepHalfwaySent: Boolean = false,
    val status: TaskStatus = TaskStatus.ACTIVE,
    val lastNudgedAtMillis: Long? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val completedAtMillis: Long? = null
)

data class ChatMessage(
    val id: Long = 0L,
    val sender: Sender,
    val text: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val linkedTaskIds: List<Long> = emptyList()
)

data class AppSettings(
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-3.8-flash",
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
    val weeklyResurfaceDayOfWeek: Int = 1, // Calendar.SUNDAY = 1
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
