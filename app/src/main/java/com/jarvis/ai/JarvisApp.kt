package com.jarvis.ai

import android.app.Application

class JarvisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                getSharedPreferences("jarvis", MODE_PRIVATE).edit()
                    .putString("crash", android.util.Log.getStackTraceString(e).take(1500)).commit()
            } catch (_: Throwable) {
            }
            old?.uncaughtException(t, e)
        }
        Jarvis.init(this)
    }
}
