package com.smallpotato.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.model.TaskStatus

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val repo = AppRepository.get(context)
        val settings = repo.settings.value
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)

        when (intent.action) {
            ACTION_START_TIMER -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                val task = if (taskId > 0L) repo.db.getTaskById(taskId) else null
                val title = task?.title ?: intent.getStringExtra(EXTRA_TITLE) ?: "10-Min Spark"
                val mins = (task?.estimatedMinutes?.takeIf { it in 1..60 }
                    ?: intent.getIntExtra(EXTRA_MINUTES, settings.defaultSparkMinutes))
                TimerForegroundService.startTimer(context, task?.id, title, mins)
            }

            ACTION_SWAP_SPARK -> {
                val picks = repo.db.getSparkSuggestions(
                    energyMode = settings.energyMode,
                    excludeId = if (taskId > 0L) taskId else null,
                    limit = 3
                )
                if (picks.isNotEmpty()) {
                    NotificationHelper.showSparkCheckInNotification(context, picks, settings.personality)
                    val top = picks.first()
                    repo.db.updateTask(top.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                    repo.refreshAll()
                } else if (notifId > 0) {
                    NotificationManagerCompat.from(context).cancel(notifId)
                }
            }

            ACTION_NOT_TODAY -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                if (taskId > 0L) {
                    repo.db.getTaskById(taskId)?.let { t ->
                        repo.db.updateTask(t.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                        repo.refreshAll()
                    }
                }
            }

            ACTION_MARK_DONE -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                if (taskId > 0L) {
                    repo.markTaskStatus(taskId, TaskStatus.DONE)
                }
            }

            ACTION_SNOOZE_15M -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                if (taskId > 0L) {
                    repo.db.getTaskById(taskId)?.let { t ->
                        val snoozed = t.copy(remindAtMillis = System.currentTimeMillis() + 15 * 60_000L)
                        repo.updateTask(snoozed)
                    }
                }
            }

            ACTION_KEEP_IDEA -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                if (taskId > 0L) {
                    repo.db.getTaskById(taskId)?.let { t ->
                        repo.db.updateTask(t.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                        repo.refreshAll()
                    }
                }
            }

            ACTION_DROP_IDEA -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                if (taskId > 0L) {
                    repo.markTaskStatus(taskId, TaskStatus.DROPPED)
                }
            }
        }
    }

    companion object {
        const val ACTION_START_TIMER = "com.smallpotato.app.ACTION_START_TIMER"
        const val ACTION_SWAP_SPARK = "com.smallpotato.app.ACTION_SWAP_SPARK"
        const val ACTION_NOT_TODAY = "com.smallpotato.app.ACTION_NOT_TODAY"
        const val ACTION_MARK_DONE = "com.smallpotato.app.ACTION_MARK_DONE"
        const val ACTION_SNOOZE_15M = "com.smallpotato.app.ACTION_SNOOZE_15M"
        const val ACTION_KEEP_IDEA = "com.smallpotato.app.ACTION_KEEP_IDEA"
        const val ACTION_DROP_IDEA = "com.smallpotato.app.ACTION_DROP_IDEA"

        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_NOTIF_ID = "notif_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_MINUTES = "minutes"
    }
}
