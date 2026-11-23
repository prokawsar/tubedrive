package com.tubedrive.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tubedrive.AppGraph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Handles the "Pause" button on the upload progress notification. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_PAUSE) return
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val g = AppGraph.get(app)
                g.settings.setPaused(true)
                WorkScheduler.sync(app, g.settings.current())
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.tubedrive.action.PAUSE"
    }
}
