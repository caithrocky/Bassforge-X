package com.example

import android.app.Application

class BassForgeApplication : Application() {
    lateinit var container: BassForgeContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = BassForgeContainer(this)
        container.initializeEngines()
    }
}
