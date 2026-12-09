package com.smallpotato.app.notifications

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.Locale
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.smallpotato.app.R
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.model.ActiveTimerState

class TimerForegroundService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var endTimeMillis: Long = 0L
    private var totalDurationMillis: Long = 10 * 60_000L
    private var taskId: Long? = null
    private var taskTitle: String = "10-Min Spark"
    private var timerMinutes: Int = 10

    private val tickRunnable = object : Runnable {
        override fun run() {
            val remaining = endTimeMillis - System.currentTimeMillis()
            if (remaining <= 0L) {
                finishTimer()
            } else {
                updateOngoingNotification(remaining)
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        NotificationHelper.ensureChannels(this)
        when (intent?.action) {
            ACTION_STOP -> {
                cancelTimer()
                return START_NOT_STICKY
            }
            ACTION_ADD_MINUTES -> {
                val addMins = intent.getIntExtra(EXTRA_MINUTES, 5)
                if (endTimeMillis > System.currentTimeMillis()) {
                    endTimeMillis += addMins * 60_000L
                    totalDurationMillis += addMins * 60_000L
                    timerMinutes += addMins
                    persistAndSync()
                    updateOngoingNotification(endTimeMillis - System.currentTimeMillis())
                }
                return START_NOT_STICKY
            }
            else -> {
                val rawTaskId = intent?.getLongExtra(EXTRA_TASK_ID, -1L) ?: -1L
                taskId = if (rawTaskId > 0L) rawTaskId else null
                taskTitle = intent?.getStringExtra(EXTRA_TITLE)?.ifBlank { "10-Min Spark" } ?: "10-Min Spark"
                timerMinutes = (intent?.getIntExtra(EXTRA_MINUTES, 10) ?: 10).coerceIn(1, 180)
                totalDurationMillis = timerMinutes * 60_000L
                endTimeMillis = System.currentTimeMillis() + totalDurationMillis

                persistAndSync()
                val initialNotif = buildOngoingNotification(totalDurationMillis)
                startForeground(NotificationHelper.NOTIF_ID_TIMER_ONGOING, initialNotif)

                handler.removeCallbacks(tickRunnable)
                handler.postDelayed(tickRunnable, 1000L)
                return START_NOT_STICKY
            }
        }
    }

    private fun persistAndSync() {
        val state = ActiveTimerState(
            isRunning = true,
            taskId = taskId,
            title = taskTitle,
            endTimeMillis = endTimeMillis,
            totalDurationMillis = totalDurationMillis
        )
        AppRepository.get(this).setTimerState(state)
        ReminderScheduler.scheduleTimerBackup(this, endTimeMillis, taskId, taskTitle, timerMinutes)
    }

    private fun finishTimer() {
        handler.removeCallbacks(tickRunnable)
        ReminderScheduler.cancelTimerBackup(this)
        val repo = AppRepository.get(this)
        val botName = repo.settings.value.botName
        repo.setTimerState(ActiveTimerState(isRunning = false))
        stopForeground(STOP_FOREGROUND_REMOVE)
        repo.addMessage(
            com.smallpotato.app.model.Sender.BOT,
            "🎉 ${timerMinutes} mins done on \"$taskTitle\"! You kept your promise—feel free to stop completely guilt-free, or keep going if you're in flow.",
            linkedTaskIds = listOfNotNull(taskId)
        )
        NotificationHelper.showTimerCompleteNotification(this, botName, taskId, taskTitle, timerMinutes)
        stopSelf()
    }

    private fun cancelTimer() {
        handler.removeCallbacks(tickRunnable)
        ReminderScheduler.cancelTimerBackup(this)
        AppRepository.get(this).setTimerState(ActiveTimerState(isRunning = false))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    @SuppressLint("MissingPermission")
    private fun updateOngoingNotification(remainingMillis: Long) {
        if (!NotificationHelper.hasNotificationPermission(this)) return
        NotificationManagerCompat.from(this)
            .notify(NotificationHelper.NOTIF_ID_TIMER_ONGOING, buildOngoingNotification(remainingMillis))
    }

    private fun buildOngoingNotification(remainingMillis: Long) =
        NotificationCompat.Builder(this, NotificationHelper.CHANNEL_TIMER_ONGOING)
            .setSmallIcon(R.drawable.ic_notification_potato)
            .setContentTitle("⏱ ${formatMmSs(remainingMillis)} left — $taskTitle")
            .setContentText("Only $timerMinutes mins. Stop guilt-free when it chimes!")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(NotificationHelper.openAppIntent(this, "TIMER"))
            .addAction(
                0,
                "+5m",
                PendingIntent.getService(
                    this,
                    801,
                    Intent(this, TimerForegroundService::class.java).apply {
                        action = ACTION_ADD_MINUTES
                        putExtra(EXTRA_MINUTES, 5)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .addAction(
                0,
                "Stop",
                PendingIntent.getService(
                    this,
                    802,
                    Intent(this, TimerForegroundService::class.java).apply {
                        action = ACTION_STOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.smallpotato.app.TIMER_START"
        const val ACTION_STOP = "com.smallpotato.app.TIMER_STOP"
        const val ACTION_ADD_MINUTES = "com.smallpotato.app.TIMER_ADD"
        const val EXTRA_TASK_ID = "task_id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_MINUTES = "minutes"

        fun startTimer(context: Context, taskId: Long?, title: String, minutes: Int) {
            val intent = Intent(context, TimerForegroundService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TASK_ID, taskId ?: -1L)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_MINUTES, minutes)
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (_: Exception) {
                // Fallback if OEM restricts background FGS start: still track timer + schedule exact completion alarm!
                val mins = minutes.coerceIn(1, 180)
                val end = System.currentTimeMillis() + mins * 60_000L
                AppRepository.get(context).setTimerState(
                    ActiveTimerState(
                        isRunning = true,
                        taskId = taskId,
                        title = title,
                        endTimeMillis = end,
                        totalDurationMillis = mins * 60_000L
                    )
                )
                ReminderScheduler.scheduleTimerBackup(context, end, taskId, title, mins)
            }
        }

        fun stopTimer(context: Context) {
            val intent = Intent(context, TimerForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
            ReminderScheduler.cancelTimerBackup(context)
            AppRepository.get(context).setTimerState(ActiveTimerState(isRunning = false))
        }

        fun addMinutes(context: Context, minutes: Int) {
            val intent = Intent(context, TimerForegroundService::class.java).apply {
                action = ACTION_ADD_MINUTES
                putExtra(EXTRA_MINUTES, minutes)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }

        fun formatMmSs(millis: Long): String {
            val totalSecs = (millis.coerceAtLeast(0L) + 999L) / 1000L
            val mins = totalSecs / 60
            val secs = totalSecs % 60
            return String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
