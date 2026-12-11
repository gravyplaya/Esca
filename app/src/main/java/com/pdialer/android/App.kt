package com.pdialer.android

import android.app.Application
import com.google.android.material.color.DynamicColors
import com.pdialer.android.call.Notifications

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        DynamicColors.applyToActivitiesIfAvailable(this)
        Notifications.createChannels(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
