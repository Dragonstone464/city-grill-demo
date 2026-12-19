package com.tradepulse.app

import android.app.Application
import com.tradepulse.app.data.JournalStore
import com.tradepulse.app.data.Prefs
import com.tradepulse.app.data.ResultStore
import com.tradepulse.app.work.Notifier
import com.tradepulse.app.work.Scheduler

class TradePulseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ResultStore.init(this)
        JournalStore.init(this)
        Notifier.createChannel(this)
        // WorkManager persists the schedule across reboots; KEEP avoids resetting the timer on each launch.
        Scheduler.schedule(this, Prefs(this).settings().refreshMinutes, replace = false)
    }
}
