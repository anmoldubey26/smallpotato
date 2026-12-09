package com.smallpotato.app.data

import android.content.Context
import android.content.SharedPreferences
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.EnergyMode
import java.util.Calendar

class PrefsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("small_potato_prefs", Context.MODE_PRIVATE)

    fun loadSettings(): AppSettings {
        val rawTimes = prefs.getString(KEY_CHECKIN_TIMES, "09:30,14:30,19:30") ?: "09:30,14:30,19:30"
        val checkInTimes = rawTimes.split(",")
            .map { it.trim() }
            .filter { it.matches(Regex("^\\d{2}:\\d{2}$")) }

        return AppSettings(
            botName = prefs.getString(KEY_BOT_NAME, "Small Potato") ?: "Small Potato",
            geminiApiKey = prefs.getString(KEY_API_KEY, "") ?: "",
            geminiModel = prefs.getString(KEY_MODEL, "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite",
            personality = BotPersonality.fromString(prefs.getString(KEY_PERSONALITY, null)),
            customInstructions = prefs.getString(KEY_CUSTOM_INSTRUCTIONS, "") ?: "",
            voiceAutoSend = prefs.getBoolean(KEY_VOICE_AUTO_SEND, true),
            energyMode = EnergyMode.fromString(prefs.getString(KEY_ENERGY_MODE, null)),
            checkInsEnabled = prefs.getBoolean(KEY_CHECKINS_ENABLED, true),
            checkInTimes = checkInTimes,
            quietHoursEnabled = prefs.getBoolean(KEY_QUIET_ENABLED, false),
            quietStart = prefs.getString(KEY_QUIET_START, "23:00") ?: "23:00",
            quietEnd = prefs.getString(KEY_QUIET_END, "07:30") ?: "07:30",
            deepWarmupMinutes = prefs.getInt(KEY_DEEP_WARMUP_MINS, 15),
            deepHalfwayCheckInEnabled = prefs.getBoolean(KEY_DEEP_HALFWAY, true),
            defaultSparkMinutes = prefs.getInt(KEY_SPARK_MINS, 10),
            weeklyResurfaceEnabled = prefs.getBoolean(KEY_RESURFACE_ENABLED, true),
            weeklyResurfaceDayOfWeek = prefs.getInt(KEY_RESURFACE_DAY, Calendar.SUNDAY),
            weeklyResurfaceTime = prefs.getString(KEY_RESURFACE_TIME, "18:00") ?: "18:00",
            offlineFallbackOnly = prefs.getBoolean(KEY_OFFLINE_ONLY, false)
        )
    }

    fun saveSettings(settings: AppSettings) {
        prefs.edit()
            .putString(KEY_BOT_NAME, settings.botName.trim().ifEmpty { "Small Potato" })
            .putString(KEY_API_KEY, settings.geminiApiKey.trim())
            .putString(KEY_MODEL, settings.geminiModel.trim().ifEmpty { "gemini-3.5-flash-lite" })
            .putString(KEY_PERSONALITY, settings.personality.name)
            .putString(KEY_CUSTOM_INSTRUCTIONS, settings.customInstructions)
            .putBoolean(KEY_VOICE_AUTO_SEND, settings.voiceAutoSend)
            .putString(KEY_ENERGY_MODE, settings.energyMode.name)
            .putBoolean(KEY_CHECKINS_ENABLED, settings.checkInsEnabled)
            .putString(KEY_CHECKIN_TIMES, settings.checkInTimes.joinToString(","))
            .putBoolean(KEY_QUIET_ENABLED, settings.quietHoursEnabled)
            .putString(KEY_QUIET_START, settings.quietStart)
            .putString(KEY_QUIET_END, settings.quietEnd)
            .putInt(KEY_DEEP_WARMUP_MINS, settings.deepWarmupMinutes)
            .putBoolean(KEY_DEEP_HALFWAY, settings.deepHalfwayCheckInEnabled)
            .putInt(KEY_SPARK_MINS, settings.defaultSparkMinutes)
            .putBoolean(KEY_RESURFACE_ENABLED, settings.weeklyResurfaceEnabled)
            .putInt(KEY_RESURFACE_DAY, settings.weeklyResurfaceDayOfWeek)
            .putString(KEY_RESURFACE_TIME, settings.weeklyResurfaceTime)
            .putBoolean(KEY_OFFLINE_ONLY, settings.offlineFallbackOnly)
            .apply()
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

    companion object {
        private const val KEY_BOT_NAME = "bot_name"
        private const val KEY_API_KEY = "gemini_api_key"
        private const val KEY_MODEL = "gemini_model"
        private const val KEY_PERSONALITY = "bot_personality"
        private const val KEY_CUSTOM_INSTRUCTIONS = "custom_instructions"
        private const val KEY_VOICE_AUTO_SEND = "voice_auto_send"
        private const val KEY_ENERGY_MODE = "energy_mode"
        private const val KEY_CHECKINS_ENABLED = "checkins_enabled"
        private const val KEY_CHECKIN_TIMES = "checkin_times"
        private const val KEY_QUIET_ENABLED = "quiet_enabled"
        private const val KEY_QUIET_START = "quiet_start"
        private const val KEY_QUIET_END = "quiet_end"
        private const val KEY_DEEP_WARMUP_MINS = "deep_warmup_mins"
        private const val KEY_DEEP_HALFWAY = "deep_halfway"
        private const val KEY_SPARK_MINS = "spark_mins"
        private const val KEY_RESURFACE_ENABLED = "resurface_enabled"
        private const val KEY_RESURFACE_DAY = "resurface_day"
        private const val KEY_RESURFACE_TIME = "resurface_time"
        private const val KEY_OFFLINE_ONLY = "offline_only"

        private const val KEY_TIMER_RUNNING = "timer_running"
        private const val KEY_TIMER_TASK_ID = "timer_task_id"
        private const val KEY_TIMER_TITLE = "timer_title"
        private const val KEY_TIMER_END = "timer_end"
        private const val KEY_TIMER_TOTAL = "timer_total"
        private const val KEY_WIDGET_SPARK_ID = "widget_spark_id"
    }
}
