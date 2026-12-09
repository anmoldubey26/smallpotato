package com.smallpotato.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.smallpotato.app.ai.GeminiBrain
import com.smallpotato.app.ai.LocalParser
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskStatus
import java.util.Calendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val repo = AppRepository.get(context)
        val settings = repo.settings.value

        when (intent.action) {
            ACTION_TIMER_BACKUP -> {
                val timer = repo.prefs.loadActiveTimer()
                if (timer.isRunning && timer.endTimeMillis <= System.currentTimeMillis() + 2_000L) {
                    val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L).takeIf { it > 0L }
                    val title = intent.getStringExtra(EXTRA_TIMER_TITLE) ?: timer.title
                    val mins = intent.getIntExtra(EXTRA_TIMER_MINUTES, 10)
                    repo.setTimerState(ActiveTimerState(isRunning = false))
                    NotificationHelper.showTimerCompleteNotification(context, settings.botName, taskId, title, mins)
                }
                return
            }
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_TASK_REMINDER -> {
                        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                        val phase = intent.getStringExtra(EXTRA_PHASE) ?: PHASE_MAIN
                        val task = repo.db.getTaskById(taskId) ?: return@launch
                        if (task.status != TaskStatus.ACTIVE) return@launch

                        val kind = when (phase) {
                            PHASE_WARMUP -> LocalParser.ProactiveKind.DEEP_WARMUP
                            PHASE_HALFWAY -> LocalParser.ProactiveKind.DEEP_HALFWAY
                            else -> LocalParser.ProactiveKind.DEEP_MAIN
                        }
                        val friendText = GeminiBrain.generateProactiveFriendMessageSync(
                            kind = kind,
                            settings = settings,
                            task = task,
                            otherSparks = emptyList(),
                            memory = null,
                            recentMessages = repo.db.getMessages()
                        )

                        repo.addMessage(Sender.BOT, friendText, linkedTaskIds = listOf(task.id))
                        val notifId = 5000 + (task.id % 4000).toInt()
                        NotificationHelper.showFriendChatNotification(
                            context = context,
                            botName = settings.botName,
                            messageText = friendText,
                            notifId = notifId,
                            channelId = NotificationHelper.CHANNEL_DEEP,
                            suggestedTask = task,
                            includeSwapAction = false
                        )

                        val updated = when (phase) {
                            PHASE_WARMUP -> task.copy(deepWarmupSent = true, lastNudgedAtMillis = System.currentTimeMillis())
                            PHASE_HALFWAY -> task.copy(deepHalfwaySent = true, lastNudgedAtMillis = System.currentTimeMillis())
                            else -> {
                                if (task.repeatDaily && task.remindAtMillis != null) {
                                    val cal = Calendar.getInstance().apply { timeInMillis = task.remindAtMillis }
                                    val now = System.currentTimeMillis()
                                    var guard = 0
                                    while (cal.timeInMillis <= now + 5_000L && guard < 30) {
                                        cal.add(Calendar.DAY_OF_YEAR, 1)
                                        guard++
                                    }
                                    task.copy(
                                        remindAtMillis = cal.timeInMillis,
                                        deepWarmupSent = false,
                                        deepHalfwaySent = false,
                                        lastNudgedAtMillis = now
                                    )
                                } else {
                                    task.copy(lastNudgedAtMillis = System.currentTimeMillis())
                                }
                            }
                        }
                        repo.db.updateTask(updated)
                        if (phase == PHASE_MAIN && updated.repeatDaily) {
                            ReminderScheduler.scheduleTaskReminders(context, updated, settings)
                        }
                        repo.refreshAll()
                    }

                    ACTION_CHECKIN -> {
                        ReminderScheduler.reschedulePeriodicAlarms(context)
                        if (!settings.checkInsEnabled || ReminderScheduler.isInsideQuietHours(settings)) return@launch

                        val picks = repo.db.getSparkSuggestions(settings.energyMode, limit = 3)
                        val top = picks.firstOrNull()
                        val memory = if (top == null) repo.db.pickMemoryToResurface() else null

                        val kind = if (top != null) {
                            LocalParser.ProactiveKind.CHECKIN
                        } else if (memory != null) {
                            LocalParser.ProactiveKind.RESURFACE
                        } else {
                            // Even with empty sparks/memories, send a warm friend check-in!
                            LocalParser.ProactiveKind.CHECKIN
                        }

                        val friendText = if (top == null && memory == null) {
                            "Hey! Just checking in—how's your head feeling right now? Anything random on your mind?"
                        } else {
                            GeminiBrain.generateProactiveFriendMessageSync(
                                kind = kind,
                                settings = settings,
                                task = top,
                                otherSparks = picks.drop(1),
                                memory = memory,
                                recentMessages = repo.db.getMessages()
                            )
                        }

                        repo.addMessage(
                            Sender.BOT,
                            friendText,
                            linkedTaskIds = listOfNotNull(top?.id)
                        )
                        NotificationHelper.showFriendChatNotification(
                            context = context,
                            botName = settings.botName,
                            messageText = friendText,
                            notifId = NotificationHelper.NOTIF_ID_CHAT_PING,
                            channelId = NotificationHelper.CHANNEL_SPARKS,
                            suggestedTask = top,
                            includeSwapAction = picks.size > 1
                        )
                        top?.let {
                            repo.db.updateTask(it.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                        }
                        memory?.let { repo.db.markMemoryReferenced(it.id) }
                        repo.refreshAll()
                    }

                    ACTION_RESURFACE -> {
                        ReminderScheduler.reschedulePeriodicAlarms(context)
                        if (!settings.weeklyResurfaceEnabled || ReminderScheduler.isInsideQuietHours(settings)) return@launch

                        val memory = repo.db.pickMemoryToResurface()
                        val candidateTask = repo.db.getResurfaceCandidates(limit = 1).firstOrNull()
                        if (memory == null && candidateTask == null) return@launch

                        val friendText = GeminiBrain.generateProactiveFriendMessageSync(
                            kind = LocalParser.ProactiveKind.RESURFACE,
                            settings = settings,
                            task = candidateTask,
                            otherSparks = emptyList(),
                            memory = memory,
                            recentMessages = repo.db.getMessages()
                        )
                        repo.addMessage(
                            Sender.BOT,
                            friendText,
                            linkedTaskIds = listOfNotNull(candidateTask?.id)
                        )
                        NotificationHelper.showFriendChatNotification(
                            context = context,
                            botName = settings.botName,
                            messageText = friendText,
                            notifId = NotificationHelper.NOTIF_ID_RESURFACE,
                            channelId = NotificationHelper.CHANNEL_SPARKS,
                            suggestedTask = candidateTask,
                            includeSwapAction = false
                        )
                        candidateTask?.let {
                            repo.db.updateTask(it.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                        }
                        memory?.let { repo.db.markMemoryReferenced(it.id) }
                        repo.refreshAll()
                    }
                }
            } finally {
                pendingResult.finish()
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
