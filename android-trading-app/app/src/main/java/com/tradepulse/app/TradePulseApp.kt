package com.tradepulse.app

import android.app.Application
import com.tradepulse.app.data.JournalStore
import com.tradepulse.app.data.ResultStore
import com.tradepulse.app.work.Notifier
import com.tradepulse.app.work.Scheduler

class TradePulseApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ResultStore.init(this)
        JournalStore.init(this)
        Notifier.createChannels(this)
        // Periodic fallback scan; the live scanner (foreground service) is started from the UI.
        Scheduler.schedule(this)
    }
}
