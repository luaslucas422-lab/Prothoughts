package com.prothoughts.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.service.ProService

class ProThoughtsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Bridge.init(this)
        val channel = NotificationChannel(
            ProService.CHANNEL,
            "Overlay manager",
            NotificationManager.IMPORTANCE_LOW,
        ).apply { setShowBadge(false) }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}
