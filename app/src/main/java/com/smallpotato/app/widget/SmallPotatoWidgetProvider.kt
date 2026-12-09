package com.smallpotato.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.smallpotato.app.R
import com.smallpotato.app.data.PrefsStore
import com.smallpotato.app.data.SmallPotatoDb
import com.smallpotato.app.notifications.NotificationActionReceiver
import com.smallpotato.app.notifications.NotificationHelper

class SmallPotatoWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_REFRESH) {
            val prefs = PrefsStore(context)
            val settings = prefs.loadSettings()
            val db = SmallPotatoDb(context)
            val currentId = prefs.getWidgetSparkId()
            val next = db.getSparkSuggestions(settings.energyMode, excludeId = currentId, limit = 1)
                .firstOrNull()
                ?: db.getSparkSuggestions(settings.energyMode, limit = 1).firstOrNull()
            prefs.setWidgetSparkId(next?.id ?: -1L)
            refreshAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_WIDGET_REFRESH = "com.smallpotato.app.ACTION_WIDGET_REFRESH"

        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SmallPotatoWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            for (id in ids) {
                updateWidget(context, manager, id)
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val prefs = PrefsStore(context)
            val settings = prefs.loadSettings()
            val db = SmallPotatoDb(context)

            val savedId = prefs.getWidgetSparkId()
            val spark = (if (savedId > 0L) db.getTaskById(savedId) else null)
                ?.takeIf { it.status == com.smallpotato.app.model.TaskStatus.ACTIVE }
                ?: db.getSparkSuggestions(settings.energyMode, limit = 1).firstOrNull()?.also {
                    prefs.setWidgetSparkId(it.id)
                }

            val views = RemoteViews(context.packageName, R.layout.small_potato_widget)
            views.setTextViewText(
                R.id.widget_energy_badge,
                "${settings.energyMode.emoji} ${if (settings.energyMode == com.smallpotato.app.model.EnergyMode.LOW_ENERGY) "Low" else "Normal"}"
            )

            if (spark != null) {
                views.setTextViewText(R.id.widget_spark_title, spark.title)
                views.setTextViewText(
                    R.id.widget_spark_meta,
                    "${spark.category} • Only ${spark.estimatedMinutes} mins"
                )
                views.setTextViewText(R.id.widget_btn_start_10m, "▶ Start ${spark.estimatedMinutes}m")
                views.setOnClickPendingIntent(
                    R.id.widget_btn_start_10m,
                    NotificationHelper.actionPendingIntent(
                        context = context,
                        reqCode = 900 + appWidgetId,
                        action = NotificationActionReceiver.ACTION_START_TIMER,
                        taskId = spark.id,
                        notifId = -1,
                        extraTitle = spark.title,
                        extraMinutes = spark.estimatedMinutes
                    )
                )
            } else {
                views.setTextViewText(R.id.widget_spark_title, "No 10m sparks yet — dump one!")
                views.setTextViewText(R.id.widget_spark_meta, "Tap + Dump or 🎤 to add something small")
                views.setTextViewText(R.id.widget_btn_start_10m, "▶ 10m Timer")
                views.setOnClickPendingIntent(
                    R.id.widget_btn_start_10m,
                    NotificationHelper.openAppIntent(context, "TIMER")
                )
            }

            // Refresh button
            val refreshPi = PendingIntent.getBroadcast(
                context,
                950 + appWidgetId,
                Intent(context, SmallPotatoWidgetProvider::class.java).apply {
                    action = ACTION_WIDGET_REFRESH
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPi)

            // Quick Dump button -> opens Chat
            views.setOnClickPendingIntent(
                R.id.widget_btn_dump,
                NotificationHelper.openAppIntent(context, "DUMP")
            )

            // Voice button -> opens Chat + triggers Voice Typing
            views.setOnClickPendingIntent(
                R.id.widget_btn_voice,
                NotificationHelper.openAppIntent(context, "VOICE")
            )

            // Root tap opens app
            views.setOnClickPendingIntent(
                R.id.widget_root,
                NotificationHelper.openAppIntent(context, "CHAT")
            )

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
