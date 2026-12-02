package com.tubedrive.data.youtube

import android.util.Log
import com.tubedrive.data.db.VideoDao
import com.tubedrive.data.settings.SettingsStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The list of videos TubeDrive already put on the user's channel (see [com.tubedrive.data.db.YouTubeUpload]).
 * Read from YouTube when it's missing (fresh install, new sign-in) or a day old, and used to mark queued videos
 * as backed up instead of uploading them twice.
 */
class ChannelIndex(
    private val api: YouTubeApi,
    private val dao: VideoDao,
    private val settings: SettingsStore,
) {
    private val mutex = Mutex()

    /**
     * Re-reads the channel if needed (always when [force]). Throws when YouTube can't be reached.
     * @return how many queued videos turned out to be on the channel already.
     */
    suspend fun refresh(force: Boolean = false): Int = mutex.withLock {
        val now = System.currentTimeMillis()
        val at = settings.current().youtubeIndexedAt
        if (!force && at != 0L && now - at < MAX_AGE_MS) return 0
        val uploads = api.listTubeDriveUploads()
        dao.replaceYouTubeUploads(uploads)
        settings.setYouTubeIndexedAt(now)
        val marked = dao.markAlreadyOnYouTube()
        Log.i(TAG, "Channel has ${uploads.size} TubeDrive videos; $marked queued ones were already there")
        marked
    }

    companion object {
        private const val TAG = "UploadWorker"
        /** Also catches uploads made from another phone. */
        const val MAX_AGE_MS = 24 * 60 * 60 * 1000L
    }
}
