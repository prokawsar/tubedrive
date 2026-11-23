package com.tubedrive.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.tubedrive.data.media.MediaScanner
import com.tubedrive.data.settings.AppSettings
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * How work is wired:
 *  - SCAN_TRIGGER: one-shot scan that fires when MediaStore videos change; re-arms itself.
 *  - SCAN_PERIODIC: hourly safety-net scan (triggers can be missed after reboots/app updates).
 *  - UPLOAD: drains the queue under the user's network/charging constraints.
 *  - RESUME: delayed scan after a YouTube limit, which then re-enqueues UPLOAD.
 */
object WorkScheduler {
    const val UPLOAD = "upload"
    private const val SCAN_TRIGGER = "scan-trigger"
    private const val SCAN_PERIODIC = "scan-periodic"
    private const val RESUME = "resume-after-limit"

    private val PACIFIC: ZoneId = ZoneId.of("America/Los_Angeles")

    fun sync(context: Context, s: AppSettings) {
        val wm = WorkManager.getInstance(context)
        if (!s.backupActive) {
            listOf(SCAN_TRIGGER, SCAN_PERIODIC, UPLOAD, RESUME).forEach(wm::cancelUniqueWork)
            return
        }
        armContentTrigger(context)
        wm.enqueueUniquePeriodicWork(
            SCAN_PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ScanWorker>(1, TimeUnit.HOURS).build(),
        )
    }

    fun armContentTrigger(context: Context) {
        val req = OneTimeWorkRequestBuilder<ScanWorker>()
            .setConstraints(
                Constraints.Builder()
                    .addContentUriTrigger(MediaScanner.collection, true)
                    .setTriggerContentUpdateDelay(Duration.ofSeconds(10))
                    .setTriggerContentMaxDelay(Duration.ofMinutes(2))
                    .build()
            )
            .setInputData(workDataOf(ScanWorker.KEY_FROM_TRIGGER to true))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(SCAN_TRIGGER, ExistingWorkPolicy.REPLACE, req)
    }

    /** Queue an upload run. [replace] = re-apply changed constraints (Wi-Fi/charging) or force a run now. */
    fun enqueueUpload(context: Context, s: AppSettings, replace: Boolean = false) {
        val req = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresCharging(s.chargingOnly)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofMinutes(1))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            UPLOAD,
            if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            req,
        )
    }

    fun scheduleResume(context: Context, atMs: Long) {
        val delay = (atMs - System.currentTimeMillis()).coerceAtLeast(0)
        val req = OneTimeWorkRequestBuilder<ScanWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(RESUME, ExistingWorkPolicy.REPLACE, req)
    }

    /** YouTube API quota resets at midnight Pacific time. */
    fun nextQuotaReset(): Long =
        ZonedDateTime.now(PACIFIC).toLocalDate().plusDays(1).atStartOfDay(PACIFIC)
            .plusMinutes(5).toInstant().toEpochMilli()

    /** Start of the current quota day, for the "uploaded today" counter. */
    fun quotaDayStart(): Long =
        ZonedDateTime.now(PACIFIC).toLocalDate().atStartOfDay(PACIFIC).toInstant().toEpochMilli()
}
