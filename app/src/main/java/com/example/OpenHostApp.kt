package com.example

import android.app.Application
import com.example.core.common.AppContainer

class OpenHostApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
