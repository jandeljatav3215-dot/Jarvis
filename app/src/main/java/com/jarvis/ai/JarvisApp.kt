package com.jarvis.ai

import android.app.Application

class JarvisApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Jarvis.init(this)
    }
}
