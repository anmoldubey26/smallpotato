package com.smallpotato.app

import android.app.Application
import com.smallpotato.app.data.AppRepository
import com.smallpotato.app.notifications.NotificationHelper
import com.smallpotato.app.notifications.ReminderScheduler

class SmallPotatoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        AppRepository.get(this)
        ReminderScheduler.rescheduleAll(this)
    }
}
