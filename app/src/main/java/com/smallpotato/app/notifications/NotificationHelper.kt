package com.smallpotato.app.notifications

import android.Manifest
import android.annotation.SuppressLint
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
import androidx.core.content.ContextCompat
import com.smallpotato.app.MainActivity
import com.smallpotato.app.R
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.TaskItem

object NotificationHelper {

    const val CHANNEL_SPARKS = "sp_sparks"
    const val CHANNEL_DEEP = "sp_deep"
    const val CHANNEL_TIMER_ONGOING = "sp_timer_ongoing"
    const val CHANNEL_TIMER_DONE = "sp_timer_done"

    const val NOTIF_ID_CHECKIN = 1001
    const val NOTIF_ID_RESURFACE = 1002
    const val NOTIF_ID_TIMER_ONGOING = 2001
    const val NOTIF_ID_TIMER_DONE = 2002

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val sparks = NotificationChannel(
            CHANNEL_SPARKS,
            "10-Min Sparks & Check-ins",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Gentle check-ins and forgotten idea nudges"
        }

        val deep = NotificationChannel(
            CHANNEL_DEEP,
            "Timed Reminders & Deep Tasks",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Scheduled task alerts and 15-min warm-up nudges"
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

        val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        val timerDone = NotificationChannel(
            CHANNEL_TIMER_DONE,
            "Timer Finished Chime",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Chimes when your 10-minute contract finishes"
            enableVibration(true)
            setSound(
                alarmSound,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
        }

        nm.createNotificationChannels(listOf(sparks, deep, timerOngoing, timerDone))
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
    fun showSparkCheckInNotification(
        context: Context,
        picks: List<TaskItem>,
        personality: BotPersonality
    ) {
        if (!hasNotificationPermission(context) || picks.isEmpty()) return
        ensureChannels(context)

        val top = picks.first()
        val others = picks.drop(1)
        val header = when (personality) {
            BotPersonality.POTATO_PAL -> "🥔 Got ${top.estimatedMinutes} tiny minutes?"
            BotPersonality.PLAYFUL_COACH -> "🔥 Quick ${top.estimatedMinutes}-min side quest?"
            BotPersonality.CHILL_GENTLE -> "🌿 Whenever you're ready (${top.estimatedMinutes}m)"
            BotPersonality.SHORT_PUNCHY -> "⏱ ${top.estimatedMinutes}m Spark Ready"
            BotPersonality.CHAOS_POTATO -> "🥔⚡ Drop the doomscroll! ${top.estimatedMinutes}m?"
        }

        val expanded = buildString {
            append("Try: ${top.title} (${top.category} • ${top.estimatedMinutes}m)")
            if (others.isNotEmpty()) {
                append("\n\nOr pick:")
                others.forEach { append("\n• ${it.title} (${it.estimatedMinutes}m)") }
            }
            append("\n\nOnly ${top.estimatedMinutes} mins — stop guilt-free when it chimes!")
        }

        val startIntent = actionPendingIntent(
            context,
            reqCode = 301,
            action = NotificationActionReceiver.ACTION_START_TIMER,
            taskId = top.id,
            notifId = NOTIF_ID_CHECKIN,
            extraTitle = top.title,
            extraMinutes = top.estimatedMinutes
        )
        val swapIntent = actionPendingIntent(
            context,
            reqCode = 302,
            action = NotificationActionReceiver.ACTION_SWAP_SPARK,
            taskId = top.id,
            notifId = NOTIF_ID_CHECKIN
        )
        val skipIntent = actionPendingIntent(
            context,
            reqCode = 303,
            action = NotificationActionReceiver.ACTION_NOT_TODAY,
            taskId = top.id,
            notifId = NOTIF_ID_CHECKIN
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_SPARKS)
            .setSmallIcon(R.drawable.ic_notification_potato)
            .setContentTitle(header)
            .setContentText("${top.title} (${top.category})")
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setContentIntent(openAppIntent(context, "TASKS"))
            .setAutoCancel(true)
            .addAction(0, "Start ${top.estimatedMinutes}m", startIntent)
            .addAction(0, "Swap", swapIntent)
            .addAction(0, "Not today", skipIntent)
            .build()

        NotificationManagerCompat.from(context).notify(NOTIF_ID_CHECKIN, notif)
    }

    @SuppressLint("MissingPermission")
    fun showDeepTaskNotification(
        context: Context,
        task: TaskItem,
        phase: String,
        warmupMins: Int
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val notifId = 5000 + (task.id % 4000).toInt()
        val (title, body) = when (phase) {
            AlarmReceiver.PHASE_WARMUP ->
                "🥔 Heads-up: ${task.title} in ${warmupMins}m" to
                    "No pressure to do the whole thing yet—just get your desk/tools ready!"
            AlarmReceiver.PHASE_HALFWAY ->
                "🥔 Halfway check-in: ${task.title}" to
                    "Still rolling, stuck, or done? Tap below anytime."
            else ->
                "⏰ Time for: ${task.title}" to
                    "Just start with page 1 / the first 10 minutes. Snooze 15m if you need a breather."
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_DEEP)
            .setSmallIcon(R.drawable.ic_notification_potato)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent(context, "TASKS"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        if (phase == AlarmReceiver.PHASE_HALFWAY) {
            builder.addAction(
                0,
                "Done!",
                actionPendingIntent(context, notifId + 1, NotificationActionReceiver.ACTION_MARK_DONE, task.id, notifId)
            )
            builder.addAction(
                0,
                "Snooze 15m",
                actionPendingIntent(context, notifId + 2, NotificationActionReceiver.ACTION_SNOOZE_15M, task.id, notifId)
            )
        } else {
            val btnMins = if (task.estimatedMinutes in 1..20) task.estimatedMinutes else 10
            builder.addAction(
                0,
                "Start ${btnMins}m",
                actionPendingIntent(
                    context,
                    notifId + 1,
                    NotificationActionReceiver.ACTION_START_TIMER,
                    task.id,
                    notifId,
                    extraTitle = task.title,
                    extraMinutes = btnMins
                )
            )
            builder.addAction(
                0,
                "Snooze 15m",
                actionPendingIntent(context, notifId + 2, NotificationActionReceiver.ACTION_SNOOZE_15M, task.id, notifId)
            )
            builder.addAction(
                0,
                "Not today",
                actionPendingIntent(context, notifId + 3, NotificationActionReceiver.ACTION_NOT_TODAY, task.id, notifId)
            )
        }

        NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }

    @SuppressLint("MissingPermission")
    fun showWeeklyResurfaceNotification(context: Context, idea: TaskItem) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val body = "You promised yourself you'd try \"${idea.title}\". Still excited, want a 10-min try, or drop it guilt-free?"
        val notif = NotificationCompat.Builder(context, CHANNEL_SPARKS)
            .setSmallIcon(R.drawable.ic_notification_potato)
            .setContentTitle("🥔 Forgotten Idea Check-in")
            .setContentText(idea.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent(context, "TASKS"))
            .setAutoCancel(true)
            .addAction(
                0,
                "Try 10m",
                actionPendingIntent(
                    context,
                    401,
                    NotificationActionReceiver.ACTION_START_TIMER,
                    idea.id,
                    NOTIF_ID_RESURFACE,
                    extraTitle = idea.title,
                    extraMinutes = 10
                )
            )
            .addAction(
                0,
                "Keep",
                actionPendingIntent(context, 402, NotificationActionReceiver.ACTION_KEEP_IDEA, idea.id, NOTIF_ID_RESURFACE)
            )
            .addAction(
                0,
                "Let go",
                actionPendingIntent(context, 403, NotificationActionReceiver.ACTION_DROP_IDEA, idea.id, NOTIF_ID_RESURFACE)
            )
            .build()

        NotificationManagerCompat.from(context).notify(NOTIF_ID_RESURFACE, notif)
    }

    @SuppressLint("MissingPermission")
    fun showTimerCompleteNotification(
        context: Context,
        taskId: Long?,
        title: String,
        minutes: Int
    ) {
        if (!hasNotificationPermission(context)) return
        ensureChannels(context)

        val body = "${minutes} mins done on \"$title\"! You are officially allowed to stop guilt-free (or keep going if you're in flow)."
        val builder = NotificationCompat.Builder(context, CHANNEL_TIMER_DONE)
            .setSmallIcon(R.drawable.ic_notification_potato)
            .setContentTitle("🎉 ${minutes}m Complete — Nice one, spud!")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openAppIntent(context, "TIMER"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        if (taskId != null && taskId > 0L) {
            builder.addAction(
                0,
                "Mark Done",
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
