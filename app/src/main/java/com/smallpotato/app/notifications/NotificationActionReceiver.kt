package com.smallpotato.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.smallpotato.app.ai.AiRouter
import com.smallpotato.app.ai.LocalParser
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val repo = AppRepository.get(context)
        val settings = repo.settings.value
        val pattern = repo.patternProfile.value
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        val notifId = intent.getIntExtra(EXTRA_NOTIF_ID, -1)

        when (intent.action) {
            ACTION_INLINE_REPLY -> {
                val replyBundle = RemoteInput.getResultsFromIntent(intent)
                val userReply = replyBundle?.getCharSequence(NotificationHelper.KEY_DIRECT_REPLY)
                    ?.toString()?.trim().orEmpty()
                if (userReply.isEmpty()) return

                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val tid = repo.currentThreadId.value
                        val threadMode = repo.db.getThreadById(tid)?.mode ?: ChatMode.COMPANION
                        repo.recordUserActivityHour()
                        repo.addMessage(Sender.USER, userReply, threadId = tid)

                        val result = AiRouter.processUserMessageStreaming(
                            userText = userReply,
                            chatMode = threadMode,
                            settings = settings.copy(streamReplies = false),
                            patternProfile = pattern,
                            activeTasks = repo.db.getActiveTasks(),
                            memories = repo.db.getAllMemories(),
                            recentMessages = repo.db.getRecentMessages(tid, 40),
                            shelves = repo.shelves.value,
                            currentThreadId = tid,
                            threadLinkedTaskIds = repo.db.getThreadLinkedTaskIds(tid),
                            earliestUserMessages = repo.db.getEarliestUserMessages(tid, 4),
                            onPartialReply = {}
                        )
                        repo.applyBrainResult(result, tid)

                        val targetNotifId = if (notifId > 0) notifId else NotificationHelper.NOTIF_ID_CHAT_PING
                        NotificationHelper.showFriendChatNotification(
                            context = context,
                            botName = settings.botName,
                            messageText = result.reply,
                            notifId = targetNotifId,
                            channelId = NotificationHelper.CHANNEL_SPARKS,
                            userPreviousReply = userReply
                        )
                    } finally {
                        pending.finish()
                    }
                }
            }

            ACTION_START_TIMER -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                val task = if (taskId > 0L) repo.db.getTaskById(taskId) else null
                val title = task?.title ?: intent.getStringExtra(EXTRA_TITLE) ?: "10-Min Spark"
                val mins = (task?.estimatedMinutes?.takeIf { it in 1..60 }
                    ?: intent.getIntExtra(EXTRA_MINUTES, settings.defaultSparkMinutes))
                TimerForegroundService.startTimer(context, task?.id, title, mins)
            }

            ACTION_DOING_NOW -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                if (taskId > 0L) {
                    ReminderScheduler.scheduleAggressiveFollowup(context, taskId, 25)
                }
            }

            ACTION_SWAP_SPARK -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val tid = repo.currentThreadId.value
                        val picks = repo.db.getSparkSuggestions(
                            energyMode = settings.energyMode,
                            excludeId = if (taskId > 0L) taskId else null,
                            limit = 3
                        )
                        val top = picks.firstOrNull()
                        if (top != null) {
                            val friendText = AiRouter.generateProactiveFriendMessageSync(
                                kind = LocalParser.ProactiveKind.CHECKIN,
                                settings = settings,
                                patternProfile = pattern,
                                task = top,
                                otherSparks = picks.drop(1),
                                memory = null,
                                recentMessages = emptyList()
                            )
                            if (settings.ecoTokenSaver && !settings.aiBackgroundNudges) {
                                repo.recordLocalTokenSave()
                            }
                            repo.addMessage(Sender.BOT, friendText, threadId = tid, linkedTaskIds = listOf(top.id))
                            NotificationHelper.showFriendChatNotification(
                                context = context,
                                botName = settings.botName,
                                messageText = friendText,
                                notifId = if (notifId > 0) notifId else NotificationHelper.NOTIF_ID_CHAT_PING,
                                channelId = NotificationHelper.CHANNEL_SPARKS,
                                suggestedTask = top,
                                includeSwapAction = picks.size > 1
                            )
                            repo.db.updateTask(top.copy(lastNudgedAtMillis = System.currentTimeMillis()))
                            repo.refreshAll()
                        } else if (notifId > 0) {
                            NotificationManagerCompat.from(context).cancel(notifId)
                        }
                    } finally {
                        pending.finish()
                    }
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
                    ReminderScheduler.cancelAggressiveFollowup(context, taskId)
                    repo.markTaskStatus(taskId, TaskStatus.DONE)
                }
            }

            ACTION_SNOOZE_15M -> {
                if (notifId > 0) NotificationManagerCompat.from(context).cancel(notifId)
                if (taskId > 0L) {
                    repo.recordSnooze(taskId)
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

            ACTION_DISMISS_ALARM -> {
                NotificationManagerCompat.from(context).cancel(NotificationHelper.NOTIF_ID_ALARM_RINGING)
                AlarmRingService.dismiss(context)
            }

            ACTION_SNOOZE_ALARM_5M -> {
                NotificationManagerCompat.from(context).cancel(NotificationHelper.NOTIF_ID_ALARM_RINGING)
                AlarmRingService.dismiss(context)
                val label = intent.getStringExtra(EXTRA_TITLE) ?: "Small Potato Alarm"
                repo.addLoudAlarm(
                    label = label,
                    triggerAtMillis = System.currentTimeMillis() + 5 * 60_000L,
                    repeatDaily = false
                )
            }
        }
    }

    companion object {
        const val ACTION_INLINE_REPLY = "com.smallpotato.app.ACTION_INLINE_REPLY"
        const val ACTION_START_TIMER = "com.smallpotato.app.ACTION_START_TIMER"
        const val ACTION_DOING_NOW = "com.smallpotato.app.ACTION_DOING_NOW"
        const val ACTION_SWAP_SPARK = "com.smallpotato.app.ACTION_SWAP_SPARK"
        const val ACTION_NOT_TODAY = "com.smallpotato.app.ACTION_NOT_TODAY"
        const val ACTION_MARK_DONE = "com.smallpotato.app.ACTION_MARK_DONE"
        const val ACTION_SNOOZE_15M = "com.smallpotato.app.ACTION_SNOOZE_15M"
        const val ACTION_KEEP_IDEA = "com.smallpotato.app.ACTION_KEEP_IDEA"
        const val ACTION_DROP_IDEA = "com.smallpotato.app.ACTION_DROP_IDEA"
        const val ACTION_DISMISS_ALARM = "com.smallpotato.app.ACTION_DISMISS_ALARM"
        const val ACTION_SNOOZE_ALARM_5M = "com.smallpotato.app.ACTION_SNOOZE_ALARM_5M"

        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_NOTIF_ID = "notif_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_MINUTES = "minutes"
    }
}
