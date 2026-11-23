package com.tubedrive.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tubedrive.AppGraph

/** Finds new videos and kicks off an upload run if anything is queued. */
class ScanWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val g = AppGraph.get(applicationContext)
        val s = g.settings.current()
        if (s.backupActive) {
            runCatching { g.scanner.scan() }
            if (g.dao.pendingCount() > 0) WorkScheduler.enqueueUpload(applicationContext, s)
            // Content-URI triggers are one-shot; re-arm for the next change.
            if (inputData.getBoolean(KEY_FROM_TRIGGER, false)) WorkScheduler.armContentTrigger(applicationContext)
        }
        return Result.success()
    }

    companion object {
        const val KEY_FROM_TRIGGER = "from_trigger"
    }
}
