package com.smallpotato.app.ai

import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.MemoryItem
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
    val remindAtMillis: Long? = null,
    val repeatDaily: Boolean = false
)

data class ParsedTaskUpdate(
    val id: Long,
    val title: String? = null,
    val details: String? = null,
    val bucket: TaskBucket? = null,
    val category: String? = null,
    val estimatedMinutes: Int? = null,
    val remindAtMillis: Long? = null,
    val repeatDaily: Boolean? = null
)

data class ParsedMemoryDraft(
    val content: String,
    val tag: String = "Observation"
)

data class BrainResult(
    val reply: String,
    val setEnergyMode: EnergyMode? = null,
    val memoriesToSave: List<ParsedMemoryDraft> = emptyList(),
    val tasksToCreate: List<ParsedTaskDraft> = emptyList(),
    val tasksToUpdate: List<ParsedTaskUpdate> = emptyList(),
    val completeTaskIds: List<Long> = emptyList(),
    val dropTaskIds: List<Long> = emptyList(),
    val startTimerTaskId: Long? = null,
    val switchedToModel: String? = null,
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

        // 1. Check energy mood switches
        val energySwitch = when {
            lower.contains("low energy") || lower.contains("brain fried") || lower.contains("exhausted") ||
                lower.contains("no motivation") || lower.contains("zero motivation") -> EnergyMode.LOW_ENERGY
            lower.contains("normal energy") || lower.contains("feeling energized") || lower.contains("ready to work") ->
                EnergyMode.NORMAL
            else -> null
        }

        // 2. Casual greetings / feelings / venting / questions (DO NOT force into a task!)
        val isGreeting = lower in listOf("hi", "hey", "hello", "yo", "sup", "hii", "heyy") ||
            lower.startsWith("how are you") || lower.startsWith("what's up")
        if (isGreeting) {
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "Hey! Good to hear from you. How's your head feeling right now—got a hundred ideas bouncing around, need to vent, or want a tiny 10-min distraction?",
                    fallbackNote
                ),
                usedFallback = true
            )
        }

        val isMentalHealthOrFeeling = lower.contains("i feel ") || lower.contains("feeling ") ||
            lower.contains("stressed") || lower.contains("anxious") || lower.contains("overwhelmed") ||
            lower.contains("unmotivated") || lower.contains("sad") || lower.contains("lonely") ||
            lower.contains("depressed") || lower.contains("burned out") || lower.contains("burnt out") ||
            lower.contains("can't focus") || lower.contains("cant focus") || lower.contains("stuck")
        if (isMentalHealthOrFeeling && extractReminderMillis(lower) == null) {
            val memory = ParsedMemoryDraft(
                content = text.take(140),
                tag = "Feeling"
            )
            val reply = if (lower.contains("unmotivated") || lower.contains("can't focus") || lower.contains("stuck")) {
                "Honestly, days like that happen—especially when your brain is holding 50 tabs open at once. You don't have to force a massive work session right now. Want to just talk about what's weighing on you, or try one super low-pressure 10-min thing?"
            } else {
                "Hey, thank you for telling me instead of holding it all inside. Take a slow breath—you don't owe anyone perfection right now. Want to talk through what's going on, or keep things super light?"
            }
            return BrainResult(
                reply = friendTone(settings.personality, reply, fallbackNote),
                setEnergyMode = energySwitch,
                memoriesToSave = listOf(memory),
                usedFallback = true
            )
        }

        // 3. Explicit request for ideas / what to do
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
                "Hmm, I don't have many tiny sparks saved for you yet. Tell me 2 or 3 little things you actually enjoy messing around with (like guitar or sketching), and I'll keep them in my back pocket for days like this!"
            } else {
                val picks = sparks.shuffled().take(3)
                val listText = picks.map { "• ${it.title} (~${it.estimatedMinutes}m)" }.joinToString("\n")
                "Alright, zero pressure—any of these sound decent right now?\n\n$listText\n\nOr we can just chat for a bit if your brain needs rest."
            }
            return BrainResult(
                reply = friendTone(settings.personality, reply, fallbackNote),
                usedFallback = true
            )
        }

        // 4. General questions (suggest adding/using Gemini key for full ChatGPT-like answers)
        val looksLikeQuestion = lower.endsWith("?") || lower.startsWith("how ") || lower.startsWith("why ") ||
            lower.startsWith("what ") || lower.startsWith("suggest") || lower.startsWith("give me ") ||
            lower.startsWith("can you ")
        if (looksLikeQuestion && !lower.contains("remind")) {
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "I'd love to brainstorm properly on that—right now I'm running in offline mode so my full AI chat isn't connected. Paste your free Gemini key in Settings (or check your internet) and I can chat, suggest ideas, and help you think through anything!",
                    fallbackNote
                ),
                usedFallback = true
            )
        }

        // 5. Random observation vs actionable task/reminder
        val remindAt = extractReminderMillis(lower)
        val isDailyRoutine = lower.contains("routine") || lower.contains("every day") ||
            lower.contains("everyday") || lower.contains("every night") ||
            lower.contains("every morning") || lower.contains("daily")

        // Check if this message is continuing/updating a recently created task or routine (avoid duplicates!)
        val relatedExisting = findRelatedRecentTask(lower, activeTasks)
        if (relatedExisting != null) {
            val mergedDetails = if (relatedExisting.details.isBlank()) {
                text
            } else if (!relatedExisting.details.contains(text, ignoreCase = true)) {
                "${relatedExisting.details}\n• $text"
            } else {
                relatedExisting.details
            }
            val update = ParsedTaskUpdate(
                id = relatedExisting.id,
                details = mergedDetails,
                remindAtMillis = remindAt ?: relatedExisting.remindAtMillis,
                repeatDaily = if (isDailyRoutine) true else relatedExisting.repeatDaily
            )
            val timeNote = remindAt?.let {
                val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
                " and updated the reminder to ${fmt.format(Date(it))}"
            } ?: ""
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "Got it—I kept everything together under \"${relatedExisting.title}\"$timeNote instead of making a duplicate!",
                    fallbackNote
                ),
                setEnergyMode = energySwitch,
                tasksToUpdate = listOf(update),
                usedFallback = true
            )
        }

        val hasActionCue = remindAt != null || isDailyRoutine || lower.contains("remind") ||
            lower.contains("need to ") || lower.contains("have to ") || lower.contains("10 min") ||
            lower.contains("10m") || lower.contains("study") || lower.contains("guitar") ||
            lower.contains("draw") || lower.contains("practice") || lower.contains("clean") ||
            lower.contains("start ")

        if (!hasActionCue) {
            // Treat as an observation/memory rather than a rigid to-do!
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "Ooh I saved that thought in memory for you so your brain doesn't have to keep holding onto it. Want to tell me more about it?",
                    fallbackNote
                ),
                setEnergyMode = energySwitch,
                memoriesToSave = listOf(ParsedMemoryDraft(content = text.take(180), tag = "Observation")),
                usedFallback = true
            )
        }

        val bucket = detectBucket(lower, remindAt)
        val category = detectCategory(lower)
        val minutes = extractMinutes(lower, bucket, settings.defaultSparkMinutes)
        val cleanedTitle = cleanTitle(text, lower)

        val draft = ParsedTaskDraft(
            title = cleanedTitle,
            details = if (cleanedTitle != text) text else "",
            bucket = bucket,
            category = category,
            estimatedMinutes = minutes,
            remindAtMillis = remindAt,
            repeatDaily = isDailyRoutine
        )

        val timeText = remindAt?.let {
            val fmt = SimpleDateFormat("EEE h:mm a", Locale.getDefault())
            " around ${fmt.format(Date(it))}"
        } ?: ""

        val baseReply = when {
            isDailyRoutine && remindAt == null ->
                "Got you—started \"$cleanedTitle\" as a daily routine! Drop the steps or tell me what time at night/morning you want me to text you."
            bucket == TaskBucket.DEEP_TASK ->
                "Got you—I'll text you like a friend$timeText about \"$cleanedTitle\" (plus a gentle ${settings.deepWarmupMinutes}-min heads-up so it doesn't sneak up on you)."
            bucket == TaskBucket.IDEA_VAULT ->
                "Noted! I tucked \"$cleanedTitle\" into my memory vault so you won't lose it—I'll bring it up gently another day."
            else ->
                "Sounds good! I'll keep \"$cleanedTitle\" in mind${if (timeText.isNotEmpty()) " and text you$timeText" else " for a chill ${minutes}-min window later"}."
        }

        return BrainResult(
            reply = friendTone(settings.personality, baseReply, fallbackNote),
            setEnergyMode = energySwitch,
            tasksToCreate = listOf(draft),
            usedFallback = true
        )
    }

    private fun findRelatedRecentTask(lower: String, activeTasks: List<TaskItem>): TaskItem? {
        val now = System.currentTimeMillis()
        val recent = activeTasks.filter { now - it.createdAtMillis <= 20 * 60_000L }
            .sortedByDescending { it.createdAtMillis }
        if (recent.isEmpty()) return null

        val topicKeywords = listOf("night", "morning", "evening", "routine", "study", "guitar", "draw", "sketch")
        for (task in recent) {
            val titleLower = task.title.lowercase(Locale.getDefault())
            val sharedTopic = topicKeywords.any { kw -> lower.contains(kw) && titleLower.contains(kw) }
            if (sharedTopic) return task
        }

        // Also match explicit follow-ups like "also add...", "remind at 10pm", "there is tasks..."
        val isFollowUp = lower.startsWith("also ") || lower.startsWith("and ") ||
            lower.startsWith("there is ") || lower.startsWith("there are ") ||
            lower.startsWith("make it ") || lower.startsWith("change it ") ||
            lower.contains("for that") || lower.contains("on that")
        return if (isFollowUp) recent.firstOrNull() else null
    }

    fun offlineProactiveFriendText(
        personality: BotPersonality,
        kind: ProactiveKind,
        task: TaskItem?,
        otherSparks: List<TaskItem>,
        memory: MemoryItem?
    ): String {
        return when (kind) {
            ProactiveKind.CHECKIN -> {
                val main = task?.title ?: "something tiny"
                val alt = otherSparks.firstOrNull()?.title
                val altLine = if (alt != null) " (or maybe $alt?)" else ""
                when (personality) {
                    BotPersonality.PLAYFUL_COACH ->
                        "Hey! Random friend check-in — any chance you've got 10 mins to mess around with $main$altLine? Zero stress if today's a chill day."
                    BotPersonality.CHILL_GENTLE ->
                        "Hey, just checking in on you gently. If you've got a quiet 10 minutes, maybe $main$altLine? Completely okay to skip and just rest too."
                    BotPersonality.SHORT_PUNCHY ->
                        "Yo, got 10 mins free for $main$altLine? Totally fine to pass."
                    BotPersonality.CHAOS_POTATO ->
                        "psst. your friendly neighborhood potato here 🥔 blink twice if you wanna do 10 mins of $main$altLine and then legally stop."
                    BotPersonality.POTATO_PAL ->
                        "Hey! Thought of you — feel like picking up $main for just 10 minutes$altLine? And if not, how's your day going?"
                }
            }

            ProactiveKind.DEEP_WARMUP ->
                "Hey, friendly heads-up — you wanted to start \"${task?.title ?: "your session"}\" in about 15 mins. No need to dive in yet, maybe just grab water and open your stuff!"

            ProactiveKind.DEEP_MAIN ->
                "Hey! Around now was when you planned to start \"${task?.title ?: "this"}\". Even starting for 10 messy minutes counts—how are you feeling about it right now?"

            ProactiveKind.DEEP_HALFWAY ->
                "Hey, quick mid-session wave 👋 How's \"${task?.title ?: "it"}\" going? Still rolling, stuck on something, or taking a breather?"

            ProactiveKind.RESURFACE -> {
                val text = memory?.content ?: task?.title ?: "that idea you mentioned"
                "Hey, random memory pop-up! Remember when you told me: \"$text\"? Still curious about it, want a tiny 10-min try sometime, or ready to let it go?"
            }
        }
    }

    enum class ProactiveKind {
        CHECKIN,
        DEEP_WARMUP,
        DEEP_MAIN,
        DEEP_HALFWAY,
        RESURFACE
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

        return TaskBucket.MICRO_SPARK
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
            TaskBucket.MICRO_SPARK, TaskBucket.IDEA_VAULT -> defaultSpark
        }
    }

    private fun extractReminderMillis(lower: String): Long? {
        val now = Calendar.getInstance()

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

    private fun cleanTitle(raw: String, lowerInput: String): String {
        if (lowerInput.contains("night routine")) return "Night Routine"
        if (lowerInput.contains("morning routine")) return "Morning Routine"
        if (lowerInput.contains("evening routine")) return "Evening Routine"
        var s = raw.trim()
        val prefixes = listOf(
            "remind me to ", "remind me ", "i need to ", "i want to ",
            "need to ", "want to ", "start ", "maybe ", "this is my "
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

    private fun friendTone(
        personality: BotPersonality,
        body: String,
        fallbackNote: String?
    ): String {
        val prefix = when (personality) {
            BotPersonality.POTATO_PAL -> ""
            BotPersonality.PLAYFUL_COACH -> ""
            BotPersonality.CHILL_GENTLE -> ""
            BotPersonality.SHORT_PUNCHY -> ""
            BotPersonality.CHAOS_POTATO -> "🥔 "
        }
        val suffix = if (!fallbackNote.isNullOrBlank()) "\n\n($fallbackNote)" else ""
        return "$prefix$body$suffix"
    }
}
