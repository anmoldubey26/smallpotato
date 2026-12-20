package com.smallpotato.app.notifications

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.data.PrefsStore
import com.smallpotato.app.data.SmallPotatoDb
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.LoudAlarmItem
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import java.util.Calendar

object ReminderScheduler {

    private const val REQ_TASK_BASE = 100_000
    private const val REQ_WARMUP_BASE = 200_000
    private const val REQ_HALFWAY_BASE = 300_000
    private const val REQ_CHECKIN_BASE = 400_000
    private const val REQ_RESURFACE_BASE = 500_000
    private const val REQ_TIMER_BACKUP = 600_000
    private const val REQ_LOUD_ALARM_BASE = 700_000
    private const val REQ_AGGRESSIVE_BASE = 800_000
    private const val REQ_MIDNIGHT_ROLLOVER = 900_000

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun rescheduleAll(context: Context) {
        val settings = PrefsStore(context).loadSettings()
        val db = SmallPotatoDb(context)
        AppRepository.rolloverIncompleteTasksToToday(context, db, settings)
        db.getActiveTasks().forEach { task ->
            scheduleTaskReminders(context, task, settings)
        }
        db.getAllAlarms().filter { it.enabled }.forEach { alarm ->
            scheduleLoudAlarm(context, alarm)
        }
        reschedulePeriodicAlarms(context)
    }

    fun reschedulePeriodicAlarms(context: Context) {
        val settings = PrefsStore(context).loadSettings()
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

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

        // Cancel all 7 possible day-of-week resurface slots, then schedule selected days (1..7 days!)
        for (day in Calendar.SUNDAY..Calendar.SATURDAY) {
            cancelPending(am, buildResurfacePendingIntent(context, day))
        }
        if (settings.weeklyResurfaceEnabled) {
            settings.resurfaceDaysOfWeek.forEach { day ->
                if (day in Calendar.SUNDAY..Calendar.SATURDAY) {
                    val triggerAt = nextWeeklyOccurrence(day, settings.weeklyResurfaceTime)
                    if (triggerAt != null) {
                        setSafeAlarm(am, context, triggerAt, buildResurfacePendingIntent(context, day))
                    }
                }
            }
        }

        val rolloverPi = buildMidnightRolloverPendingIntent(context)
        cancelPending(am, rolloverPi)
        nextOccurrenceOfTime("00:01")?.let { midnightTrigger ->
            setSafeAlarm(am, context, midnightTrigger, rolloverPi)
        }
    }

    fun scheduleTaskReminders(context: Context, task: TaskItem, settings: AppSettings) {
        cancelTaskReminders(context, task.id)
        if (task.status != TaskStatus.ACTIVE) return
        var remindAt = task.remindAtMillis ?: return
        val now = System.currentTimeMillis()
        // Prevent double-firing when Android delivers a one-off alarm slightly early (e.g. 08:58 for 09:00) and rescheduleAll runs
        if (!task.repeatDaily && task.lastNudgedAtMillis != null && task.lastNudgedAtMillis >= remindAt - 5 * 60_000L) {
            return
        }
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

        val mainAt = remindAt.coerceAtLeast(now + 2_000L)
        setSafeAlarm(
            am,
            context,
            mainAt,
            buildTaskPendingIntent(context, task.id, AlarmReceiver.PHASE_MAIN, REQ_TASK_BASE)
        )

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
        cancelAggressiveFollowup(context, taskId)
    }

    fun scheduleAggressiveFollowup(context: Context, taskId: Long, delayMinutes: Int) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = System.currentTimeMillis() + delayMinutes.coerceIn(5, 120) * 60_000L
        setSafeAlarm(am, context, triggerAt, buildAggressivePendingIntent(context, taskId))
    }

    fun cancelAggressiveFollowup(context: Context, taskId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelPending(am, buildAggressivePendingIntent(context, taskId))
    }

    fun scheduleLoudAlarm(context: Context, alarm: LoudAlarmItem) {
        cancelLoudAlarm(context, alarm.id)
        if (!alarm.enabled) return
        var triggerAt = alarm.triggerAtMillis
        val now = System.currentTimeMillis()
        if (alarm.repeatDaily && triggerAt <= now + 2_000L) {
            val cal = Calendar.getInstance().apply { timeInMillis = triggerAt }
            var guard = 0
            while (cal.timeInMillis <= now + 2_000L && guard < 30) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
                guard++
            }
            triggerAt = cal.timeInMillis
        }
        if (triggerAt <= now - 30_000L) return

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = buildLoudAlarmPendingIntent(context, alarm.id, alarm.label)
        val safeTrigger = triggerAt.coerceAtLeast(now + 2_000L)
        try {
            if (canScheduleExactAlarms(context)) {
                am.setAlarmClock(AlarmManager.AlarmClockInfo(safeTrigger, pi), pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, safeTrigger, pi)
        }
    }

    fun cancelLoudAlarm(context: Context, alarmId: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        cancelPending(am, buildLoudAlarmPendingIntent(context, alarmId, ""))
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
            nowMin >= startMin || nowMin < endMin
        }
    }

    private fun setSafeAlarm(am: AlarmManager, context: Context, triggerAtMillis: Long, pi: PendingIntent) {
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

    private fun buildTaskPendingIntent(context: Context, taskId: Long, phase: String, baseReq: Int): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_TASK_REMINDER
            putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
            putExtra(AlarmReceiver.EXTRA_PHASE, phase)
        }
        val reqCode = baseReq + (taskId % 50_000L).toInt()
        return PendingIntent.getBroadcast(context, reqCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildAggressivePendingIntent(context: Context, taskId: Long): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_AGGRESSIVE_FOLLOWUP
            putExtra(AlarmReceiver.EXTRA_TASK_ID, taskId)
        }
        val reqCode = REQ_AGGRESSIVE_BASE + (taskId % 50_000L).toInt()
        return PendingIntent.getBroadcast(context, reqCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildLoudAlarmPendingIntent(context: Context, alarmId: Long, label: String): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_LOUD_ALARM
            putExtra(AlarmReceiver.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmReceiver.EXTRA_TIMER_TITLE, label)
        }
        val reqCode = REQ_LOUD_ALARM_BASE + (alarmId % 50_000L).toInt()
        return PendingIntent.getBroadcast(context, reqCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildCheckInPendingIntent(context: Context, slotIndex: Int): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_CHECKIN
            putExtra(AlarmReceiver.EXTRA_SLOT_INDEX, slotIndex)
        }
        return PendingIntent.getBroadcast(context, REQ_CHECKIN_BASE + slotIndex, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildResurfacePendingIntent(context: Context, dayOfWeek: Int): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_RESURFACE
            putExtra(AlarmReceiver.EXTRA_SLOT_INDEX, dayOfWeek)
        }
        return PendingIntent.getBroadcast(context, REQ_RESURFACE_BASE + dayOfWeek, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun buildMidnightRolloverPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_MIDNIGHT_ROLLOVER
        }
        return PendingIntent.getBroadcast(context, REQ_MIDNIGHT_ROLLOVER, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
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
