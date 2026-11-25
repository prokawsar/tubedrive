package com.tubedrive.data.share

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import com.tubedrive.data.db.Status
import com.tubedrive.data.db.VideoDao
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.data.media.MediaScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.security.SecureRandom

/**
 * Adds videos shared to TubeDrive (from a gallery's share button) to the upload queue.
 *
 * A share only grants temporary read access, but uploads happen later in the background. So each video is
 * matched to its MediaStore entry, which TubeDrive can read with its own media permission, either by id
 * (content://media/… links) or by file name and size (e.g. Google Photos links to on-device videos).
 * Only when there is no match (cloud-only files, other apps) is the file copied into app storage. The copy
 * is deleted after the upload.
 */
class ShareImporter(
    private val context: Context,
    private val dao: VideoDao,
    private val scanner: MediaScanner,
) {
    data class Report(
        val added: Int = 0,
        val alreadyQueued: Int = 0,
        /** File names already on YouTube (same video, or another with the same name). */
        val alreadyUploaded: List<String> = emptyList(),
        val failed: List<String> = emptyList(),
    )

    /** @param onCopy (fileName, copiedBytes, totalBytes) while copying a file that isn't in MediaStore. */
    suspend fun import(uris: List<Uri>, onCopy: (String, Long, Long) -> Unit): Report = withContext(Dispatchers.IO) {
        cleanupCopies()
        var report = Report()
        for (uri in uris.distinct()) {
            currentCoroutineContext().ensureActive()
            report = try {
                val (outcome, name) = importOne(uri, onCopy)
                when (outcome) {
                    Outcome.ADDED -> report.copy(added = report.added + 1)
                    Outcome.QUEUED -> report.copy(alreadyQueued = report.alreadyQueued + 1)
                    Outcome.DONE -> report.copy(alreadyUploaded = report.alreadyUploaded + name)
                }
            } catch (e: ShareException) {
                report.copy(failed = report.failed + e.message.orEmpty())
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "Couldn't add shared video $uri", e)
                report.copy(failed = report.failed + "${nameOf(uri) ?: "A video"}: ${e.message ?: "couldn't be read"}")
            }
        }
        report
    }

    private enum class Outcome { ADDED, QUEUED, DONE }
    private class ShareException(message: String) : Exception(message)

    private suspend fun importOne(uri: Uri, onCopy: (String, Long, Long) -> Unit): Pair<Outcome, String> {
        val resolver = context.contentResolver
        val meta = openableMeta(uri)
        val found = findInMediaStore(uri, meta.first ?: "", meta.second)
        val name = found?.displayName ?: meta.first ?: uri.lastPathSegment ?: "video"
        val mime = resolver.getType(uri) ?: mimeFromName(name)
        if (mime != null && !mime.startsWith("video/")) throw ShareException("$name isn't a video")

        // A video with this name is already on YouTube: don't upload (or copy) it again.
        if (dao.findUploadedByName(name, found?.mediaId ?: 0) != null) return Outcome.DONE to name

        if (found != null) return enqueue(found) to name

        // Not readable later through MediaStore: copy it now, while the share grant is valid.
        val size = meta.second ?: -1L
        dao.findShared(name, size)?.let { existing ->
            return (if (existing.status == Status.DONE) Outcome.DONE else enqueue(existing)) to name
        }
        val dir = copiesDir().apply { mkdirs() }
        if (size > 0 && dir.usableSpace < size + FREE_SPACE_MARGIN) {
            throw ShareException("$name: not enough free space to prepare it (needs ${size / 1_000_000} MB)")
        }
        val ext = name.substringAfterLast('.', "mp4").take(8)
        val dest = File(dir, "${System.currentTimeMillis()}-${random.nextInt(1_000_000)}.$ext")
        try {
            resolver.openInputStream(uri)?.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    var copied = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        copied += n
                        onCopy(name, copied, size)
                    }
                }
            } ?: throw ShareException("$name couldn't be opened")
        } catch (e: Throwable) {
            dest.delete()
            throw e
        }
        val now = System.currentTimeMillis()
        dao.upsert(
            VideoEntity(
                mediaId = -(1 + random.nextLong().and(Long.MAX_VALUE - 1)), // negative: not a MediaStore id
                contentUri = Uri.fromFile(dest).toString(),
                displayName = name,
                sizeBytes = dest.length(),
                mimeType = mime ?: "video/mp4",
                dateTakenMs = now,
                dateAddedMs = now,
                durationMs = 0,
                bucketId = null,
                bucketName = null,
                discoveredAt = now,
                manual = true,
                sharedAt = now,
            )
        )
        return Outcome.ADDED to name
    }

    /**
     * Queues a MediaStore video (or an existing row) at the front of the upload queue, keeping any resumable
     * session and earlier history. A video that was already queued moves to the front too.
     */
    private suspend fun enqueue(item: VideoEntity): Outcome {
        val existing = dao.get(item.mediaId)
        val now = System.currentTimeMillis()
        return when (existing?.status) {
            null -> {
                dao.upsert(item.copy(manual = true, sharedAt = now))
                Outcome.ADDED
            }
            Status.DONE -> Outcome.DONE
            Status.PENDING, Status.UPLOADING -> {
                dao.markShared(existing.mediaId, now)
                Outcome.QUEUED
            }
            else -> { // PAUSED, FAILED, SKIPPED, REMOVED
                dao.upsert(
                    existing.copy(
                        status = Status.PENDING, manual = true, sharedAt = now, lastError = null, completedAt = null,
                    )
                )
                Outcome.ADDED
            }
        }
    }

    private suspend fun findInMediaStore(uri: Uri, name: String, size: Long?): VideoEntity? {
        // content://media/…/video/media/123 (Samsung Gallery, Files, most stock galleries)
        if (uri.authority == MediaStore.AUTHORITY) {
            val id = runCatching { ContentUris.parseId(uri) }.getOrDefault(-1L)
            if (id > 0) {
                runCatching { scanner.queryVideos("${MediaStore.Video.Media._ID} = ?", arrayOf(id.toString())) }
                    .getOrNull()?.firstOrNull()?.let { return it }
            }
        }
        // Other providers (e.g. Google Photos) for on-device videos: same name and size.
        if (size != null && size > 0) {
            return runCatching {
                scanner.queryVideos(
                    "${MediaStore.Video.Media.DISPLAY_NAME} = ? AND ${MediaStore.Video.Media.SIZE} = ?",
                    arrayOf(name, size.toString()),
                )
            }.getOrNull()?.firstOrNull()
        }
        return null
    }

    private fun openableMeta(uri: Uri): Pair<String?, Long?> = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { c ->
                if (!c.moveToFirst()) return@use null to null
                val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { c.getString(it) }
                val s = c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { c.getLong(it) }
                n to s
            }
    }.getOrNull() ?: (null to null)

    private fun nameOf(uri: Uri) = openableMeta(uri).first

    private fun mimeFromName(name: String): String? =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())

    private fun copiesDir() = File(context.noBackupFilesDir, "shared")

    /** Deletes the app's copy of a shared video once it's on YouTube. */
    fun deleteCopy(item: VideoEntity) {
        copyFile(item.contentUri)?.delete()
    }

    /**
     * Deletes copies no queued video refers to any more (removed or finished). Recent files are kept: they may
     * still be being copied, or belong to a removal the user can still undo.
     */
    suspend fun cleanupCopies() = withContext(Dispatchers.IO) {
        val files = copiesDir().listFiles() ?: return@withContext
        val inUse = dao.copyUris().mapNotNull { copyFile(it)?.name }.toSet()
        val cutoff = System.currentTimeMillis() - 10 * 60 * 1000L
        files.filter { it.name !in inUse && it.lastModified() < cutoff }.forEach { it.delete() }
    }

    private fun copyFile(contentUri: String): File? {
        val uri = Uri.parse(contentUri)
        if (uri.scheme != "file") return null
        val f = File(uri.path ?: return null)
        return f.takeIf { it.parentFile?.canonicalPath == copiesDir().canonicalPath }
    }

    private companion object {
        const val TAG = "TubeDriveShare"
        const val FREE_SPACE_MARGIN = 200L * 1024 * 1024
        val random = SecureRandom()
    }
}
