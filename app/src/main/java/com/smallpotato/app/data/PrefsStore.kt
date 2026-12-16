package com.smallpotato.app.data

import android.content.Context
import android.content.SharedPreferences
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AggressiveReminderLevel
import com.smallpotato.app.model.AiProvider
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BehaviorMetrics
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.ResurfaceSource
import com.smallpotato.app.model.TokenUsageStats
import com.smallpotato.app.model.UserPatternProfile
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class PrefsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("small_potato_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val rawTimes = prefs.getString(KEY_CHECKIN_TIMES, "09:30,14:30,19:30") ?: "09:30,14:30,19:30"
        val checkInTimes = rawTimes.split(",")
            .map { it.trim() }
            .filter { it.matches(Regex("^\\d{2}:\\d{2}$")) }

        val rawDays = prefs.getString(KEY_RESURFACE_DAYS, null)
        val parsedDays = if (rawDays != null) {
            rawDays.split(",").mapNotNull { it.trim().toIntOrNull() }
                .filter { it in Calendar.SUNDAY..Calendar.SATURDAY }
                .toSet()
        } else {
            val legacyDay = prefs.getInt(KEY_RESURFACE_DAY, Calendar.SUNDAY)
            setOf(legacyDay.coerceIn(Calendar.SUNDAY, Calendar.SATURDAY))
        }

        return AppSettings(
            botName = prefs.getString(KEY_BOT_NAME, "Small Potato") ?: "Small Potato",
            primaryProvider = AiProvider.fromString(prefs.getString(KEY_PRIMARY_PROVIDER, null)),
            autoSwitchProviders = prefs.getBoolean(KEY_AUTO_SWITCH, true),
            ecoTokenSaver = prefs.getBoolean(KEY_ECO_TOKEN_SAVER, true),
            aiBackgroundNudges = prefs.getBoolean(KEY_AI_BG_NUDGES, false),
            geminiApiKey = prefs.getString(KEY_API_KEY, "") ?: "",
            geminiModel = prefs.getString(KEY_MODEL, "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite",
            groqApiKey = prefs.getString(KEY_GROQ_KEY, "") ?: "",
            groqModel = prefs.getString(KEY_GROQ_MODEL, "llama-3.3-70b-versatile") ?: "llama-3.3-70b-versatile",
            openRouterApiKey = prefs.getString(KEY_OR_KEY, "") ?: "",
            openRouterModel = prefs.getString(KEY_OR_MODEL, "mistralai/mistral-small-3.1-24b-instruct:free")
                ?: "mistralai/mistral-small-3.1-24b-instruct:free",
            mistralApiKey = prefs.getString(KEY_MISTRAL_KEY, "") ?: "",
            mistralModel = prefs.getString(KEY_MISTRAL_MODEL, "mistral-small-latest") ?: "mistral-small-latest",
            personality = BotPersonality.fromString(prefs.getString(KEY_PERSONALITY, null)),
            customInstructions = prefs.getString(KEY_CUSTOM_INSTRUCTIONS, "") ?: "",
            voiceAutoSend = prefs.getBoolean(KEY_VOICE_AUTO_SEND, true),
            useWhisperVoice = prefs.getBoolean(KEY_USE_WHISPER, true),
            streamReplies = prefs.getBoolean(KEY_STREAM_REPLIES, true),
            energyMode = EnergyMode.fromString(prefs.getString(KEY_ENERGY_MODE, null)),
            checkInsEnabled = prefs.getBoolean(KEY_CHECKINS_ENABLED, true),
            checkInTimes = checkInTimes,
            quietHoursEnabled = prefs.getBoolean(KEY_QUIET_ENABLED, false),
            quietStart = prefs.getString(KEY_QUIET_START, "23:00") ?: "23:00",
            quietEnd = prefs.getString(KEY_QUIET_END, "07:30") ?: "07:30",
            deepWarmupMinutes = prefs.getInt(KEY_DEEP_WARMUP_MINS, 15),
            deepHalfwayCheckInEnabled = prefs.getBoolean(KEY_DEEP_HALFWAY, true),
            defaultSparkMinutes = prefs.getInt(KEY_SPARK_MINS, 10),
            aggressiveLevel = AggressiveReminderLevel.fromString(prefs.getString(KEY_AGGRESSIVE_LEVEL, null)),
            aggressiveIntervalMinutes = prefs.getInt(KEY_AGGRESSIVE_INTERVAL, 15),
            consequenceMotivationEnabled = prefs.getBoolean(KEY_CONSEQUENCE_ENABLED, true),
            weeklyResurfaceEnabled = prefs.getBoolean(KEY_RESURFACE_ENABLED, true),
            resurfaceDaysOfWeek = parsedDays.ifEmpty { setOf(Calendar.SUNDAY) },
            weeklyResurfaceTime = prefs.getString(KEY_RESURFACE_TIME, "18:00") ?: "18:00",
            resurfaceCount = prefs.getInt(KEY_RESURFACE_COUNT, 2).coerceIn(1, 3),
            resurfaceSource = ResurfaceSource.fromString(prefs.getString(KEY_RESURFACE_SOURCE, null)),
            resurfaceMinAgeDays = prefs.getInt(KEY_RESURFACE_MIN_AGE, 3),
            offlineFallbackOnly = prefs.getBoolean(KEY_OFFLINE_ONLY, false),
            autoApplyBrainSort = prefs.getBoolean(KEY_AUTO_APPLY_SORT, true),
            tutorialEnabled = prefs.getBoolean(KEY_TUTORIAL_ENABLED, true),
            tutorialSeenVersion = prefs.getInt(KEY_TUTORIAL_SEEN_VER, 0)
        )
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_BOT_NAME, settings.botName.trim().ifEmpty { "Small Potato" })
            .putString(KEY_PRIMARY_PROVIDER, settings.primaryProvider.name)
            .putBoolean(KEY_AUTO_SWITCH, settings.autoSwitchProviders)
            .putBoolean(KEY_ECO_TOKEN_SAVER, settings.ecoTokenSaver)
            .putBoolean(KEY_AI_BG_NUDGES, settings.aiBackgroundNudges)
            .putString(KEY_API_KEY, settings.geminiApiKey.trim())
            .putString(KEY_MODEL, settings.geminiModel.trim().ifEmpty { "gemini-3.5-flash-lite" })
            .putString(KEY_GROQ_KEY, settings.groqApiKey.trim())
            .putString(KEY_GROQ_MODEL, settings.groqModel.trim().ifEmpty { "llama-3.3-70b-versatile" })
            .putString(KEY_OR_KEY, settings.openRouterApiKey.trim())
            .putString(KEY_OR_MODEL, settings.openRouterModel.trim().ifEmpty { "mistralai/mistral-small-3.1-24b-instruct:free" })
            .putString(KEY_MISTRAL_KEY, settings.mistralApiKey.trim())
            .putString(KEY_MISTRAL_MODEL, settings.mistralModel.trim().ifEmpty { "mistral-small-latest" })
            .putString(KEY_PERSONALITY, settings.personality.name)
            .putString(KEY_CUSTOM_INSTRUCTIONS, settings.customInstructions)
            .putBoolean(KEY_VOICE_AUTO_SEND, settings.voiceAutoSend)
            .putBoolean(KEY_USE_WHISPER, settings.useWhisperVoice)
            .putBoolean(KEY_STREAM_REPLIES, settings.streamReplies)
            .putString(KEY_ENERGY_MODE, settings.energyMode.name)
            .putBoolean(KEY_CHECKINS_ENABLED, settings.checkInsEnabled)
            .putString(KEY_CHECKIN_TIMES, settings.checkInTimes.joinToString(","))
            .putBoolean(KEY_QUIET_ENABLED, settings.quietHoursEnabled)
            .putString(KEY_QUIET_START, settings.quietStart)
            .putString(KEY_QUIET_END, settings.quietEnd)
            .putInt(KEY_DEEP_WARMUP_MINS, settings.deepWarmupMinutes)
            .putBoolean(KEY_DEEP_HALFWAY, settings.deepHalfwayCheckInEnabled)
            .putInt(KEY_SPARK_MINS, settings.defaultSparkMinutes)
            .putString(KEY_AGGRESSIVE_LEVEL, settings.aggressiveLevel.name)
            .putInt(KEY_AGGRESSIVE_INTERVAL, settings.aggressiveIntervalMinutes)
            .putBoolean(KEY_CONSEQUENCE_ENABLED, settings.consequenceMotivationEnabled)
            .putBoolean(KEY_RESURFACE_ENABLED, settings.weeklyResurfaceEnabled)
            .putString(KEY_RESURFACE_DAYS, settings.resurfaceDaysOfWeek.sorted().joinToString(","))
            .putString(KEY_RESURFACE_TIME, settings.weeklyResurfaceTime)
            .putInt(KEY_RESURFACE_COUNT, settings.resurfaceCount)
            .putString(KEY_RESURFACE_SOURCE, settings.resurfaceSource.name)
            .putInt(KEY_RESURFACE_MIN_AGE, settings.resurfaceMinAgeDays)
            .putBoolean(KEY_OFFLINE_ONLY, settings.offlineFallbackOnly)
            .putBoolean(KEY_AUTO_APPLY_SORT, settings.autoApplyBrainSort)
            .putBoolean(KEY_TUTORIAL_ENABLED, settings.tutorialEnabled)
            .putInt(KEY_TUTORIAL_SEEN_VER, settings.tutorialSeenVersion)
            .apply()
    }

    fun loadPatternProfile(): UserPatternProfile {
        val rawHours = prefs.getString(KEY_PATTERN_HOURS, "") ?: ""
        val hourMap = rawHours.split(",")
            .mapNotNull { entry ->
                val parts = entry.split(":")
                if (parts.size == 2) {
                    val h = parts[0].toIntOrNull()
                    val c = parts[1].toIntOrNull()
                    if (h != null && c != null && h in 0..23) h to c else null
                } else null
            }.toMap()
        return UserPatternProfile(
            learnedSummary = prefs.getString(KEY_PATTERN_SUMMARY, "") ?: "",
            totalCompleted = prefs.getInt(KEY_PATTERN_COMPLETED, 0),
            totalSnoozed = prefs.getInt(KEY_PATTERN_SNOOZED, 0),
            activeHourCounts = hourMap,
            messagesSinceLastSynthesis = prefs.getInt(KEY_PATTERN_MSG_COUNT, 0)
        )
    }

    fun savePatternProfile(profile: UserPatternProfile) {
        val serializedHours = profile.activeHourCounts.entries
            .joinToString(",") { "${it.key}:${it.value}" }
        prefs.edit()
            .putString(KEY_PATTERN_SUMMARY, profile.learnedSummary)
            .putInt(KEY_PATTERN_COMPLETED, profile.totalCompleted)
            .putInt(KEY_PATTERN_SNOOZED, profile.totalSnoozed)
            .putString(KEY_PATTERN_HOURS, serializedHours)
            .putInt(KEY_PATTERN_MSG_COUNT, profile.messagesSinceLastSynthesis)
            .apply()
    }

    fun loadTokenUsageStats(): TokenUsageStats {
        val today = todayDayKey()
        val storedDay = prefs.getString(KEY_USAGE_DAY, "") ?: ""
        if (storedDay != today) {
            return TokenUsageStats(dayKey = today)
        }
        return TokenUsageStats(
            dayKey = today,
            requestsToday = prefs.getInt(KEY_USAGE_REQUESTS, 0),
            promptTokensToday = prefs.getLong(KEY_USAGE_PROMPT_TOKENS, 0L),
            outputTokensToday = prefs.getLong(KEY_USAGE_OUTPUT_TOKENS, 0L),
            cachedTokensToday = prefs.getLong(KEY_USAGE_CACHED_TOKENS, 0L),
            savedCallsToday = prefs.getInt(KEY_USAGE_SAVED_CALLS, 0)
        )
    }

    fun recordApiUsage(promptTokens: Int, outputTokens: Int, cachedTokens: Int): TokenUsageStats {
        val cur = loadTokenUsageStats()
        val next = cur.copy(
            requestsToday = cur.requestsToday + 1,
            promptTokensToday = cur.promptTokensToday + promptTokens.coerceAtLeast(0),
            outputTokensToday = cur.outputTokensToday + outputTokens.coerceAtLeast(0),
            cachedTokensToday = cur.cachedTokensToday + cachedTokens.coerceAtLeast(0)
        )
        saveTokenUsageStats(next)
        return next
    }

    fun recordSavedCall(): TokenUsageStats {
        val cur = loadTokenUsageStats()
        val next = cur.copy(savedCallsToday = cur.savedCallsToday + 1)
        saveTokenUsageStats(next)
        return next
    }

    private fun saveTokenUsageStats(stats: TokenUsageStats) {
        prefs.edit()
            .putString(KEY_USAGE_DAY, stats.dayKey)
            .putInt(KEY_USAGE_REQUESTS, stats.requestsToday)
            .putLong(KEY_USAGE_PROMPT_TOKENS, stats.promptTokensToday)
            .putLong(KEY_USAGE_OUTPUT_TOKENS, stats.outputTokensToday)
            .putLong(KEY_USAGE_CACHED_TOKENS, stats.cachedTokensToday)
            .putInt(KEY_USAGE_SAVED_CALLS, stats.savedCallsToday)
            .apply()
    }

    fun loadBehaviorMetrics(): BehaviorMetrics {
        return BehaviorMetrics(
            completedByHour = decodeIntMap(prefs.getString(KEY_BH_COMPLETED_HR, "")),
            snoozedByHour = decodeIntMap(prefs.getString(KEY_BH_SNOOZED_HR, "")),
            parkedByHour = decodeIntMap(prefs.getString(KEY_BH_PARKED_HR, "")),
            skipReasons = decodeStringMap(prefs.getString(KEY_BH_SKIP_REASONS, "")),
            lastPrivateReport = prefs.getString(KEY_BH_REPORT, "") ?: "",
            lastReportGeneratedAtMillis = prefs.getLong(KEY_BH_REPORT_TS, 0L)
        )
    }

    fun saveBehaviorMetrics(m: BehaviorMetrics) {
        prefs.edit()
            .putString(KEY_BH_COMPLETED_HR, encodeIntMap(m.completedByHour))
            .putString(KEY_BH_SNOOZED_HR, encodeIntMap(m.snoozedByHour))
            .putString(KEY_BH_PARKED_HR, encodeIntMap(m.parkedByHour))
            .putString(KEY_BH_SKIP_REASONS, encodeStringMap(m.skipReasons))
            .putString(KEY_BH_REPORT, m.lastPrivateReport)
            .putLong(KEY_BH_REPORT_TS, m.lastReportGeneratedAtMillis)
            .apply()
    }

    fun getDismissedChipsToday(): Set<String> {
        val today = todayDayKey()
        if (prefs.getString(KEY_DISMISSED_CHIPS_DAY, "") != today) return emptySet()
        val raw = prefs.getString(KEY_DISMISSED_CHIPS, "") ?: ""
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun dismissChipForToday(chipId: String): Set<String> {
        val today = todayDayKey()
        val next = (getDismissedChipsToday() + chipId).sorted()
        prefs.edit()
            .putString(KEY_DISMISSED_CHIPS_DAY, today)
            .putString(KEY_DISMISSED_CHIPS, next.joinToString(","))
            .apply()
        return next.toSet()
    }

    private fun decodeIntMap(raw: String?): Map<Int, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(",").mapNotNull { entry ->
            val parts = entry.split(":")
            if (parts.size == 2) {
                val k = parts[0].toIntOrNull()
                val v = parts[1].toIntOrNull()
                if (k != null && v != null) k to v else null
            } else null
        }.toMap()
    }

    private fun encodeIntMap(map: Map<Int, Int>): String =
        map.entries.joinToString(",") { "${it.key}:${it.value}" }

    private fun decodeStringMap(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        return raw.split(",").mapNotNull { entry ->
            val parts = entry.split("=")
            if (parts.size == 2) {
                val k = parts[0].trim()
                val v = parts[1].trim().toIntOrNull()
                if (k.isNotEmpty() && v != null) k to v else null
            } else null
        }.toMap()
    }

    private fun encodeStringMap(map: Map<String, Int>): String =
        map.entries.joinToString(",") { "${it.key}=${it.value}" }

    private fun todayDayKey(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun getCurrentThreadId(): Long = prefs.getLong(KEY_ACTIVE_THREAD_ID, 1L)

    fun setCurrentThreadId(id: Long) {
        prefs.edit().putLong(KEY_ACTIVE_THREAD_ID, id).apply()
    }

    fun saveActiveTimer(state: ActiveTimerState) {
        prefs.edit()
            .putBoolean(KEY_TIMER_RUNNING, state.isRunning)
            .putLong(KEY_TIMER_TASK_ID, state.taskId ?: -1L)
            .putString(KEY_TIMER_TITLE, state.title)
            .putLong(KEY_TIMER_END, state.endTimeMillis)
            .putLong(KEY_TIMER_TOTAL, state.totalDurationMillis)
            .apply()
    }

    fun loadActiveTimer(): ActiveTimerState {
        val running = prefs.getBoolean(KEY_TIMER_RUNNING, false)
        val end = prefs.getLong(KEY_TIMER_END, 0L)
        if (!running || end <= System.currentTimeMillis()) {
            return ActiveTimerState(isRunning = false)
        }
        val taskIdRaw = prefs.getLong(KEY_TIMER_TASK_ID, -1L)
        return ActiveTimerState(
            isRunning = true,
            taskId = if (taskIdRaw > 0L) taskIdRaw else null,
            title = prefs.getString(KEY_TIMER_TITLE, "10-Min Spark") ?: "10-Min Spark",
            endTimeMillis = end,
            totalDurationMillis = prefs.getLong(KEY_TIMER_TOTAL, 10 * 60_000L)
        )
    }

    fun clearActiveTimer() {
        prefs.edit()
            .putBoolean(KEY_TIMER_RUNNING, false)
            .remove(KEY_TIMER_TASK_ID)
            .remove(KEY_TIMER_TITLE)
            .remove(KEY_TIMER_END)
            .apply()
    }

    fun getWidgetSparkId(): Long = prefs.getLong(KEY_WIDGET_SPARK_ID, -1L)

    fun setWidgetSparkId(id: Long) {
        prefs.edit().putLong(KEY_WIDGET_SPARK_ID, id).apply()
    }

    fun savePendingCameraPath(path: String?) {
        prefs.edit().apply {
            if (path.isNullOrBlank()) remove(KEY_PENDING_CAMERA_PATH)
            else putString(KEY_PENDING_CAMERA_PATH, path)
        }.apply()
    }

    fun getPendingCameraPath(): String? = prefs.getString(KEY_PENDING_CAMERA_PATH, null)

    companion object {
        private const val KEY_BOT_NAME = "bot_name"
        private const val KEY_PRIMARY_PROVIDER = "primary_provider"
        private const val KEY_AUTO_SWITCH = "auto_switch_providers"
        private const val KEY_ECO_TOKEN_SAVER = "eco_token_saver"
        private const val KEY_AI_BG_NUDGES = "ai_background_nudges"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_MODEL = "gemini_model"
        private const val KEY_GROQ_KEY = "groq_api_key"
        private const val KEY_GROQ_MODEL = "groq_model"
        private const val KEY_OR_KEY = "openrouter_api_key"
        private const val KEY_OR_MODEL = "openrouter_model"
        private const val KEY_MISTRAL_KEY = "mistral_api_key"
        private const val KEY_MISTRAL_MODEL = "mistral_model"
        private const val KEY_PERSONALITY = "bot_personality"
        private const val KEY_CUSTOM_INSTRUCTIONS = "custom_instructions"
        private const val KEY_VOICE_AUTO_SEND = "voice_auto_send"
        private const val KEY_USE_WHISPER = "use_whisper_voice"
        private const val KEY_STREAM_REPLIES = "stream_replies"
        private const val KEY_ENERGY_MODE = "energy_mode"
        private const val KEY_CHECKINS_ENABLED = "checkins_enabled"
        private const val KEY_CHECKIN_TIMES = "checkin_times"
        private const val KEY_QUIET_ENABLED = "quiet_enabled"
        private const val KEY_QUIET_START = "quiet_start"
        private const val KEY_QUIET_END = "quiet_end"
        private const val KEY_DEEP_WARMUP_MINS = "deep_warmup_mins"
        private const val KEY_DEEP_HALFWAY = "deep_halfway"
        private const val KEY_SPARK_MINS = "spark_mins"
        private const val KEY_AGGRESSIVE_LEVEL = "aggressive_level"
        private const val KEY_AGGRESSIVE_INTERVAL = "aggressive_interval"
        private const val KEY_CONSEQUENCE_ENABLED = "consequence_enabled"
        private const val KEY_RESURFACE_ENABLED = "resurface_enabled"
        private const val KEY_RESURFACE_DAY = "resurface_day"
        private const val KEY_RESURFACE_DAYS = "resurface_days"
        private const val KEY_RESURFACE_TIME = "resurface_time"
        private const val KEY_RESURFACE_COUNT = "resurface_count"
        private const val KEY_RESURFACE_SOURCE = "resurface_source"
        private const val KEY_RESURFACE_MIN_AGE = "resurface_min_age"
        private const val KEY_OFFLINE_ONLY = "offline_only"
        private const val KEY_AUTO_APPLY_SORT = "auto_apply_sort"
        private const val KEY_TUTORIAL_ENABLED = "tutorial_enabled"
        private const val KEY_TUTORIAL_SEEN_VER = "tutorial_seen_ver"

        private const val KEY_BH_COMPLETED_HR = "bh_completed_hr"
        private const val KEY_BH_SNOOZED_HR = "bh_snoozed_hr"
        private const val KEY_BH_PARKED_HR = "bh_parked_hr"
        private const val KEY_BH_SKIP_REASONS = "bh_skip_reasons"
        private const val KEY_BH_REPORT = "bh_report"
        private const val KEY_BH_REPORT_TS = "bh_report_ts"
        private const val KEY_DISMISSED_CHIPS_DAY = "dismissed_chips_day"
        private const val KEY_DISMISSED_CHIPS = "dismissed_chips"

        private const val KEY_PATTERN_SUMMARY = "pattern_summary"
        private const val KEY_PATTERN_COMPLETED = "pattern_completed"
        private const val KEY_PATTERN_SNOOZED = "pattern_snoozed"
        private const val KEY_PATTERN_HOURS = "pattern_hours"
        private const val KEY_PATTERN_MSG_COUNT = "pattern_msg_count"
        private const val KEY_ACTIVE_THREAD_ID = "active_thread_id"

        private const val KEY_TIMER_RUNNING = "timer_running"
        private const val KEY_TIMER_TASK_ID = "timer_task_id"
        private const val KEY_TIMER_TITLE = "timer_title"
        private const val KEY_TIMER_END = "timer_end"
        private const val KEY_TIMER_TOTAL = "timer_total"
        private const val KEY_WIDGET_SPARK_ID = "widget_spark_id"
        private const val KEY_PENDING_CAMERA_PATH = "pending_camera_path"

        private const val KEY_USAGE_DAY = "usage_day"
        private const val KEY_USAGE_REQUESTS = "usage_requests"
        private const val KEY_USAGE_PROMPT_TOKENS = "usage_prompt_tokens"
        private const val KEY_USAGE_OUTPUT_TOKENS = "usage_output_tokens"
        private const val KEY_USAGE_CACHED_TOKENS = "usage_cached_tokens"
        private const val KEY_USAGE_SAVED_CALLS = "usage_saved_calls"
    }
}
