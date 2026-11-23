package com.tubedrive.data.youtube

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import android.content.Context
import com.tubedrive.data.FileGoneException
import com.tubedrive.data.PermanentUploadException
import com.tubedrive.data.db.VideoDao
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.data.youtube.YouTubeApi.SessionState
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/** Uploads one queued video with the resumable protocol, persisting progress after every chunk. */
class Uploader(
    private val context: Context,
    private val dao: VideoDao,
    private val api: YouTubeApi,
) {
    private val resolver: ContentResolver get() = context.contentResolver

    /**
     * @param onProgress (bytesSent, totalBytes), called from a network thread.
     * @return the YouTube video id.
     */
    suspend fun upload(item: VideoEntity, privacy: String, onProgress: (Long, Long) -> Unit): String {
        val uri = Uri.parse(item.contentUri)
        val size = currentSize(uri)
        if (size <= 0) throw PermanentUploadException("File is empty")

        var session: String? = item.sessionUri?.takeIf { item.sessionSize == size }
        var offset = 0L
        if (session != null) {
            when (val s = api.queryProgress(session, size)) {
                is SessionState.Complete -> return s.videoId
                is SessionState.Incomplete -> offset = s.nextOffset
                SessionState.Expired -> session = null
            }
        }
        if (session == null) {
            session = api.startUpload(metaFor(item, privacy), size, item.mimeType)
            dao.setSession(item.mediaId, session, size)
            offset = 0
        }

        val sent = AtomicLong(offset)
        onProgress(offset, size)
        var stalls = 0
        while (true) {
            val length = minOf(CHUNK_SIZE, size - offset)
            sent.set(offset)
            val state = try {
                api.uploadChunk(session, uri, offset, length, size, item.mimeType) { n ->
                    onProgress(sent.addAndGet(n), size)
                }
            } catch (e: FileNotFoundException) {
                throw FileGoneException("File was deleted from the device")
            }
            when (state) {
                is SessionState.Complete -> return state.videoId
                is SessionState.Incomplete -> {
                    if (state.nextOffset <= offset && ++stalls >= 3) throw IOException("Upload is not progressing")
                    offset = state.nextOffset
                    dao.setProgress(item.mediaId, offset)
                    onProgress(offset, size)
                }
                SessionState.Expired -> {
                    dao.setSession(item.mediaId, null, 0)
                    throw IOException("Upload session expired; restarting")
                }
            }
        }
    }

    private fun currentSize(uri: Uri): Long = try {
        resolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: throw FileGoneException("File not found")
    } catch (e: FileNotFoundException) {
        throw FileGoneException("File was deleted from the device")
    } catch (e: SecurityException) {
        throw FileGoneException("No permission to read this file")
    }

    private fun metaFor(item: VideoEntity, privacy: String): YouTubeApi.VideoMeta {
        val zone = ZoneId.systemDefault()
        val taken = Instant.ofEpochMilli(item.dateTakenMs)
        val nice = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault()).withZone(zone).format(taken)
        val baseName = item.displayName.substringBeforeLast('.')
        val title = sanitize("$nice · $baseName").take(100)

        val description = buildString {
            appendLine("Backed up by TubeDrive")
            appendLine()
            appendLine("Original file: ${item.displayName}")
            appendLine("Recorded: ${DateTimeFormatter.ISO_OFFSET_DATE_TIME.withZone(zone).format(taken)}")
            appendLine("Size: ${Formatter.formatShortFileSize(context, item.sizeBytes)}")
            item.bucketName?.let { appendLine("Folder: $it") }
            append("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        }
        return YouTubeApi.VideoMeta(
            title = title.ifBlank { "Video" },
            description = sanitize(description).take(4900),
            privacy = privacy,
            recordingDate = taken.toString(),
        )
    }

    /** YouTube rejects '<' and '>' in titles and descriptions. */
    private fun sanitize(s: String) = s.replace('<', '‹').replace('>', '›')

    private companion object {
        /** Must be a multiple of 256 KiB. */
        const val CHUNK_SIZE = 8L * 1024 * 1024
    }
}
