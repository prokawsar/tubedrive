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
import com.tubedrive.data.db.Status
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.data.db.YouTubeUpload
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import java.io.IOException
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

        // Learn which videos are already on the channel, so a reinstall or a new phone doesn't upload them again.
        refreshYouTubeIndex(g, s.youtubeIndexedAt)?.let { return it }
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

            // Same file name already on YouTube: don't upload it twice.
            g.dao.findUploadedByName(item.displayName, item.mediaId)?.let { original ->
                g.dao.markDuplicate(item.mediaId, original.mediaId, original.youtubeId!!, System.currentTimeMillis())
                g.shares.deleteCopy(item)
                Log.i(TAG, "Already uploaded (same name): ${item.displayName}")
                continue
            }
            // Uploaded before this install (found on the channel): mark it backed up.
            g.dao.findOnYouTube(item.displayName)?.let { yt ->
                g.dao.markFoundOnYouTube(item.mediaId, yt.youtubeId, yt.uploadedAt)
                g.shares.deleteCopy(item)
                Log.i(TAG, "Already on YouTube: ${item.displayName}")
                continue
            }
            // 0 rows: the user paused or removed it a moment ago.
            if (g.dao.markUploading(item.mediaId) == 0) continue
            remainingAfter.set((g.dao.pendingCount() - 1).coerceAtLeast(0))
            currentName.set(item.displayName)
            sent.set(item.bytesUploaded)
            total.set(item.sizeBytes)
            try {
                val videoId = uploadUnlessStopped(g, item, s.privacy)
                if (videoId == null) {
                    Log.i(TAG, "Paused or removed by the user: ${item.displayName}")
                    continue
                }
                val doneAt = System.currentTimeMillis()
                g.dao.markDone(item.mediaId, videoId, doneAt)
                g.dao.insertYouTubeUploads(listOf(YouTubeUpload(item.displayName, videoId, doneAt)))
                g.shares.deleteCopy(item)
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
                Notifications.limitReached(ctx, until)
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

    /**
     * Uploads [item], or returns null if the user pauses or removes it meanwhile: a watcher sees its row leave
     * UPLOADING and cancels the upload, which aborts the HTTP call. The resumable session is kept for a resume.
     */
    private suspend fun uploadUnlessStopped(g: AppGraph, item: VideoEntity, privacy: String): String? = coroutineScope {
        val upload = async {
            g.uploader.upload(item, privacy) { done, size -> sent.set(done); total.set(size) }
        }
        val watcher = launch {
            g.dao.observeStatus(item.mediaId).first { it != Status.UPLOADING }
            upload.cancel()
        }
        try {
            upload.await()
        } catch (e: CancellationException) {
            if (!isActive) throw e // The worker itself was stopped.
            null
        } finally {
            watcher.cancel()
        }
    }

    /**
     * Re-reads the channel's TubeDrive uploads when the list is missing or a day old.
     * Returns a Result to stop with, or null to go on uploading. Without any list yet (fresh install),
     * uploading is held back rather than risk uploading everything twice.
     */
    private suspend fun refreshYouTubeIndex(g: AppGraph, indexedAt: Long): Result? {
        val now = System.currentTimeMillis()
        if (indexedAt != 0L && now - indexedAt < INDEX_MAX_AGE_MS) return null
        return try {
            val uploads = g.youtube.listTubeDriveUploads()
            g.dao.replaceYouTubeUploads(uploads)
            g.settings.setYouTubeIndexedAt(now)
            val marked = g.dao.markAlreadyOnYouTube()
            Log.i(TAG, "Channel has ${uploads.size} TubeDrive videos; $marked queued ones were already there")
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: AccountActionRequiredException) {
            g.settings.setAccountIssue(e.message)
            Notifications.needsAttention(applicationContext, e.message ?: "Open TubeDrive to fix sign-in.")
            Result.success()
        } catch (e: AuthFlowException) {
            g.settings.setAccountIssue(e.message)
            Notifications.needsAttention(applicationContext, e.message ?: "Open TubeDrive to fix sign-in.")
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't read the channel's videos", e)
            if (indexedAt == 0L) Result.retry() else null
        }
    }

    private suspend fun done(ctx: Context, uploaded: Int): Result {
        runCatching { AppGraph.get(ctx).shares.cleanupCopies() }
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
        /** Re-read the channel's uploads at most once a day (also catches uploads from another phone). */
        const val INDEX_MAX_AGE_MS = 24 * 60 * 60 * 1000L
        /** Guards against two upload runs in the same process uploading the same item. */
        val processLock = Mutex()
    }
}
