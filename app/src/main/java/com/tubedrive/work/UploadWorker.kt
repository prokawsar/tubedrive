package com.tubedrive.work

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tubedrive.AppGraph
import com.tubedrive.data.AccountActionRequiredException
import com.tubedrive.data.AuthFlowException
import com.tubedrive.data.FileGoneException
import com.tubedrive.data.PermanentUploadException
import com.tubedrive.data.QuotaExceededException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.io.IOException
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Drains the upload queue one video at a time (oldest first).
 *
 * Runs as a foreground service when allowed (long uploads). If Android refuses to start
 * a foreground service from the background, it still runs within the normal ~10 minute job
 * window; the resumable session means the next run continues from the last chunk.
 */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val sent = AtomicLong(0)
    private val total = AtomicLong(0)
    private val currentName = AtomicReference("")
    private val remainingAfter = AtomicInteger(0)
    @Volatile private var isForeground = false

    override suspend fun doWork(): Result {
        if (!processLock.tryLock()) return Result.success()
        return try {
            coroutineScope {
                val ticker = launch { progressTicker() }
                try {
                    drainQueue()
                } finally {
                    ticker.cancel()
                }
            }
        } finally {
            processLock.unlock()
        }
    }

    private suspend fun drainQueue(): Result {
        val ctx = applicationContext
        val g = AppGraph.get(ctx)
        var s = g.settings.current()
        if (!s.backupActive || !g.credentials.isSignedIn) return Result.success()

        val now = System.currentTimeMillis()
        if (s.limitPausedUntil > now) {
            WorkScheduler.scheduleResume(ctx, s.limitPausedUntil)
            return Result.success()
        }
        if (s.limitPausedUntil != 0L) g.settings.setLimitPause(0, null)

        runCatching { g.scanner.scan() }
        if (g.dao.pendingCount() == 0) return Result.success()

        total.set(0)
        tryForeground()

        var uploaded = 0
        while (!isStopped) {
            s = g.settings.current()
            if (!s.backupActive) break
            val item = g.dao.nextToUpload() ?: run {
                runCatching { g.scanner.scan() }
                g.dao.nextToUpload()
            } ?: break

            g.dao.markUploading(item.mediaId)
            remainingAfter.set((g.dao.pendingCount() - 1).coerceAtLeast(0))
            currentName.set(item.displayName)
            sent.set(item.bytesUploaded)
            total.set(item.sizeBytes)
            try {
                val videoId = g.uploader.upload(item, s.privacy) { done, size ->
                    sent.set(done); total.set(size)
                }
                g.dao.markDone(item.mediaId, videoId, System.currentTimeMillis())
                uploaded++
            } catch (e: CancellationException) {
                // Stopped by the system (constraints lost, timeout). Session is kept; next run resumes.
                withContext(NonCancellable) { g.dao.markPending(item.mediaId, null) }
                throw e
            } catch (e: FileGoneException) {
                g.dao.markSkipped(item.mediaId, e.message ?: "File missing", System.currentTimeMillis())
            } catch (e: PermanentUploadException) {
                g.dao.markFailed(item.mediaId, e.message, System.currentTimeMillis())
            } catch (e: QuotaExceededException) {
                g.dao.markPending(item.mediaId, null)
                val until = if (e.reason == "uploadLimitExceeded") {
                    System.currentTimeMillis() + 24 * 60 * 60 * 1000L
                } else {
                    WorkScheduler.nextQuotaReset()
                }
                g.settings.setLimitPause(until, e.reason)
                WorkScheduler.scheduleResume(ctx, until)
                Notifications.limitReached(
                    ctx, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(until)),
                )
                return done(ctx, uploaded)
            } catch (e: AccountActionRequiredException) {
                g.dao.markPending(item.mediaId, null)
                g.settings.setAccountIssue(e.message)
                Notifications.needsAttention(ctx, e.message ?: "Open TubeDrive to fix sign-in.")
                return done(ctx, uploaded)
            } catch (e: AuthFlowException) {
                g.dao.markPending(item.mediaId, null)
                g.settings.setAccountIssue(e.message)
                Notifications.needsAttention(ctx, e.message ?: "Open TubeDrive to fix sign-in.")
                return done(ctx, uploaded)
            } catch (e: IOException) {
                Log.w(TAG, "Transient upload error", e)
                g.dao.markPending(item.mediaId, e.message)
                if (uploaded > 0) Notifications.summary(ctx, uploaded)
                return Result.retry()
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected upload error", e)
                g.dao.markFailed(item.mediaId, e.message ?: e.javaClass.simpleName, System.currentTimeMillis())
            }
        }
        return done(ctx, uploaded)
    }

    private fun done(ctx: Context, uploaded: Int): Result {
        if (uploaded > 0) Notifications.summary(ctx, uploaded)
        return Result.success()
    }

    private suspend fun tryForeground() {
        isForeground = try {
            setForeground(
                Notifications.progressInfo(applicationContext, currentName.get(), remainingAfter.get(), sent.get(), total.get())
            )
            true
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException (Android 12+, started from background) etc.
            Log.i(TAG, "Running without foreground service: ${e.message}")
            false
        }
    }

    private suspend fun progressTicker() = coroutineScope {
        var lastSent = -1L
        while (isActive) {
            delay(2000)
            val s = sent.get()
            if (isForeground && s != lastSent && total.get() > 0) {
                lastSent = s
                tryForeground()
            }
        }
    }

    private companion object {
        const val TAG = "UploadWorker"
        /** Guards against two upload runs in the same process uploading the same item. */
        val processLock = Mutex()
    }
}
