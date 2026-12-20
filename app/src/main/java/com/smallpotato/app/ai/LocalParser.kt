package com.smallpotato.app.ai

import com.smallpotato.app.model.AggressiveReminderLevel
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LifeShelf
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.ParkedThought
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

object LocalParser {

    enum class ProactiveKind {
        CHECKIN,
        DEEP_WARMUP,
        DEEP_MAIN,
        DEEP_HALFWAY,
        AGGRESSIVE_FOLLOWUP,
        RESURFACE
    }

    fun tryFastLocalCommand(
        input: String,
        settings: AppSettings
    ): BrainResult? {
        val text = input.trim()
        val lower = text.lowercase(Locale.getDefault())
        val wordCount = text.split(Regex("\\s+")).size
        if (wordCount > 10) return null

        val switchPersonality = when {
            lower == "goggins" || lower.contains("goggins mode") || lower.contains("switch to goggins") -> BotPersonality.GOGGINS_MODE
            lower.contains("gentle mode") || lower.contains("soft mode") -> BotPersonality.CHILL_GENTLE
            lower.contains("chaos mode") || lower.contains("chaos spud") -> BotPersonality.CHAOS_POTATO
            lower.contains("short mode") || lower.contains("punchy mode") -> BotPersonality.SHORT_PUNCHY
            lower.contains("buddy mode") -> BotPersonality.POTATO_PAL
            else -> null
        }
        if (switchPersonality != null) {
            val reply = if (switchPersonality == BotPersonality.GOGGINS_MODE) {
                "🔥 Goggins mode ON. Stay hard! Quit negotiating with comfort—what are we knocking out right now?!"
            } else {
                "Switched to ${switchPersonality.displayName}!"
            }
            return BrainResult(
                reply = friendTone(switchPersonality, reply, null),
                setPersonality = switchPersonality,
                savedByLocal = true
            )
        }

        if (lower.startsWith("turn off aggressive") || lower.startsWith("aggressive reminder") || lower.startsWith("aggressive mode")) {
            val nextAgg = when {
                lower.contains("off") || lower.contains("disable") || lower.contains("stop") -> AggressiveReminderLevel.OFF
                lower.contains("all") || lower.contains("everything") -> AggressiveReminderLevel.ALL_ACTIVE
                else -> AggressiveReminderLevel.CRITICAL_ONLY
            }
            return BrainResult(
                reply = friendTone(settings.personality, "Aggressive Reminders set to ${nextAgg.label}.", null),
                setAggressiveLevel = nextAgg,
                savedByLocal = true
            )
        }

        if (lower == "low energy" || lower == "low energy mode" || lower == "normal energy" || lower == "normal energy mode") {
            val nextEnergy = if (lower.contains("low")) EnergyMode.LOW_ENERGY else EnergyMode.NORMAL
            return BrainResult(
                reply = friendTone(settings.personality, "Switched to ${nextEnergy.label} ${nextEnergy.emoji}.", null),
                setEnergyMode = nextEnergy,
                savedByLocal = true
            )
        }

        val remindAt = extractReminderMillis(lower)
        val negatedAlarm = lower.contains("don't add") || lower.contains("dont add") ||
            lower.contains("not an alarm") || lower.contains("no alarm") ||
            lower.contains("just a notification") || lower.contains("just notification") ||
            lower.contains("just a reminder") || lower.contains("just reminder")
        if (!negatedAlarm && (lower.contains("alarm") || lower.startsWith("ring ")) && remindAt != null) {
            val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
            val label = cleanTitle(text, lower)
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "⏰ Alarm locked in for ${fmt.format(Date(remindAt))} (\"$label\").",
                    null
                ),
                alarmsToSet = listOf(
                    ParsedAlarmAction(
                        label = label,
                        triggerAtMillis = remindAt,
                        repeatDaily = lower.contains("daily") || lower.contains("every day")
                    )
                ),
                savedByLocal = true
            )
        }

        return null
    }

    fun parseOffline(
        input: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        fallbackNote: String? = null
    ): BrainResult {
        val text = input.trim()
        val lower = text.lowercase(Locale.getDefault())

        // 1. Offline app-control shortcuts
        val switchPersonality = when {
            lower.contains("goggins") -> BotPersonality.GOGGINS_MODE
            lower.contains("gentle mode") || lower.contains("soft mode") -> BotPersonality.CHILL_GENTLE
            lower.contains("chaos mode") || lower.contains("chaos spud") -> BotPersonality.CHAOS_POTATO
            lower.contains("short mode") || lower.contains("punchy mode") -> BotPersonality.SHORT_PUNCHY
            lower.contains("buddy mode") || lower.contains("normal mode") -> BotPersonality.POTATO_PAL
            else -> null
        }
        if (switchPersonality != null && text.split(" ").size <= 8) {
            val reply = if (switchPersonality == BotPersonality.GOGGINS_MODE) {
                "Goggins mode ON 🔥 Stay hard! Quit negotiating with the easy voice in your head—what are we getting done right now?!"
            } else {
                "Switched to ${switchPersonality.displayName}!"
            }
            return BrainResult(
                reply = friendTone(switchPersonality, reply, fallbackNote),
                setPersonality = switchPersonality,
                usedFallback = true
            )
        }

        if (lower.contains("aggressive reminder") || lower.contains("aggressive mode")) {
            val nextAgg = when {
                lower.contains("off") || lower.contains("disable") || lower.contains("stop") -> AggressiveReminderLevel.OFF
                lower.contains("all") || lower.contains("everything") -> AggressiveReminderLevel.ALL_ACTIVE
                else -> AggressiveReminderLevel.CRITICAL_ONLY
            }
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "Updated Aggressive Reminders to: ${nextAgg.label}.",
                    fallbackNote
                ),
                setAggressiveLevel = nextAgg,
                usedFallback = true
            )
        }

        val energySwitch = when {
            lower.contains("low energy") || lower.contains("brain fried") || lower.contains("exhausted") ||
                lower.contains("no motivation") || lower.contains("zero motivation") -> EnergyMode.LOW_ENERGY
            lower.contains("normal energy") || lower.contains("feeling energized") || lower.contains("ready to work") ->
                EnergyMode.NORMAL
            else -> null
        }

        // 2. Loud alarm offline shortcut ("ring an alarm in 10 mins", "set alarm for 11pm")
        val remindAt = extractReminderMillis(lower)
        val negatedAlarm = lower.contains("don't add") || lower.contains("dont add") ||
            lower.contains("not an alarm") || lower.contains("no alarm") ||
            lower.contains("just a notification") || lower.contains("just notification") ||
            lower.contains("just a reminder") || lower.contains("just reminder")
        if (!negatedAlarm && (lower.contains("alarm") || lower.contains("ring ")) && remindAt != null) {
            val fmt = SimpleDateFormat("h:mm a", Locale.getDefault())
            val label = cleanTitle(text, lower)
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "⏰ Alarm locked in for ${fmt.format(Date(remindAt))} (\"$label\"). It'll ring out loud until you dismiss it!",
                    fallbackNote
                ),
                alarmsToSet = listOf(
                    ParsedAlarmAction(
                        label = label,
                        triggerAtMillis = remindAt,
                        repeatDaily = lower.contains("daily") || lower.contains("every day")
                    )
                ),
                usedFallback = true
            )
        }

        // 3. Casual greetings / feelings / venting
        val isGreeting = lower in listOf("hi", "hey", "hello", "yo", "sup", "hii", "heyy") ||
            lower.startsWith("how are you") || lower.startsWith("what's up")
        if (isGreeting) {
            val reply = if (settings.personality == BotPersonality.GOGGINS_MODE) {
                "No small talk—who's gonna carry the boats today?! Tell me what you promised yourself you'd tackle, or let's plan your next move right now."
            } else {
                "Hey! Good to hear from you. How's your head feeling right now—got a hundred ideas bouncing around, need to vent, or want a tiny 10-min spark?"
            }
            return BrainResult(
                reply = friendTone(settings.personality, reply, fallbackNote),
                usedFallback = true
            )
        }

        val isMentalHealthOrFeeling = lower.contains("i feel ") || lower.contains("feeling ") ||
            lower.contains("stressed") || lower.contains("anxious") || lower.contains("overwhelmed") ||
            lower.contains("unmotivated") || lower.contains("sad") || lower.contains("lonely") ||
            lower.contains("burned out") || lower.contains("burnt out") ||
            lower.contains("can't focus") || lower.contains("cant focus") || lower.contains("stuck") ||
            lower.contains("procrastinating") || lower.contains("scared to")
        if (isMentalHealthOrFeeling && remindAt == null) {
            val gentleVariants = listOf(
                "Thank you for telling me instead of holding it all inside. You don't have to force a huge session right now—want to break it into one tiny 2-minute step, or just take a breather?",
                "I hear how heavy that feels right now. Let's shrink the pressure: no full routine needed—what's the smallest, warmest first move you could stand?",
                "Totally valid to feel friction around this. Pick just one tiny 2-minute setup step (or pause for 10 mins guilt-free)—no need to fight the whole task at once."
            )
            val reply = if (settings.personality == BotPersonality.GOGGINS_MODE) {
                "Your mind is trying to take the easy exit because things feel heavy. That feeling isn't a stop sign—pick ONE 5-minute action right now just to prove you don't quit."
            } else {
                gentleVariants[kotlin.math.abs(text.hashCode()) % gentleVariants.size]
            }
            return BrainResult(
                reply = friendTone(settings.personality, reply, fallbackNote),
                setEnergyMode = energySwitch,
                usedFallback = true
            )
        }

        // 4. Bored / spark request
        if (lower == "bored" || lower == "spark" || lower.contains("what should i do") ||
            lower.contains("give me a task") || lower.contains("pick something")
        ) {
            val sparks = activeTasks.filter {
                if (settings.energyMode == EnergyMode.LOW_ENERGY) it.bucket == TaskBucket.MICRO_SPARK
                else it.bucket != TaskBucket.DEEP_TASK
            }
            val reply = if (sparks.isEmpty()) {
                "No sparks saved yet! Voice-dump 2 or 3 small things (like 'guitar 10 mins' or 'quick sketch') or snap a photo of your notebook list."
            } else {
                val picks = sparks.shuffled().take(3)
                val listText = picks.joinToString("\n") { "• ${it.title} (~${it.estimatedMinutes}m)" }
                "Here are a few light options:\n\n$listText\n\nPick one for 10 mins—or tell me what mood you're in."
            }
            return BrainResult(
                reply = friendTone(settings.personality, reply, fallbackNote),
                usedFallback = true
            )
        }

        // 5. General questions when offline
        val looksLikeQuestion = lower.endsWith("?") || lower.startsWith("how ") || lower.startsWith("why ") ||
            lower.startsWith("what ") || lower.startsWith("suggest") || lower.startsWith("give me ") ||
            lower.startsWith("can you ")
        if (looksLikeQuestion && !lower.contains("remind")) {
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "I'm currently in offline fallback mode so full AI chat isn't reachable. Check your internet or add a free Groq / Gemini / OpenRouter key in Settings!",
                    fallbackNote
                ),
                usedFallback = true
            )
        }

        // 6. Actionable task vs observation + context merge
        val isDailyRoutine = lower.contains("routine") || lower.contains("every day") ||
            lower.contains("everyday") || lower.contains("every night") ||
            lower.contains("every morning") || lower.contains("daily")
        val isCritical = lower.contains("must ") || lower.contains("critical") ||
            lower.contains("important") || lower.contains("aggressive")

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
                repeatDaily = if (isDailyRoutine) true else relatedExisting.repeatDaily,
                isCritical = if (isCritical) true else relatedExisting.isCritical
            )
            return BrainResult(
                reply = friendTone(
                    settings.personality,
                    "Merged that right into \"${relatedExisting.title}\" so you don't get duplicate reminders!",
                    fallbackNote
                ),
                setEnergyMode = energySwitch,
                tasksToUpdate = listOf(update),
                usedFallback = true
            )
        }

        val isConversationalPlea = lower.startsWith("help me") || lower.startsWith("bro") ||
            lower.startsWith("what") || lower.startsWith("tell me") || lower.startsWith("which ") ||
            lower.startsWith("complete ") || (text.length < 12 && remindAt == null)

        val hasActionCue = !isConversationalPlea && (remindAt != null || isDailyRoutine || lower.contains("remind") ||
            lower.contains("need to ") || lower.contains("have to ") || lower.contains("10 min") ||
            lower.contains("10m") || lower.contains("study") || lower.contains("guitar") ||
            lower.contains("draw") || lower.contains("practice") || lower.contains("clean") ||
            lower.contains("start "))

        if (!hasActionCue) {
            val shouldSaveMemory = !isConversationalPlea && text.length >= 25 &&
                !lower.contains("which model") && !lower.contains("what did you")
            val replyText = if (shouldSaveMemory) {
                "Noted that quietly in your memory vault so your head can let it go for now. Tell me more whenever you want!"
            } else {
                "I'm here with you in offline mode—give me a concrete task/time (like 'remind me at 7 am for Minoxidil') or check your online API key in Settings to chat freely!"
            }
            return BrainResult(
                reply = friendTone(settings.personality, replyText, fallbackNote),
                setEnergyMode = energySwitch,
                memoriesToSave = if (shouldSaveMemory) listOf(ParsedMemoryDraft(content = text.take(180), tag = "Observation")) else emptyList(),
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
            repeatDaily = isDailyRoutine,
            isCritical = isCritical
        )

        val timeText = remindAt?.let {
            val fmt = SimpleDateFormat("EEE h:mm a", Locale.getDefault())
            " around ${fmt.format(Date(it))}"
        } ?: ""

        val baseReply = when {
            isDailyRoutine && remindAt == null ->
                "Started \"$cleanedTitle\" as a daily routine! Drop the steps or tell me what time to remind you."
            bucket == TaskBucket.DEEP_TASK ->
                "Locked in \"$cleanedTitle\"$timeText (with a ${settings.deepWarmupMinutes}m warm-up nudge)."
            bucket == TaskBucket.IDEA_VAULT ->
                "Tucked \"$cleanedTitle\" into your Idea Vault to bring back later."
            else ->
                "Saved \"$cleanedTitle\"${if (timeText.isNotEmpty()) " for$timeText" else " (${minutes}m spark)"}."
        }

        return BrainResult(
            reply = friendTone(settings.personality, baseReply, fallbackNote),
            setEnergyMode = energySwitch,
            tasksToCreate = listOf(draft),
            usedFallback = true
        )
    }

    fun offlineProactiveFriendText(
        personality: BotPersonality,
        kind: ProactiveKind,
        task: TaskItem?,
        otherSparks: List<TaskItem>,
        memory: MemoryItem?,
        consequencesEnabled: Boolean = true
    ): String {
        val title = task?.title ?: "that task"
        val hourNow = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val consequenceTail = if (consequencesEnabled) {
            when (personality) {
                BotPersonality.GOGGINS_MODE ->
                    " If you blow this off right now, you're just reinforcing the lazy habit and making tomorrow twice as foggy. Get after it!"
                else -> when (hourNow) {
                    in 5..11 -> " Skipping it this morning just builds heavier friction for later today—even 5–10 minutes right now clears the fog."
                    in 12..16 -> " Putting it off this afternoon just stacks extra pressure onto tonight—even 5–10 minutes right now saves that headache."
                    else -> " Skipping it tonight just pushes more brain fog onto tomorrow-you—even 5–10 minutes right now saves that headache."
                }
            }
        } else ""

        return when (kind) {
            ProactiveKind.CHECKIN -> {
                val main = task?.title ?: "something tiny"
                val alt = otherSparks.firstOrNull()?.title
                val altLine = if (alt != null) " (or $alt?)" else ""
                when (personality) {
                    BotPersonality.GOGGINS_MODE ->
                        "Check-in time! Stop scrolling and lock in 10 mins on $main$altLine RIGHT NOW. Who's gonna carry the boats?!"
                    BotPersonality.PLAYFUL_COACH ->
                        "Hey! Quick side quest check—got 10 mins for $main$altLine? Zero pressure if today's chill."
                    BotPersonality.CHILL_GENTLE ->
                        "Hey, just checking in gently. If you've got 10 quiet mins, maybe $main$altLine? Okay to rest too."
                    BotPersonality.SHORT_PUNCHY ->
                        "Got 10 mins for $main$altLine? Tap Start or skip."
                    BotPersonality.CHAOS_POTATO ->
                        "psst 🥔 your potato buddy here—10 mins of $main$altLine and then you can legally stop!"
                    BotPersonality.POTATO_PAL ->
                        "Hey! Thought of you—feel like picking up $main for 10 mins$altLine? How's your day going?"
                }
            }

            ProactiveKind.DEEP_WARMUP ->
                "Friendly heads-up: you planned \"$title\" in about 15 mins. Just grab water and open your stuff—no stress yet."

            ProactiveKind.DEEP_MAIN ->
                if (personality == BotPersonality.GOGGINS_MODE) {
                    "It's go-time on \"$title\"!$consequenceTail Start the clock NOW."
                } else {
                    "Hey! Around now was when you planned \"$title\".$consequenceTail Ready to try just the first 10 mins?"
                }

            ProactiveKind.DEEP_HALFWAY ->
                "Quick mid-session wave 👋 How's \"$title\" going? In flow, stuck, or taking a breather?"

            ProactiveKind.AGGRESSIVE_FOLLOWUP ->
                if (personality == BotPersonality.GOGGINS_MODE) {
                    "Checking back on \"$title\"! You haven't marked it Done yet.$consequenceTail Did you finish it or are you stalling?!"
                } else {
                    "Hey, checking back on \"$title\"—did you get a chance to finish it yet?$consequenceTail Tap Done, or 'Doing it now' if you're in the middle of it!"
                }

            ProactiveKind.RESURFACE -> {
                val text = memory?.content ?: task?.title ?: "that idea you mentioned"
                "Random memory pop-up! Remember: \"$text\"? Still curious about it, want a 10-min try, or ready to drop it guilt-free?"
            }
        }
    }

    private fun findRelatedRecentTask(lower: String, activeTasks: List<TaskItem>): TaskItem? {
        val now = System.currentTimeMillis()
        val recent = activeTasks.filter { now - it.createdAtMillis <= 20 * 60_000L }
            .sortedByDescending { it.createdAtMillis }
        if (recent.isEmpty()) return null

        val topicKeywords = listOf("night", "morning", "evening", "routine", "study", "guitar", "draw", "sketch")
        for (task in recent) {
            val titleLower = task.title.lowercase(Locale.getDefault())
            if (topicKeywords.any { kw -> lower.contains(kw) && titleLower.contains(kw) }) return task
        }

        val isFollowUp = lower.startsWith("also ") || lower.startsWith("and ") ||
            lower.startsWith("there is ") || lower.startsWith("there are ") ||
            lower.startsWith("make it ") || lower.startsWith("change it ") ||
            lower.contains("for that") || lower.contains("on that")
        return if (isFollowUp) recent.firstOrNull() else null
    }

    private fun detectBucket(lower: String, remindAt: Long?): TaskBucket {
        if (lower.contains("someday") || lower.contains("eventually") || lower.contains("maybe ") ||
            lower.contains("idea") || lower.contains("want to try") || lower.contains("bucket list")
        ) return TaskBucket.IDEA_VAULT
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

    private fun detectCategory(lower: String): String = when {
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
        return if (bucket == TaskBucket.DEEP_TASK) 60 else defaultSpark
    }

    private fun normalizeRelativeTimeWords(lower: String): String {
        return lower
            .replace(Regex("\\bin\\s+half\\s+(?:an\\s+|a\\s+)?hour\\b"), "in 30 mins")
            .replace(Regex("\\bin\\s+(?:an|a)\\s+(hour|hr|minute|min)\\b"), "in 1 $1")
            .replace(Regex("\\bin\\s+one\\s+"), "in 1 ")
            .replace(Regex("\\bin\\s+two\\s+"), "in 2 ")
            .replace(Regex("\\bin\\s+three\\s+"), "in 3 ")
            .replace(Regex("\\bin\\s+four\\s+"), "in 4 ")
            .replace(Regex("\\bin\\s+five\\s+"), "in 5 ")
            .replace(Regex("\\bin\\s+six\\s+"), "in 6 ")
            .replace(Regex("\\bin\\s+ten\\s+"), "in 10 ")
            .replace(Regex("\\bin\\s+fifteen\\s+"), "in 15 ")
            .replace(Regex("\\bin\\s+twenty\\s+"), "in 20 ")
            .replace(Regex("\\bin\\s+thirty\\s+"), "in 30 ")
    }

    private fun extractReminderMillis(rawLower: String): Long? {
        if (rawLower.contains("ago") || rawLower.contains("yesterday")) return null
        val lower = normalizeRelativeTimeWords(rawLower)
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

        val atMatcher = Pattern.compile("(?:at|for|@)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm)?\\b").matcher(lower)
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
            val nowHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (lower.contains("next week")) {
                target.add(Calendar.DAY_OF_YEAR, 7)
            } else if (lower.contains("tomorrow")) {
                if (nowHour !in 0..3 || target.timeInMillis <= System.currentTimeMillis()) {
                    target.add(Calendar.DAY_OF_YEAR, 1)
                }
            } else if (target.timeInMillis <= System.currentTimeMillis()) {
                if (amPm == null && hour in 1..11 && hour + 12 <= 23) {
                    target.set(Calendar.HOUR_OF_DAY, hour + 12)
                    if (target.timeInMillis <= System.currentTimeMillis()) target.add(Calendar.DAY_OF_YEAR, 1)
                } else {
                    target.add(Calendar.DAY_OF_YEAR, 1)
                }
            }
            return target.timeInMillis
        }

        if (lower.contains("next week")) {
            return Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 7)
                set(Calendar.HOUR_OF_DAY, 10)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }.timeInMillis
        }

        if (lower.contains("this evening") || lower.contains("tonight") ||
            lower.contains("this afternoon") || lower.contains("this morning")
        ) {
            val defaultHour = when {
                lower.contains("this morning") -> 9
                lower.contains("this afternoon") -> 15
                lower.contains("this evening") -> 18
                else -> 20
            }
            return Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, defaultHour)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }.timeInMillis
        }

        if (lower.contains("tomorrow") || lower.contains("next day")) {
            val cal = Calendar.getInstance()
            val nowHour = cal.get(Calendar.HOUR_OF_DAY)
            if (nowHour !in 0..3) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            cal.set(Calendar.HOUR_OF_DAY, 10)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            return cal.timeInMillis
        }
        return null
    }

    private fun cleanTitle(raw: String, lowerInput: String): String {
        if (lowerInput.contains("night routine")) return "Night Routine"
        if (lowerInput.contains("morning routine")) return "Morning Routine"
        if (lowerInput.contains("evening routine")) return "Evening Routine"
        var s = raw.replace(Regex("\\s+"), " ").trim()
        val prefixes = listOf(
            "remind me to ", "remind me ", "set an alarm for ", "set alarm for ",
            "ring an alarm ", "i need to ", "i want to ", "need to ", "want to ",
            "start ", "maybe ", "this is my "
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
        }.take(75)
    }

    private fun friendTone(personality: BotPersonality, body: String, fallbackNote: String?): String {
        val prefix = when (personality) {
            BotPersonality.GOGGINS_MODE -> "🔥 "
            BotPersonality.CHAOS_POTATO -> "🥔 "
            else -> ""
        }
        val suffix = if (!fallbackNote.isNullOrBlank()) "\n\n($fallbackNote)" else ""
        return "$prefix$body$suffix"
    }

    fun tryFastLocalBubbleCommand(
        rawCommand: String,
        shelves: List<LifeShelf>
    ): BubbleCommandResult? {
        val text = rawCommand.trim()
        val lower = text.lowercase(Locale.getDefault())
        if (text.split(Regex("\\s+")).size > 10) return null

        val createMatch = Regex("^(?:create|make|add)\\s+(?:a\\s+|new\\s+)?(?:shelf|category|list)\\s+(?:called\\s+|named\\s+)?(.+)$", RegexOption.IGNORE_CASE).find(text)
        if (createMatch != null) {
            val name = createMatch.groupValues[1].trim().trim('"', '\'').take(36)
            if (name.isNotEmpty()) {
                return BubbleCommandResult(
                    reply = "Created shelf \"$name\" ✓",
                    shelfActions = listOf(ParsedShelfAction(action = "CREATE", name = name, isQuiet = true)),
                    savedByLocal = true
                )
            }
        }

        val delMatch = Regex("^(?:delete|remove)\\s+(?:the\\s+)?(?:shelf\\s+)?(.+?)(?:\\s+shelf)?$", RegexOption.IGNORE_CASE).find(text)
        if (delMatch != null && (lower.contains("shelf") || shelves.any { it.name.equals(delMatch.groupValues[1].trim(), true) })) {
            val targetName = delMatch.groupValues[1].trim().trim('"', '\'')
            val hit = shelves.firstOrNull { it.name.equals(targetName, true) }
            if (hit != null) {
                return BubbleCommandResult(
                    reply = "Removed shelf \"${hit.name}\" (kept all items safe) ✓",
                    shelfActions = listOf(ParsedShelfAction(action = "DELETE", shelfId = hit.id, name = hit.name)),
                    savedByLocal = true
                )
            }
        }
        return null
    }

    fun organizeThoughtsOffline(
        thoughts: List<ParkedThought>,
        shelves: List<LifeShelf>,
        settings: AppSettings
    ): BrainSortPlan {
        fun shelfFor(vararg hints: String, defaultFirst: Boolean = false): Long? {
            for (h in hints) {
                shelves.firstOrNull {
                    it.name.contains(h, ignoreCase = true) || it.aiRule.contains(h, ignoreCase = true)
                }?.let { return it.id }
            }
            return if (defaultFirst) shelves.firstOrNull()?.id else shelves.lastOrNull()?.id
        }

        val proposed = thoughts.map { th ->
            val low = th.rawText.lowercase(Locale.getDefault())
            val isDaily = low.contains("routine") || low.contains("daily") || low.contains("every day")
            val isBuy = low.contains("buy ") || low.contains("purchase") || low.contains("wishlist") || low.contains("order ")
            val isFuture = low.contains("next month") || low.contains("end of month") || low.contains("next 15") || low.contains("next week") || low.contains("later")
            val remindAt = extractReminderMillis(low)

            val targetShelf = when {
                isDaily -> shelfFor("routine", "habit") ?: shelves.firstOrNull()?.id
                isBuy -> shelfFor("buy", "wishlist", "shop") ?: shelfFor("idea")
                isFuture -> shelfFor("15", "month", "later", "future") ?: shelfFor("idea")
                remindAt != null -> shelfFor("today", "urgent", defaultFirst = true)
                else -> shelfFor("idea", "random", "curiosity") ?: shelves.lastOrNull()?.id
            }

            val bucket = when {
                remindAt != null || low.contains("study") -> TaskBucket.DEEP_TASK
                isBuy || isFuture -> TaskBucket.IDEA_VAULT
                else -> detectBucket(low, remindAt)
            }

            SortProposedTask(
                sourceThoughtId = th.id,
                originalThought = th.rawText,
                title = cleanTitle(th.rawText, low),
                bucket = bucket,
                targetShelfId = targetShelf,
                category = detectCategory(low),
                estimatedMinutes = extractMinutes(low, bucket, settings.defaultSparkMinutes),
                remindAtMillis = remindAt,
                repeatDaily = isDaily,
                isCritical = low.contains("must") || low.contains("urgent")
            )
        }
        return BrainSortPlan(
            summary = "Offline local sort organized ${proposed.size} thought${if (proposed.size == 1) "" else "s"} onto your shelves.",
            proposedTasks = proposed,
            usedFallback = true
        )
    }
}
