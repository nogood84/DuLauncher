package com.sl6.launcher

import android.app.Application
import com.sl6.launcher.core.Core

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Core.start(this)
    }
}
