package com.smallpotato.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.TaskStatus

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val repo = AppRepository.get(context)
        val settings = repo.settings.value

        when (intent.action) {
            ACTION_TASK_REMINDER -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                val phase = intent.getStringExtra(EXTRA_PHASE) ?: PHASE_MAIN
                val task = repo.db.getTaskById(taskId) ?: return
                if (task.status != TaskStatus.ACTIVE) return

                NotificationHelper.showDeepTaskNotification(
                    context = context,
                    task = task,
                    phase = phase,
                    warmupMins = settings.deepWarmupMinutes
                )
                val updated = when (phase) {
                    PHASE_WARMUP -> task.copy(deepWarmupSent = true, lastNudgedAtMillis = System.currentTimeMillis())
                    PHASE_HALFWAY -> task.copy(deepHalfwaySent = true, lastNudgedAtMillis = System.currentTimeMillis())
                    else -> task.copy(lastNudgedAtMillis = System.currentTimeMillis())
                }
                repo.db.updateTask(updated)
                repo.refreshAll()
            }

            ACTION_CHECKIN -> {
                ReminderScheduler.reschedulePeriodicAlarms(context)
                if (!settings.checkInsEnabled || ReminderScheduler.isInsideQuietHours(settings)) return

                val picks = repo.db.getSparkSuggestions(settings.energyMode, limit = 3)
                if (picks.isNotEmpty()) {
                    NotificationHelper.showSparkCheckInNotification(context, picks, settings.personality)
                    val top = picks.first()
                    repo.db.updateTask(top.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                    repo.refreshAll()
                }
            }

            ACTION_RESURFACE -> {
                ReminderScheduler.reschedulePeriodicAlarms(context)
                if (!settings.weeklyResurfaceEnabled || ReminderScheduler.isInsideQuietHours(settings)) return

                val candidate = repo.db.getResurfaceCandidates(limit = 1).firstOrNull() ?: return
                NotificationHelper.showWeeklyResurfaceNotification(context, candidate)
                repo.db.updateTask(candidate.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                repo.refreshAll()
            }

            ACTION_TIMER_BACKUP -> {
                val timer = repo.prefs.loadActiveTimer()
                if (timer.isRunning && timer.endTimeMillis <= System.currentTimeMillis() + 2_000L) {
                    val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L).takeIf { it > 0L }
                    val title = intent.getStringExtra(EXTRA_TIMER_TITLE) ?: timer.title
                    val mins = intent.getIntExtra(EXTRA_TIMER_MINUTES, 10)
                    repo.setTimerState(ActiveTimerState(isRunning = false))
                    NotificationHelper.showTimerCompleteNotification(context, taskId, title, mins)
                }
            }
        }
    }

    companion object {
        const val ACTION_TASK_REMINDER = "com.smallpotato.app.ALARM_TASK_REMINDER"
        const val ACTION_CHECKIN = "com.smallpotato.app.ALARM_CHECKIN"
        const val ACTION_RESURFACE = "com.smallpotato.app.ALARM_RESURFACE"
        const val ACTION_TIMER_BACKUP = "com.smallpotato.app.ALARM_TIMER_BACKUP"

        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_PHASE = "phase"
        const val EXTRA_SLOT_INDEX = "slot_index"
        const val EXTRA_TIMER_TITLE = "timer_title"
        const val EXTRA_TIMER_MINUTES = "timer_minutes"

        const val PHASE_WARMUP = "WARMUP"
        const val PHASE_MAIN = "MAIN"
        const val PHASE_HALFWAY = "HALFWAY"
    }
}
