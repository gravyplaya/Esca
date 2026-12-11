package com.pdialer.android

import android.app.Application
import com.pdialer.android.call.Notifications

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        // The Zima Flow theme has a fixed palette. Wallpaper-based colours are not applied,
        // because they would replace the teal and cyan the whole app is built around.
        Notifications.createChannels(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
