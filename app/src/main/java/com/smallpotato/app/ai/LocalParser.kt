package com.smallpotato.app.ai

import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

data class ParsedTaskDraft(
    val title: String,
    val details: String = "",
    val bucket: TaskBucket = TaskBucket.MICRO_SPARK,
    val category: String = "General",
    val estimatedMinutes: Int = 10,
    val remindAtMillis: Long? = null
)

data class BrainResult(
    val reply: String,
    val setEnergyMode: EnergyMode? = null,
    val tasksToCreate: List<ParsedTaskDraft> = emptyList(),
    val completeTaskIds: List<Long> = emptyList(),
    val dropTaskIds: List<Long> = emptyList(),
    val startTimerTaskId: Long? = null,
    val usedFallback: Boolean = false
)

object LocalParser {

    fun parseOffline(
        input: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        fallbackNote: String? = null
    ): BrainResult {
        val text = input.trim()
        val lower = text.lowercase(Locale.getDefault())

        // Detect quick energy mood flips
        val energySwitch = when {
            lower.contains("low energy") || lower.contains("fried") || lower.contains("exhausted") ||
                lower.contains("tired today") || lower.contains("no brainpower") -> EnergyMode.LOW_ENERGY
            lower.contains("normal energy") || lower.contains("feeling good") || lower.contains("high energy") ->
                EnergyMode.NORMAL
            else -> null
        }

        if (energySwitch == EnergyMode.LOW_ENERGY && text.split(" ").size <= 6) {
            return BrainResult(
                reply = personalityWrap(
                    settings.personality,
                    "Switched to Low Energy 🪫 Heavy study tasks are tucked away—only easy ${settings.defaultSparkMinutes}-min sparks for now.",
                    fallbackNote
                ),
                setEnergyMode = EnergyMode.LOW_ENERGY,
                usedFallback = true
            )
        }

        // Detect request for a random spark
        if (lower == "bored" || lower == "spark" || lower.contains("what should i do") ||
            lower.contains("give me a task") || lower.contains("pick something")
        ) {
            val sparks = activeTasks.filter {
                if (settings.energyMode == EnergyMode.LOW_ENERGY) {
                    it.bucket == TaskBucket.MICRO_SPARK
                } else {
                    it.bucket != TaskBucket.DEEP_TASK
                }
            }
            val reply = if (sparks.isEmpty()) {
                "You don't have any 10-min sparks saved yet! Tell me 2–3 tiny things (like 'guitar 10 mins' or 'quick sketch')."
            } else {
                val picks = sparks.shuffled().take(3)
                val listText = picks.mapIndexed { idx, item ->
                    "${idx + 1}. ${item.title} (${item.estimatedMinutes}m)"
                }.joinToString("\n")
                "Got 10 minutes? Pick one guilt-free:\n$listText"
            }
            return BrainResult(
                reply = personalityWrap(settings.personality, reply, fallbackNote),
                usedFallback = true
            )
        }

        val remindAt = extractReminderMillis(lower)
        val bucket = detectBucket(lower, remindAt)
        val category = detectCategory(lower)
        val minutes = extractMinutes(lower, bucket, settings.defaultSparkMinutes)
        val cleanedTitle = cleanTitle(text)

        val draft = ParsedTaskDraft(
            title = cleanedTitle,
            details = if (cleanedTitle != text) text else "",
            bucket = bucket,
            category = category,
            estimatedMinutes = minutes,
            remindAtMillis = remindAt
        )

        val timeText = remindAt?.let {
            val fmt = SimpleDateFormat("EEE h:mm a", Locale.getDefault())
            " for ${fmt.format(Date(it))}"
        } ?: ""

        val baseReply = when (bucket) {
            TaskBucket.DEEP_TASK ->
                "Locked in Deep Task: \"$cleanedTitle\" (~${minutes}m)$timeText. I'll ping you ${settings.deepWarmupMinutes}m before to ease in!"
            TaskBucket.IDEA_VAULT ->
                "Tucked \"$cleanedTitle\" safely into your Idea Vault ($category). Won't bug you today—we'll check back in later!"
            TaskBucket.MICRO_SPARK ->
                "Saved \"$cleanedTitle\" ($category • ${minutes}m spark)$timeText. Tap Start ${minutes}m anytime you want a tiny win!"
        }

        return BrainResult(
            reply = personalityWrap(settings.personality, baseReply, fallbackNote),
            setEnergyMode = energySwitch,
            tasksToCreate = listOf(draft),
            usedFallback = true
        )
    }

    private fun detectBucket(lower: String, remindAt: Long?): TaskBucket {
        if (lower.contains("someday") || lower.contains("eventually") || lower.contains("maybe ") ||
            lower.contains("idea") || lower.contains("want to try") || lower.contains("bucket list")
        ) {
            return TaskBucket.IDEA_VAULT
        }
        val mentionsShort = lower.contains("10 min") || lower.contains("10m") ||
            lower.contains("5 min") || lower.contains("15 min") || lower.contains("quick") ||
            lower.contains("only 10") || lower.contains("spark") || lower.contains("guitar")
        if (mentionsShort) return TaskBucket.MICRO_SPARK

        val mentionsDeep = lower.contains("study") || lower.contains("exam") || lower.contains("assignment") ||
            lower.contains("project") || lower.contains("homework") || lower.contains("hours") ||
            lower.contains("deep") || (lower.contains("draw") && !mentionsShort && remindAt != null)
        if (mentionsDeep) return TaskBucket.DEEP_TASK

        return if (remindAt != null) TaskBucket.MICRO_SPARK else TaskBucket.MICRO_SPARK
    }

    private fun detectCategory(lower: String): String {
        return when {
            lower.contains("study") || lower.contains("read") || lower.contains("book") ||
                lower.contains("math") || lower.contains("exam") || lower.contains("bio") ||
                lower.contains("code") -> "Study"
            lower.contains("draw") || lower.contains("sketch") || lower.contains("paint") ||
                lower.contains("art") -> "Drawing"
            lower.contains("guitar") || lower.contains("piano") || lower.contains("music") ||
                lower.contains("sing") -> "Music"
            lower.contains("clean") || lower.contains("room") || lower.contains("laundry") ||
                lower.contains("wash") || lower.contains("dishes") -> "Life"
            lower.contains("walk") || lower.contains("stretch") || lower.contains("workout") ||
                lower.contains("water") || lower.contains("run") -> "Health"
            else -> "General"
        }
    }

    private fun extractMinutes(lower: String, bucket: TaskBucket, defaultSpark: Int): Int {
        val m = Pattern.compile("(\\d+)\\s*(?:min|mins|minute|minutes|m)\\b").matcher(lower)
        if (m.find()) {
            val mins = m.group(1)?.toIntOrNull()
            if (mins != null && mins in 1..480) return mins
        }
        val h = Pattern.compile("(\\d+)\\s*(?:hr|hrs|hour|hours)\\b").matcher(lower)
        if (h.find()) {
            val hrs = h.group(1)?.toIntOrNull()
            if (hrs != null && hrs in 1..8) return hrs * 60
        }
        return when (bucket) {
            TaskBucket.DEEP_TASK -> 60
            TaskBucket.MICRO_SPARK -> defaultSpark
            TaskBucket.IDEA_VAULT -> defaultSpark
        }
    }

    private fun extractReminderMillis(lower: String): Long? {
        val now = Calendar.getInstance()

        // "in X minutes" / "in X hours"
        val relMin = Pattern.compile("\\bin\\s+(\\d+)\\s*(?:min|mins|minute|minutes|m)\\b").matcher(lower)
        if (relMin.find()) {
            val mins = relMin.group(1)?.toIntOrNull()
            if (mins != null && mins > 0) {
                now.add(Calendar.MINUTE, mins)
                now.set(Calendar.SECOND, 0)
                return now.timeInMillis
            }
        }
        val relHr = Pattern.compile("\\bin\\s+(\\d+)\\s*(?:hr|hrs|hour|hours)\\b").matcher(lower)
        if (relHr.find()) {
            val hrs = relHr.group(1)?.toIntOrNull()
            if (hrs != null && hrs > 0) {
                now.add(Calendar.HOUR_OF_DAY, hrs)
                now.set(Calendar.SECOND, 0)
                return now.timeInMillis
            }
        }

        // "at 7pm" / "at 7:30 pm" / "at 19:00"
        val atMatcher = Pattern.compile("(?:at|@)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\b").matcher(lower)
        if (atMatcher.find()) {
            var hour = atMatcher.group(1)?.toIntOrNull() ?: return null
            val minute = atMatcher.group(2)?.toIntOrNull() ?: 0
            val amPm = atMatcher.group(3)

            if (amPm == "pm" && hour in 1..11) hour += 12
            if (amPm == "am" && hour == 12) hour = 0
            if (hour !in 0..23 || minute !in 0..59) return null

            val target = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour)
                set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (lower.contains("tomorrow")) {
                target.add(Calendar.DAY_OF_YEAR, 1)
            } else if (target.timeInMillis <= System.currentTimeMillis()) {
                // If user said "at 7" and 7 AM passed, try 7 PM if no am/pm specified
                if (amPm == null && hour in 1..11 && hour + 12 <= 23) {
                    target.set(Calendar.HOUR_OF_DAY, hour + 12)
                    if (target.timeInMillis <= System.currentTimeMillis()) {
                        target.add(Calendar.DAY_OF_YEAR, 1)
                    }
                } else {
                    target.add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            return target.timeInMillis
        }

        if (lower.contains("tomorrow")) {
            return Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 10)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        }

        return null
    }

    private fun cleanTitle(raw: String): String {
        var s = raw.trim()
        val prefixes = listOf(
            "remind me to ", "remind me ", "i need to ", "i want to ",
            "need to ", "want to ", "start ", "maybe "
        )
        val lower = s.lowercase(Locale.getDefault())
        for (p in prefixes) {
            if (lower.startsWith(p)) {
                s = s.substring(p.length).trim()
                break
            }
        }
        return s.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
        }.take(90)
    }

    private fun personalityWrap(
        personality: BotPersonality,
        body: String,
        fallbackNote: String?
    ): String {
        val prefix = when (personality) {
            BotPersonality.POTATO_PAL -> "🥔 "
            BotPersonality.PLAYFUL_COACH -> "🔥 "
            BotPersonality.CHILL_GENTLE -> "🌿 "
            BotPersonality.SHORT_PUNCHY -> ""
            BotPersonality.CHAOS_POTATO -> "🥔⚡ "
        }
        val suffix = if (!fallbackNote.isNullOrBlank()) "\n($fallbackNote)" else ""
        return "$prefix$body$suffix"
    }
}
