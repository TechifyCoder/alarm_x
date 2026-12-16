package com.riseup.alarm

import android.app.Application

class RiseupApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppContainer.init(this)
        AppContainer.scheduler.scheduleAll()
    }
}
