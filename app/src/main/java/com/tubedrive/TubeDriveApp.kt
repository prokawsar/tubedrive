package com.tubedrive

import android.app.Application
import com.tubedrive.work.Notifications
import com.tubedrive.work.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class TubeDriveApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        appScope.launch {
            val s = AppGraph.get(this@TubeDriveApp).settings.current()
            WorkScheduler.sync(this@TubeDriveApp, s)
        }
    }
}
