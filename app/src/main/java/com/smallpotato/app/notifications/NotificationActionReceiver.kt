package com.smallpotato.app.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.smallpotato.app.ai.GeminiBrain
import com.smallpotato.app.ai.LocalParser
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val repo = AppRepository.get(context)
        val settings = repo.settings.value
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
                        repo.addMessage(Sender.USER, userReply)
                        val result = GeminiBrain.processUserMessage(
                            userText = userReply,
                            settings = settings,
                            activeTasks = repo.db.getActiveTasks(),
                            memories = repo.db.getAllMemories(),
                            recentMessages = repo.db.getMessages()
                        )

                        result.setEnergyMode?.let { repo.setEnergyMode(it) }
                        val memTexts = result.memoriesToSave.map {
                            repo.addMemory(it.content, it.tag)
                            it.content
                        }
                        val createdIds = result.tasksToCreate.map { draft ->
                            repo.addTask(
                                TaskItem(
                                    title = draft.title,
                                    details = draft.details,
                                    bucket = draft.bucket,
                                    category = draft.category,
                                    estimatedMinutes = draft.estimatedMinutes,
                                    remindAtMillis = draft.remindAtMillis
                                )
                            ).id
                        }
                        result.completeTaskIds.forEach { repo.markTaskStatus(it, TaskStatus.DONE) }
                        result.dropTaskIds.forEach { repo.markTaskStatus(it, TaskStatus.DROPPED) }

                        repo.addMessage(Sender.BOT, result.reply, createdIds, memTexts)

                        val targetNotifId = if (notifId > 0) notifId else NotificationHelper.NOTIF_ID_CHAT_PING
                        NotificationHelper.showFriendChatNotification(
                            context = context,
                            botName = settings.botName,
                            messageText = result.reply,
                            notifId = targetNotifId,
                            channelId = NotificationHelper.CHANNEL_SPARKS,
                            userPreviousReply = userReply
                        )

                        result.startTimerTaskId?.let { id ->
                            repo.db.getTaskById(id)?.let { t ->
                                TimerForegroundService.startTimer(context, t.id, t.title, t.estimatedMinutes)
                            }
                        }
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

            ACTION_SWAP_SPARK -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val picks = repo.db.getSparkSuggestions(
                            energyMode = settings.energyMode,
                            excludeId = if (taskId > 0L) taskId else null,
                            limit = 3
                        )
                        val top = picks.firstOrNull()
                        if (top != null) {
                            val friendText = GeminiBrain.generateProactiveFriendMessageSync(
                                kind = LocalParser.ProactiveKind.CHECKIN,
                                settings = settings,
                                task = top,
                                otherSparks = picks.drop(1),
                                memory = null,
                                recentMessages = repo.db.getMessages()
                            )
                            repo.addMessage(Sender.BOT, friendText, listOf(top.id))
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
        const val ACTION_INLINE_REPLY = "com.smallpotato.app.ACTION_INLINE_REPLY"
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
