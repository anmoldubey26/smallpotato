package com.smallpotato.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.smallpotato.app.ai.AiRouter
import com.smallpotato.app.ai.LocalParser
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.AggressiveReminderLevel
import com.smallpotato.app.model.ResurfaceSource
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar

class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val repo = AppRepository.get(context)
        val settings = repo.settings.value
        val pattern = repo.patternProfile.value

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

            ACTION_LOUD_ALARM -> {
                val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
                val fallbackLabel = intent.getStringExtra(EXTRA_TIMER_TITLE) ?: "Small Potato Alarm"
                val alarm = if (alarmId > 0L) repo.db.getAlarmById(alarmId) else null
                val label = alarm?.label ?: fallbackLabel

                AlarmRingService.startRinging(context, alarmId, label)
                if (alarm != null) {
                    if (alarm.repeatDaily) {
                        val cal = Calendar.getInstance().apply { timeInMillis = alarm.triggerAtMillis }
                        val now = System.currentTimeMillis()
                        var guard = 0
                        while (cal.timeInMillis <= now + 5_000L && guard < 30) {
                            cal.add(Calendar.DAY_OF_YEAR, 1)
                            guard++
                        }
                        val nextAlarm = alarm.copy(triggerAtMillis = cal.timeInMillis)
                        repo.db.updateAlarm(nextAlarm)
                        ReminderScheduler.scheduleLoudAlarm(context, nextAlarm)
                    } else {
                        repo.db.updateAlarm(alarm.copy(enabled = false))
                    }
                    repo.refreshAll()
                }
                return
            }
        }

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val activeThreadId = repo.currentThreadId.value
                when (intent.action) {
                    ACTION_TASK_REMINDER -> {
                        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                        val phase = intent.getStringExtra(EXTRA_PHASE) ?: PHASE_MAIN
                        val task = repo.db.getTaskById(taskId) ?: return@launch
                        if (task.status != TaskStatus.ACTIVE) return@launch
                        val nowMs = System.currentTimeMillis()
                        if (phase == PHASE_MAIN && !task.repeatDaily &&
                            task.lastNudgedAtMillis != null && nowMs - task.lastNudgedAtMillis < 15 * 60_000L
                        ) {
                            return@launch
                        }
                        if (phase != PHASE_MAIN && !task.isCritical && ReminderScheduler.isInsideQuietHours(settings)) {
                            return@launch
                        }

                        val kind = when (phase) {
                            PHASE_WARMUP -> LocalParser.ProactiveKind.DEEP_WARMUP
                            PHASE_HALFWAY -> LocalParser.ProactiveKind.DEEP_HALFWAY
                            else -> LocalParser.ProactiveKind.DEEP_MAIN
                        }
                        val friendText = AiRouter.generateProactiveFriendMessageSync(
                            kind = kind,
                            settings = settings,
                            patternProfile = pattern,
                            task = task,
                            otherSparks = emptyList(),
                            memory = null,
                            recentMessages = emptyList()
                        )
                        if (settings.ecoTokenSaver && !settings.aiBackgroundNudges) {
                            repo.recordLocalTokenSave()
                        }

                        val isAggressiveTask = phase == PHASE_MAIN &&
                            (settings.aggressiveLevel == AggressiveReminderLevel.ALL_ACTIVE ||
                                (settings.aggressiveLevel == AggressiveReminderLevel.CRITICAL_ONLY && task.isCritical))

                        repo.addMessage(Sender.BOT, friendText, threadId = activeThreadId, linkedTaskIds = listOf(task.id))
                        val notifId = 5000 + (task.id % 4000).toInt()
                        NotificationHelper.showFriendChatNotification(
                            context = context,
                            botName = settings.botName,
                            messageText = friendText,
                            notifId = notifId,
                            channelId = NotificationHelper.CHANNEL_DEEP,
                            suggestedTask = task,
                            includeSwapAction = false,
                            includeAggressiveConfirmActions = isAggressiveTask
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
                        if (isAggressiveTask) {
                            ReminderScheduler.scheduleAggressiveFollowup(
                                context,
                                task.id,
                                settings.aggressiveIntervalMinutes
                            )
                        }
                        repo.refreshAll()
                    }

                    ACTION_AGGRESSIVE_FOLLOWUP -> {
                        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
                        val task = repo.db.getTaskById(taskId) ?: return@launch
                        if (task.status != TaskStatus.ACTIVE) return@launch
                        val nowMs = System.currentTimeMillis()
                        if (phase == PHASE_MAIN && !task.repeatDaily &&
                            task.lastNudgedAtMillis != null && nowMs - task.lastNudgedAtMillis < 15 * 60_000L
                        ) {
                            return@launch
                        }
                        if (phase != PHASE_MAIN && !task.isCritical && ReminderScheduler.isInsideQuietHours(settings)) {
                            return@launch
                        }
                        if (settings.aggressiveLevel == AggressiveReminderLevel.OFF) return@launch
                        if (settings.aggressiveLevel == AggressiveReminderLevel.CRITICAL_ONLY && !task.isCritical) return@launch
                        if (ReminderScheduler.isInsideQuietHours(settings)) {
                            ReminderScheduler.scheduleAggressiveFollowup(context, task.id, settings.aggressiveIntervalMinutes)
                            return@launch
                        }

                        val friendText = AiRouter.generateProactiveFriendMessageSync(
                            kind = LocalParser.ProactiveKind.AGGRESSIVE_FOLLOWUP,
                            settings = settings,
                            patternProfile = pattern,
                            task = task,
                            otherSparks = emptyList(),
                            memory = null,
                            recentMessages = emptyList()
                        )
                        if (settings.ecoTokenSaver && !settings.aiBackgroundNudges) {
                            repo.recordLocalTokenSave()
                        }
                        repo.addMessage(Sender.BOT, friendText, threadId = activeThreadId, linkedTaskIds = listOf(task.id))
                        val notifId = 5000 + (task.id % 4000).toInt()
                        NotificationHelper.showFriendChatNotification(
                            context = context,
                            botName = settings.botName,
                            messageText = friendText,
                            notifId = notifId,
                            channelId = NotificationHelper.CHANNEL_DEEP,
                            suggestedTask = task,
                            includeSwapAction = false,
                            includeAggressiveConfirmActions = true
                        )
                        repo.db.updateTask(task.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                        ReminderScheduler.scheduleAggressiveFollowup(context, task.id, settings.aggressiveIntervalMinutes)
                        repo.refreshAll()
                    }

                    ACTION_CHECKIN -> {
                        ReminderScheduler.reschedulePeriodicAlarms(context)
                        if (!settings.checkInsEnabled || ReminderScheduler.isInsideQuietHours(settings)) return@launch

                        val picks = repo.db.getSparkSuggestions(settings.energyMode, limit = 3)
                        val top = picks.firstOrNull()
                        val memory = if (top == null) repo.db.pickMemoriesToResurface(minAgeDays = settings.resurfaceMinAgeDays.coerceAtLeast(2), limit = 1).firstOrNull() else null

                        val kind = if (top != null) LocalParser.ProactiveKind.CHECKIN
                        else if (memory != null) LocalParser.ProactiveKind.RESURFACE
                        else LocalParser.ProactiveKind.CHECKIN

                        val friendText = if (top == null && memory == null) {
                            "Hey! Just checking in—how's your head feeling right now? Anything random on your mind?"
                        } else {
                            AiRouter.generateProactiveFriendMessageSync(
                                kind = kind,
                                settings = settings,
                                patternProfile = pattern,
                                task = top,
                                otherSparks = picks.drop(1),
                                memory = memory,
                                recentMessages = emptyList()
                            ).also {
                                if (settings.ecoTokenSaver && !settings.aiBackgroundNudges) {
                                    repo.recordLocalTokenSave()
                                }
                            }
                        }

                        repo.addMessage(
                            Sender.BOT,
                            friendText,
                            threadId = activeThreadId,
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
                        top?.let { repo.db.updateTask(it.copy(lastNudgedAtMillis = System.currentTimeMillis())) }
                        memory?.let { repo.db.markMemoryReferenced(it.id) }
                        repo.refreshAll()
                    }

                    ACTION_RESURFACE -> {
                        ReminderScheduler.reschedulePeriodicAlarms(context)
                        if (!settings.weeklyResurfaceEnabled || ReminderScheduler.isInsideQuietHours(settings)) return@launch

                        val memList = if (settings.resurfaceSource != ResurfaceSource.IDEAS_ONLY) {
                            repo.db.pickMemoriesToResurface(settings.resurfaceMinAgeDays, settings.resurfaceCount)
                        } else emptyList()
                        val taskList = if (settings.resurfaceSource != ResurfaceSource.MEMORIES_ONLY) {
                            repo.db.getResurfaceCandidates(settings.resurfaceMinAgeDays, settings.resurfaceCount)
                        } else emptyList()

                        val topMem = memList.firstOrNull()
                        val topTask = taskList.firstOrNull()
                        if (topMem == null && topTask == null) return@launch

                        val friendText = AiRouter.generateProactiveFriendMessageSync(
                            kind = LocalParser.ProactiveKind.RESURFACE,
                            settings = settings,
                            patternProfile = pattern,
                            task = topTask,
                            otherSparks = taskList.drop(1),
                            memory = topMem,
                            recentMessages = emptyList()
                        )
                        if (settings.ecoTokenSaver && !settings.aiBackgroundNudges) {
                            repo.recordLocalTokenSave()
                        }
                        repo.addMessage(
                            Sender.BOT,
                            friendText,
                            threadId = activeThreadId,
                            linkedTaskIds = taskList.map { it.id }
                        )
                        NotificationHelper.showFriendChatNotification(
                            context = context,
                            botName = settings.botName,
                            messageText = friendText,
                            notifId = NotificationHelper.NOTIF_ID_RESURFACE,
                            channelId = NotificationHelper.CHANNEL_SPARKS,
                            suggestedTask = topTask,
                            includeSwapAction = false
                        )
                        taskList.forEach { repo.db.updateTask(it.copy(lastNudgedAtMillis = System.currentTimeMillis())) }
                        memList.forEach { repo.db.markMemoryReferenced(it.id) }
                        repo.refreshAll()
                    }

                    ACTION_MIDNIGHT_ROLLOVER -> {
                        AppRepository.rolloverIncompleteTasksToToday(context, repo.db, settings)
                        repo.refreshAll()
                        ReminderScheduler.reschedulePeriodicAlarms(context)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_TASK_REMINDER = "com.smallpotato.app.ALARM_TASK_REMINDER"
        const val ACTION_AGGRESSIVE_FOLLOWUP = "com.smallpotato.app.ALARM_AGGRESSIVE_FOLLOWUP"
        const val ACTION_LOUD_ALARM = "com.smallpotato.app.ALARM_LOUD_RING"
        const val ACTION_CHECKIN = "com.smallpotato.app.ALARM_CHECKIN"
        const val ACTION_RESURFACE = "com.smallpotato.app.ALARM_RESURFACE"
        const val ACTION_TIMER_BACKUP = "com.smallpotato.app.ALARM_TIMER_BACKUP"
        const val ACTION_MIDNIGHT_ROLLOVER = "com.smallpotato.app.ALARM_MIDNIGHT_ROLLOVER"

        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_ALARM_ID = "alarm_id"
        const val EXTRA_PHASE = "phase"
        const val EXTRA_SLOT_INDEX = "slot_index"
        const val EXTRA_TIMER_TITLE = "timer_title"
        const val EXTRA_TIMER_MINUTES = "timer_minutes"

        const val PHASE_WARMUP = "WARMUP"
        const val PHASE_MAIN = "MAIN"
        const val PHASE_HALFWAY = "HALFWAY"
    }
}
