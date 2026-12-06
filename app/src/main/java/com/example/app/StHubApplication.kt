package com.example.app

import android.app.Application

/**
 * Custom Android Application entry point for ST Hub (SlantTech Hub).
 */
class StHubApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
