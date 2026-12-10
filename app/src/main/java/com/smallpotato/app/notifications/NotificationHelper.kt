package com.smallpotato.app.notifications

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.smallpotato.app.MainActivity
import com.smallpotato.app.R
import com.smallpotato.app.model.TaskItem

object NotificationHelper {

    const val CHANNEL_SPARKS = "sp_sparks"
    const val CHANNEL_DEEP = "sp_deep"
    const val CHANNEL_TIMER_ONGOING = "sp_timer_ongoing"
    const val CHANNEL_TIMER_DONE = "sp_timer_done"
    const val CHANNEL_ALARM = "sp_alarm"

    const val NOTIF_ID_CHAT_PING = 1001
    const val NOTIF_ID_RESURFACE = 1002
    const val NOTIF_ID_TIMER_ONGOING = 2001
    const val NOTIF_ID_TIMER_DONE = 2002
    const val NOTIF_ID_ALARM_RINGING = 2003

    const val KEY_DIRECT_REPLY = "sp_direct_reply_text"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val sparks = NotificationChannel(
            CHANNEL_SPARKS,
            "Friend Check-ins & Memories",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Friendly chat-style nudges and memory pop-ups"
            enableVibration(true)
        }

        val deep = NotificationChannel(
            CHANNEL_DEEP,
            "Timed & Aggressive Reminders",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Scheduled reminders and aggressive confirmation alerts"
            enableVibration(true)
        }

        val timerOngoing = NotificationChannel(
            CHANNEL_TIMER_ONGOING,
            "10-Min Timer Countdown",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Live countdown while a 10-minute contract runs"
            setSound(null, null)
        }

        val notifSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val timerDone = NotificationChannel(
            CHANNEL_TIMER_DONE,
            "Timer Finished Chime",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Chimes when your 10-minute contract finishes"
            enableVibration(true)
            setSound(
                notifSound,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
        val alarm = NotificationChannel(
            CHANNEL_ALARM,
            "Loud Ringing Alarms",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Full alarms scheduled via chat or alarm controls"
            enableVibration(true)
            setSound(
                alarmSound,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }

        nm.createNotificationChannels(listOf(sparks, deep, timerOngoing, timerDone, alarm))
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun showFriendChatNotification(
        context: Context,
        botName: String,
        messageText: String,
        notifId: Int = NOTIF_ID_CHAT_PING,
        channelId: String = CHANNEL_SPARKS,
        suggestedTask: TaskItem? = null,
        includeSwapAction: Boolean = false,
        includeAggressiveConfirmActions: Boolean = false,
        userPreviousReply: String? = null
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val mePerson = Person.Builder().setName("You").setKey("me").build()
        val botPerson = Person.Builder().setName(botName.ifBlank { "Small Potato" }).setKey("bot").build()

        val style = NotificationCompat.MessagingStyle(mePerson)
        val now = System.currentTimeMillis()
        if (!userPreviousReply.isNullOrBlank()) {
            style.addMessage(userPreviousReply, now - 500L, mePerson)
        }
        style.addMessage(messageText, now, botPerson)

        val remoteInput = RemoteInput.Builder(KEY_DIRECT_REPLY)
            .setLabel("Reply to ${botPerson.name}...")
            .build()

        val replyAction = NotificationCompat.Action.Builder(
            0,
            "Reply",
            replyPendingIntent(context, notifId, botPerson.name?.toString() ?: "Small Potato")
        )
            .addRemoteInput(remoteInput)
            .setAllowGeneratedReplies(true)
            .build()

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_potato)
            .setStyle(style)
            .setContentIntent(openAppIntent(context, "CHAT"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .addAction(replyAction)

        if (suggestedTask != null && suggestedTask.id > 0L) {
            if (includeAggressiveConfirmActions) {
                builder.addAction(
                    0,
                    "Done ✓",
                    actionPendingIntent(
                        context = context,
                        reqCode = notifId * 10 + 3,
                        action = NotificationActionReceiver.ACTION_MARK_DONE,
                        taskId = suggestedTask.id,
                        notifId = notifId
                    )
                )
                builder.addAction(
                    0,
                    "Doing it now",
                    actionPendingIntent(
                        context = context,
                        reqCode = notifId * 10 + 4,
                        action = NotificationActionReceiver.ACTION_DOING_NOW,
                        taskId = suggestedTask.id,
                        notifId = notifId
                    )
                )
            } else {
                val mins = if (suggestedTask.estimatedMinutes in 1..20) suggestedTask.estimatedMinutes else 10
                builder.addAction(
                    0,
                    "Start ${mins}m",
                    actionPendingIntent(
                        context = context,
                        reqCode = notifId * 10 + 1,
                        action = NotificationActionReceiver.ACTION_START_TIMER,
                        taskId = suggestedTask.id,
                        notifId = notifId,
                        extraTitle = suggestedTask.title,
                        extraMinutes = mins
                    )
                )
            }
        }

        if (includeSwapAction) {
            builder.addAction(
                0,
                "Another idea",
                actionPendingIntent(
                    context = context,
                    reqCode = notifId * 10 + 2,
                    action = NotificationActionReceiver.ACTION_SWAP_SPARK,
                    taskId = suggestedTask?.id ?: -1L,
                    notifId = notifId
                )
            )
        }

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    @SuppressLint("MissingPermission")
    fun showTimerCompleteNotification(
        context: Context,
        botName: String,
        taskId: Long?,
        title: String,
        minutes: Int
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val mePerson = Person.Builder().setName("You").setKey("me").build()
        val botPerson = Person.Builder().setName(botName.ifBlank { "Small Potato" }).setKey("bot").build()
        val text = "${minutes} mins done on \"$title\"! 🎉 Stop guilt-free, or keep going if you're enjoying it."

        val style = NotificationCompat.MessagingStyle(mePerson)
            .addMessage(text, System.currentTimeMillis(), botPerson)

        val builder = NotificationCompat.Builder(context, CHANNEL_TIMER_DONE)
            .setSmallIcon(R.drawable.ic_notification_potato)
            .setStyle(style)
            .setContentIntent(openAppIntent(context, "TIMER"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)

        if (taskId != null && taskId > 0L) {
            builder.addAction(
                0,
                "Done ✓",
                actionPendingIntent(
                    context,
                    701,
                    NotificationActionReceiver.ACTION_MARK_DONE,
                    taskId,
                    NOTIF_ID_TIMER_DONE
                )
            )
        }
        builder.addAction(
            0,
            "+${minutes}m More",
            actionPendingIntent(
                context,
                702,
                NotificationActionReceiver.ACTION_START_TIMER,
                taskId ?: -1L,
                NOTIF_ID_TIMER_DONE,
                extraTitle = title,
                extraMinutes = minutes
            )
        )

        NotificationManagerCompat.from(context).notify(NOTIF_ID_TIMER_DONE, builder.build())
    }

    fun buildAlarmRingingNotification(context: Context, alarmId: Long, label: String): Notification {
        ensureChannels(context)
        val fullScreenIntent = Intent(context, AlarmRingActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(AlarmRingService.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmRingService.EXTRA_LABEL, label)
        }
        val fullScreenPi = PendingIntent.getActivity(
            context,
            9001,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_notification_potato)
            .setContentTitle("⏰ Alarm: $label")
            .setContentText("Tap Dismiss or Snooze 5 mins")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setFullScreenIntent(fullScreenPi, true)
            .setContentIntent(fullScreenPi)
            .addAction(
                0,
                "Dismiss",
                actionPendingIntent(context, 901, NotificationActionReceiver.ACTION_DISMISS_ALARM, alarmId, NOTIF_ID_ALARM_RINGING)
            )
            .addAction(
                0,
                "Snooze 5m",
                actionPendingIntent(context, 902, NotificationActionReceiver.ACTION_SNOOZE_ALARM_5M, alarmId, NOTIF_ID_ALARM_RINGING, extraTitle = label)
            )
            .build()
    }

    @SuppressLint("MissingPermission")
    fun showFallbackAlarmNotification(context: Context, alarmId: Long, label: String) {
        if (!hasNotificationPermission(context)) return
        NotificationManagerCompat.from(context).notify(
            NOTIF_ID_ALARM_RINGING,
            buildAlarmRingingNotification(context, alarmId, label)
        )
    }

    fun openAppIntent(context: Context, openMode: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_MODE, openMode)
        }
        return PendingIntent.getActivity(
            context,
            openMode.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun replyPendingIntent(context: Context, notifId: Int, botName: String): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_INLINE_REPLY
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
            putExtra(NotificationActionReceiver.EXTRA_TITLE, botName)
        }
        val mutableFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_MUTABLE
        } else {
            0
        }
        return PendingIntent.getBroadcast(
            context,
            8000 + notifId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag
        )
    }

    fun actionPendingIntent(
        context: Context,
        reqCode: Int,
        action: String,
        taskId: Long,
        notifId: Int,
        extraTitle: String? = null,
        extraMinutes: Int = 10
    ): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_TASK_ID, taskId)
            putExtra(NotificationActionReceiver.EXTRA_NOTIF_ID, notifId)
            putExtra(NotificationActionReceiver.EXTRA_TITLE, extraTitle ?: "10-Min Spark")
            putExtra(NotificationActionReceiver.EXTRA_MINUTES, extraMinutes)
        }
        return PendingIntent.getBroadcast(
            context,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
