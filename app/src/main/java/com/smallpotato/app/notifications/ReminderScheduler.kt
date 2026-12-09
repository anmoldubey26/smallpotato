package com.smallpotato.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.smallpotato.app.data.PrefsStore
import com.smallpotato.app.data.SmallPotatoDb
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import java.util.Calendar

object ReminderScheduler {

    private const val REQ_TASK_BASE = 100_000
    private const val REQ_WARMUP_BASE = 200_000
    private const val REQ_HALFWAY_BASE = 300_000
    private const val REQ_CHECKIN_BASE = 400_000
    private const val REQ_RESURFACE = 500_000
    private const val REQ_TIMER_BACKUP = 600_000

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun rescheduleAll(context: Context) {
        val settings = PrefsStore(context).loadSettings()
        val db = SmallPotatoDb(context)
        db.getActiveTasks().forEach { task ->
            scheduleTaskReminders(context, task, settings)
        }
        reschedulePeriodicAlarms(context)
    }

    fun reschedulePeriodicAlarms(context: Context) {
        val settings = PrefsStore(context).loadSettings()
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // Cancel up to 10 previous check-in slots first
        for (i in 0 until 10) {
            cancelPending(am, buildCheckInPendingIntent(context, i))
        }

        if (settings.checkInsEnabled) {
            settings.checkInTimes.take(10).forEachIndexed { idx, hhmm ->
                val triggerAt = nextOccurrenceOfTime(hhmm)
                if (triggerAt != null) {
                    setSafeAlarm(am, context, triggerAt, buildCheckInPendingIntent(context, idx))
                }
            }
        }

        cancelPending(am, buildResurfacePendingIntent(context))
        if (settings.weeklyResurfaceEnabled) {
            val triggerAt = nextWeeklyOccurrence(
                settings.weeklyResurfaceDayOfWeek,
                settings.weeklyResurfaceTime
            )
            if (triggerAt != null) {
                setSafeAlarm(am, context, triggerAt, buildResurfacePendingIntent(context))
            }
        }
    }

    fun scheduleTaskReminders(context: Context, task: TaskItem, settings: AppSettings) {
        cancelTaskReminders(context, task.id)
        if (task.status != TaskStatus.ACTIVE) return
        var remindAt = task.remindAtMillis ?: return
        val now = System.currentTimeMillis()
        if (task.repeatDaily && remindAt <= now - 60_000L) {
            val cal = Calendar.getInstance().apply { timeInMillis = remindAt }
            var guard = 0
            while (cal.timeInMillis <= now + 5_000L && guard < 30) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
                guard++
            }
            remindAt = cal.timeInMillis
        }
        if (remindAt <= now - 60_000L) return

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        // Main reminder
        val mainAt = remindAt.coerceAtLeast(now + 2_000L)
        setSafeAlarm(
            am,
            context,
            mainAt,
            buildTaskPendingIntent(context, task.id, AlarmReceiver.PHASE_MAIN, REQ_TASK_BASE)
        )

        // Deep Task: 15-min warm-up + optional halfway check-in
        if (task.bucket == TaskBucket.DEEP_TASK) {
            if (settings.deepWarmupMinutes > 0 && !task.deepWarmupSent) {
                val warmupAt = remindAt - settings.deepWarmupMinutes * 60_000L
                if (warmupAt > now + 5_000L) {
                    setSafeAlarm(
                        am,
                        context,
                        warmupAt,
                        buildTaskPendingIntent(context, task.id, AlarmReceiver.PHASE_WARMUP, REQ_WARMUP_BASE)
                    )
                }
            }
            if (settings.deepHalfwayCheckInEnabled && !task.deepHalfwaySent && task.estimatedMinutes >= 20) {
                val halfwayAt = remindAt + (task.estimatedMinutes / 2L) * 60_000L
                if (halfwayAt > now + 5_000L) {
                    setSafeAlarm(
                        am,
                        context,
                        halfwayAt,
                        buildTaskPendingIntent(context, task.id, AlarmReceiver.PHASE_HALFWAY, REQ_HALFWAY_BASE)
                    )
                }
            }
        }
    }

    fun cancelTaskReminders(context: Context, taskId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelPending(am, buildTaskPendingIntent(context, taskId, AlarmReceiver.PHASE_MAIN, REQ_TASK_BASE))
        cancelPending(am, buildTaskPendingIntent(context, taskId, AlarmReceiver.PHASE_WARMUP, REQ_WARMUP_BASE))
        cancelPending(am, buildTaskPendingIntent(context, taskId, AlarmReceiver.PHASE_HALFWAY, REQ_HALFWAY_BASE))
    }

    fun scheduleTimerBackup(context: Context, endTimeMillis: Long, taskId: Long?, title: String, minutes: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TIMER_BACKUP
            putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId ?: -1L)
            putExtra(AlarmReceiver.EXTRA_TIMER_TITLE, title)
            putExtra(AlarmReceiver.EXTRA_TIMER_MINUTES, minutes)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_TIMER_BACKUP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        setSafeAlarm(am, context, endTimeMillis, pi)
    }

    fun cancelTimerBackup(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TIMER_BACKUP
        }
        val pi = PendingIntent.getBroadcast(
            context,
            REQ_TIMER_BACKUP,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        cancelPending(am, pi)
    }

    fun isInsideQuietHours(settings: AppSettings): Boolean {
        if (!settings.quietHoursEnabled) return false
        val startMin = parseHhMmToMinutes(settings.quietStart) ?: return false
        val endMin = parseHhMmToMinutes(settings.quietEnd) ?: return false
        if (startMin == endMin) return false

        val now = Calendar.getInstance()
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return if (startMin < endMin) {
            nowMin in startMin until endMin
        } else {
            // Spans midnight (e.g. 23:00 to 07:30)
            nowMin >= startMin || nowMin < endMin
        }
    }

    private fun setSafeAlarm(
        am: AlarmManager,
        context: Context,
        triggerAtMillis: Long,
        pi: PendingIntent
    ) {
        try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pi)
        }
    }

    private fun cancelPending(am: AlarmManager, pi: PendingIntent) {
        try {
            am.cancel(pi)
        } catch (_: Exception) {
        }
    }

    private fun buildTaskPendingIntent(
        context: Context,
        taskId: Long,
        phase: String,
        baseReq: Int
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TASK_REMINDER
            putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
            putExtra(AlarmReceiver.EXTRA_PHASE, phase)
        }
        val reqCode = baseReq + (taskId % 50_000L).toInt()
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildCheckInPendingIntent(context: Context, slotIndex: Int): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_CHECKIN
            putExtra(AlarmReceiver.EXTRA_SLOT_INDEX, slotIndex)
        }
        return PendingIntent.getBroadcast(
            context,
            REQ_CHECKIN_BASE + slotIndex,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildResurfacePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_RESURFACE
        }
        return PendingIntent.getBroadcast(
            context,
            REQ_RESURFACE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun nextOccurrenceOfTime(hhmm: String): Long? {
        val mins = parseHhMmToMinutes(hhmm) ?: return null
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, mins / 60)
            set(Calendar.MINUTE, mins % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= System.currentTimeMillis() + 5_000L) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    private fun nextWeeklyOccurrence(dayOfWeek: Int, hhmm: String): Long? {
        val mins = parseHhMmToMinutes(hhmm) ?: return null
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, mins / 60)
            set(Calendar.MINUTE, mins % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var guard = 0
        while ((cal.get(Calendar.DAY_OF_WEEK) != dayOfWeek || cal.timeInMillis <= System.currentTimeMillis() + 5_000L) && guard < 8) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            guard++
        }
        return cal.timeInMillis
    }

    private fun parseHhMmToMinutes(hhmm: String): Int? {
        val parts = hhmm.trim().split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }
}
