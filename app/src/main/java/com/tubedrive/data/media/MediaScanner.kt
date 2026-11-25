package com.tubedrive.data.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.tubedrive.data.db.VideoDao
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.data.db.markQueuedDuplicates
import com.tubedrive.data.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class MediaAccess { FULL, PARTIAL, NONE }

/** Finds videos in MediaStore and queues the ones that match the user's folder selection. */
class MediaScanner(
    private val context: Context,
    private val dao: VideoDao,
    private val settings: SettingsStore,
) {
    data class Folder(val bucketId: String, val name: String, val count: Int)

    fun access(): MediaAccess {
        fun granted(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED
        return when {
            Build.VERSION.SDK_INT >= 33 && granted(Manifest.permission.READ_MEDIA_VIDEO) -> MediaAccess.FULL
            Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> MediaAccess.PARTIAL
            Build.VERSION.SDK_INT < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> MediaAccess.FULL
            else -> MediaAccess.NONE
        }
    }

    suspend fun listFolders(): List<Folder> = withContext(Dispatchers.IO) {
        if (access() == MediaAccess.NONE) return@withContext emptyList()
        val counts = linkedMapOf<String, Pair<String, Int>>()
        context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Video.Media.BUCKET_ID, MediaStore.Video.Media.BUCKET_DISPLAY_NAME),
            null, null,
            "${MediaStore.Video.Media.BUCKET_DISPLAY_NAME} ASC",
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            while (c.moveToNext()) {
                val id = c.getString(idCol) ?: continue
                val name = c.getString(nameCol) ?: "(unnamed)"
                val prev = counts[id]
                counts[id] = name to ((prev?.second ?: 0) + 1)
            }
        }
        counts.map { (id, v) -> Folder(id, v.first, v.second) }
            .sortedWith(compareByDescending<Folder> { it.name.equals("Camera", ignoreCase = true) }.thenBy { it.name.lowercase() })
    }

    data class Summary(val count: Int, val bytes: Long)

    /** Count and total size of videos in [folderIds] (empty = all), optionally only those added before [beforeSec]. */
    suspend fun summary(folderIds: Set<String>, beforeSec: Long?): Summary = withContext(Dispatchers.IO) {
        if (access() == MediaAccess.NONE) return@withContext Summary(0, 0)
        val where = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 29) where += "${MediaStore.Video.Media.IS_PENDING} = 0"
        if (beforeSec != null) {
            where += "${MediaStore.Video.Media.DATE_ADDED} < ?"; args += beforeSec.toString()
        }
        if (folderIds.isNotEmpty()) {
            where += "${MediaStore.Video.Media.BUCKET_ID} IN (${folderIds.joinToString(",") { "?" }})"; args += folderIds
        }
        var count = 0
        var bytes = 0L
        context.contentResolver.query(
            collection,
            arrayOf(MediaStore.Video.Media.SIZE),
            where.joinToString(" AND ").ifEmpty { null },
            args.toTypedArray().ifEmpty { null },
            null,
        )?.use { c ->
            val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            while (c.moveToNext()) {
                count++; bytes += c.getLong(size)
            }
        }
        Summary(count, bytes)
    }

    /** Queues matching videos not seen before. Returns the number of new rows. */
    suspend fun scan(): Int = withContext(Dispatchers.IO) {
        val s = settings.current()
        if (!s.setupComplete || access() == MediaAccess.NONE) return@withContext 0

        val selection = StringBuilder("${MediaStore.Video.Media.DATE_ADDED} >= ?")
        val args = mutableListOf(s.scanFromEpochSec.toString())
        if (Build.VERSION.SDK_INT >= 29) selection.append(" AND ${MediaStore.Video.Media.IS_PENDING} = 0")
        if (s.folderIds.isNotEmpty()) {
            selection.append(" AND ${MediaStore.Video.Media.BUCKET_ID} IN (${s.folderIds.joinToString(",") { "?" }})")
            args += s.folderIds
        }

        val found = queryVideos(selection.toString(), args.toTypedArray(), "${MediaStore.Video.Media.DATE_ADDED} ASC")

        // Keep the queue consistent with current settings.
        if (s.folderIds.isNotEmpty()) dao.deletePendingOutside(s.folderIds.toList())
        if (!s.includeExisting) dao.deletePendingBefore(s.scanFromEpochSec * 1000)

        val added = if (found.isEmpty()) 0 else dao.insertIgnore(found).count { it != -1L }
        dao.markQueuedDuplicates()
        added
    }

    /** Videos in MediaStore matching [selection] that this app can read, as new queue rows. */
    suspend fun queryVideos(selection: String?, args: Array<String>?, sort: String? = null): List<VideoEntity> =
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val found = mutableListOf<VideoEntity>()
            context.contentResolver.query(
                collection,
                arrayOf(
                    MediaStore.Video.Media._ID,
                    MediaStore.Video.Media.DISPLAY_NAME,
                    MediaStore.Video.Media.SIZE,
                    MediaStore.Video.Media.MIME_TYPE,
                    MediaStore.Video.Media.DATE_TAKEN,
                    MediaStore.Video.Media.DATE_ADDED,
                    MediaStore.Video.Media.DURATION,
                    MediaStore.Video.Media.BUCKET_ID,
                    MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
                ),
                selection, args, sort,
            )?.use { c ->
                val id = c.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val name = c.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val size = c.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val mime = c.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val taken = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_TAKEN)
                val added = c.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val duration = c.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val bucketId = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_ID)
                val bucketName = c.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                while (c.moveToNext()) {
                    val mediaId = c.getLong(id)
                    val addedMs = c.getLong(added) * 1000
                    val takenMs = c.getLong(taken).takeIf { it > 0 } ?: addedMs
                    val bytes = c.getLong(size)
                    if (bytes <= 0) continue
                    found += VideoEntity(
                        mediaId = mediaId,
                        contentUri = ContentUris.withAppendedId(collection, mediaId).toString(),
                        displayName = c.getString(name) ?: "video_$mediaId",
                        sizeBytes = bytes,
                        mimeType = c.getString(mime) ?: "video/*",
                        dateTakenMs = takenMs,
                        dateAddedMs = addedMs,
                        durationMs = c.getLong(duration),
                        bucketId = c.getString(bucketId),
                        bucketName = c.getString(bucketName),
                        discoveredAt = now,
                    )
                }
            }
            found
        }

    companion object {
        val collection: Uri =
            if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    }
}
