package com.tubedrive.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

object Status {
    const val PENDING = "PENDING"
    const val UPLOADING = "UPLOADING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
    const val SKIPPED = "SKIPPED"
    /** Held by the user; keeps its resumable session so it continues where it stopped. */
    const val PAUSED = "PAUSED"
    /** Removed by the user. Kept (hidden) so the scanner doesn't queue the file again. */
    const val REMOVED = "REMOVED"
}

/** Which list a Home stat opens. */
enum class VideoFilter(val title: String, val statuses: List<String>) {
    QUEUED("Queued", listOf(Status.UPLOADING, Status.PENDING, Status.PAUSED)),
    DONE("Backed up", listOf(Status.DONE)),
    FAILED("Failed", listOf(Status.FAILED, Status.SKIPPED)),
}

/** One video found on the device, keyed by its MediaStore id. Rows are never re-uploaded once DONE. */
@Entity(tableName = "videos", indices = [Index("status")])
data class VideoEntity(
    @PrimaryKey val mediaId: Long,
    val contentUri: String,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String,
    val dateTakenMs: Long,
    /** When MediaStore first saw the file (used for the "new videos only" cutoff). */
    val dateAddedMs: Long,
    val durationMs: Long,
    val bucketId: String?,
    val bucketName: String?,
    val status: String = Status.PENDING,
    /** Resumable upload session URL (valid about a week). */
    val sessionUri: String? = null,
    /** File size the session was opened with. */
    val sessionSize: Long = 0,
    val bytesUploaded: Long = 0,
    val youtubeId: String? = null,
    val lastError: String? = null,
    val attempts: Int = 0,
    val discoveredAt: Long,
    val completedAt: Long? = null,
    /** Added from the share sheet: exempt from the folder and "new videos only" rules. */
    @ColumnInfo(defaultValue = "0") val manual: Boolean = false,
    /** Not uploaded: a video with the same file name was already backed up (its mediaId). Status is DONE. */
    val duplicateOf: Long? = null,
    /** When the user shared it to TubeDrive: shared videos upload before everything else, first shared first. */
    val sharedAt: Long? = null,
)

/**
 * A video TubeDrive uploaded, as read back from the channel (the "Original file:" line of its description).
 * Survives a reinstall or a new phone, where the local upload history is gone.
 */
@Entity(tableName = "youtube_uploads")
data class YouTubeUpload(
    @PrimaryKey val fileName: String,
    val youtubeId: String,
    /** When it was added to the channel (epoch ms). */
    val uploadedAt: Long,
)

data class DuplicateMatch(val id: Long, val originalId: Long, val youtubeId: String)

data class StatusCount(val status: String, val count: Int)

@Dao
interface VideoDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<VideoEntity>): List<Long>

    /** Shared videos first (in the order they were shared), then the rest oldest first. */
    @Query(
        """SELECT * FROM videos WHERE status IN ('PENDING','UPLOADING')
           ORDER BY sharedAt IS NULL, sharedAt ASC, dateTakenMs ASC LIMIT 1"""
    )
    suspend fun nextToUpload(): VideoEntity?

    @Query("SELECT COUNT(*) FROM videos WHERE status IN ('PENDING','UPLOADING')")
    suspend fun pendingCount(): Int

    @Query(
        """SELECT * FROM videos WHERE status != 'REMOVED' ORDER BY
           CASE status WHEN 'UPLOADING' THEN 0 WHEN 'PENDING' THEN 1 WHEN 'PAUSED' THEN 2 WHEN 'FAILED' THEN 3 ELSE 4 END,
           COALESCE(completedAt, dateTakenMs) DESC
           LIMIT :limit"""
    )
    fun observeList(limit: Int): Flow<List<VideoEntity>>

    /** One Home list: queued in upload order (shared first, then oldest first), finished ones newest first. */
    @Query(
        """SELECT * FROM videos WHERE status IN (:statuses) ORDER BY
           CASE status WHEN 'UPLOADING' THEN 0 WHEN 'PENDING' THEN 1 WHEN 'PAUSED' THEN 2 ELSE 3 END,
           CASE WHEN status IN ('UPLOADING','PENDING','PAUSED') THEN sharedAt IS NULL ELSE 0 END,
           CASE WHEN status IN ('UPLOADING','PENDING','PAUSED') THEN sharedAt ELSE 0 END,
           CASE WHEN status IN ('UPLOADING','PENDING','PAUSED') THEN dateTakenMs ELSE -COALESCE(completedAt, dateTakenMs) END
           LIMIT 2000"""
    )
    fun observeByStatus(statuses: List<String>): Flow<List<VideoEntity>>

    /** Moves an already-queued video to the front (keeps its place if it was shared before). */
    @Query("UPDATE videos SET manual = 1, sharedAt = COALESCE(sharedAt, :at) WHERE mediaId = :id")
    suspend fun markShared(id: Long, at: Long)

    @Query("SELECT status FROM videos WHERE mediaId = :id")
    fun observeStatus(id: Long): Flow<String?>

    @Query("SELECT * FROM videos WHERE mediaId = :id")
    suspend fun get(id: Long): VideoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: VideoEntity)

    /** A video with this file name that's already on YouTube (the original upload, not a duplicate). */
    @Query(
        """SELECT * FROM videos WHERE displayName = :name AND mediaId != :exceptId AND status = 'DONE'
           AND duplicateOf IS NULL AND youtubeId IS NOT NULL LIMIT 1"""
    )
    suspend fun findUploadedByName(name: String, exceptId: Long): VideoEntity?

    /** Queued or paused videos whose file name is already on YouTube. */
    @Query(
        """SELECT v.mediaId AS id, d.mediaId AS originalId, d.youtubeId AS youtubeId FROM videos v
           JOIN videos d ON d.displayName = v.displayName AND d.mediaId != v.mediaId AND d.status = 'DONE'
           AND d.duplicateOf IS NULL AND d.youtubeId IS NOT NULL
           WHERE v.status IN ('PENDING','UPLOADING','PAUSED')"""
    )
    suspend fun queuedDuplicates(): List<DuplicateMatch>

    @Query(
        """UPDATE videos SET status = 'DONE', duplicateOf = :originalId, youtubeId = :youtubeId, completedAt = :at,
           sessionUri = NULL, lastError = NULL WHERE mediaId = :id AND status IN ('PENDING','UPLOADING','PAUSED')"""
    )
    suspend fun markDuplicate(id: Long, originalId: Long, youtubeId: String, at: Long): Int

    /** A shared video that was copied into app storage before (same name and size). */
    @Query(
        """SELECT * FROM videos WHERE manual = 1 AND mediaId < 0 AND status != 'REMOVED'
           AND displayName = :name AND (:size < 0 OR sizeBytes = :size) LIMIT 1"""
    )
    suspend fun findShared(name: String, size: Long): VideoEntity?

    /** Copies of shared videos still needed for an upload. */
    @Query("SELECT contentUri FROM videos WHERE contentUri LIKE 'file:%' AND status NOT IN ('DONE','REMOVED')")
    suspend fun copyUris(): List<String>
    /** Duplicates count separately ("DUPLICATE"), so "Backed up" is the number of real uploads. */
    @Query("SELECT CASE WHEN duplicateOf IS NOT NULL THEN 'DUPLICATE' ELSE status END AS status, COUNT(*) AS count FROM videos GROUP BY 1")
    fun observeCounts(): Flow<List<StatusCount>>

    @Query("SELECT COUNT(*) FROM videos WHERE status = 'DONE' AND duplicateOf IS NULL AND completedAt >= :sinceMs")
    fun observeDoneSince(sinceMs: Long): Flow<Int>

    /** @return 0 if the user paused or removed it in the meantime. */
    @Query("UPDATE videos SET status = 'UPLOADING', attempts = attempts + 1 WHERE mediaId = :id AND status IN ('PENDING','UPLOADING')")
    suspend fun markUploading(id: Long): Int

    /** Back to the queue, keeping the resumable session so we continue where we left off. Leaves user pauses/removals alone. */
    @Query("UPDATE videos SET status = 'PENDING', lastError = :error WHERE mediaId = :id AND status = 'UPLOADING'")
    suspend fun markPending(id: Long, error: String?)

    /** User pause: queued or uploading → PAUSED (the upload worker notices and moves on). */
    @Query("UPDATE videos SET status = 'PAUSED' WHERE mediaId = :id AND status IN ('PENDING','UPLOADING')")
    suspend fun pause(id: Long)

    @Query("UPDATE videos SET status = 'PENDING' WHERE mediaId = :id AND status = 'PAUSED'")
    suspend fun resume(id: Long)

    /** Hides the video from TubeDrive. Finished uploads stay on YouTube. */
    @Query("UPDATE videos SET status = 'REMOVED', completedAt = :at WHERE mediaId = :id AND status != 'DONE'")
    suspend fun remove(id: Long, at: Long)

    /** Undo a removal (a resumable session, if any, is reused). */
    @Query("UPDATE videos SET status = :status, completedAt = :completedAt WHERE mediaId = :id AND status = 'REMOVED'")
    suspend fun unremove(id: Long, status: String, completedAt: Long?)

    @Query("UPDATE videos SET sessionUri = :session, sessionSize = :size, bytesUploaded = 0 WHERE mediaId = :id")
    suspend fun setSession(id: Long, session: String?, size: Long)

    @Query("UPDATE videos SET bytesUploaded = :bytes WHERE mediaId = :id")
    suspend fun setProgress(id: Long, bytes: Long)

    @Query(
        """UPDATE videos SET status = 'DONE', youtubeId = :youtubeId, completedAt = :at,
           sessionUri = NULL, bytesUploaded = sizeBytes, lastError = NULL WHERE mediaId = :id"""
    )
    suspend fun markDone(id: Long, youtubeId: String, at: Long)

    @Query("UPDATE videos SET status = 'FAILED', lastError = :error, completedAt = :at WHERE mediaId = :id AND status = 'UPLOADING'")
    suspend fun markFailed(id: Long, error: String?, at: Long)

    @Query("UPDATE videos SET status = 'SKIPPED', lastError = :reason, sessionUri = NULL, completedAt = :at WHERE mediaId = :id AND status = 'UPLOADING'")
    suspend fun markSkipped(id: Long, reason: String, at: Long)

    @Query("UPDATE videos SET status = 'PENDING', lastError = NULL, completedAt = NULL WHERE status = 'FAILED'")
    suspend fun retryAllFailed(): Int

    @Query("UPDATE videos SET status = 'PENDING', lastError = NULL, completedAt = NULL WHERE mediaId = :id AND status IN ('FAILED','SKIPPED')")
    suspend fun retry(id: Long)

    /** Drop queued items from folders the user deselected (never touches finished ones). */
    @Query("DELETE FROM videos WHERE status = 'PENDING' AND manual = 0 AND sessionUri IS NULL AND (bucketId IS NULL OR bucketId NOT IN (:bucketIds))")
    suspend fun deletePendingOutside(bucketIds: List<String>)

    /** Drop queued items older than the backup start (when "include existing videos" is turned off). */
    @Query("DELETE FROM videos WHERE status = 'PENDING' AND manual = 0 AND sessionUri IS NULL AND dateAddedMs < :beforeMs")
    suspend fun deletePendingBefore(beforeMs: Long)

    @Query("DELETE FROM videos")
    suspend fun clear()

    // --- Videos already on the channel (see YouTubeUpload) ---

    @Query("DELETE FROM youtube_uploads")
    suspend fun clearYouTubeUploads()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertYouTubeUploads(items: List<YouTubeUpload>)

    /** Replaces the whole list with a fresh read of the channel. */
    @Transaction
    suspend fun replaceYouTubeUploads(items: List<YouTubeUpload>) {
        clearYouTubeUploads()
        insertYouTubeUploads(items)
    }

    @Query("SELECT * FROM youtube_uploads WHERE fileName = :name LIMIT 1")
    suspend fun findOnYouTube(name: String): YouTubeUpload?

    /** One video turned out to be on the channel already: mark it backed up instead of uploading it. */
    @Query(
        """UPDATE videos SET status = 'DONE', youtubeId = :youtubeId, completedAt = :uploadedAt,
           sessionUri = NULL, bytesUploaded = sizeBytes, lastError = NULL
           WHERE mediaId = :id AND status IN ('PENDING','UPLOADING','PAUSED')"""
    )
    suspend fun markFoundOnYouTube(id: Long, youtubeId: String, uploadedAt: Long): Int

    /** Every waiting or failed video whose file name is already on the channel is marked backed up. */
    @Query(
        """UPDATE videos SET status = 'DONE',
           youtubeId = (SELECT y.youtubeId FROM youtube_uploads y WHERE y.fileName = videos.displayName),
           completedAt = (SELECT y.uploadedAt FROM youtube_uploads y WHERE y.fileName = videos.displayName),
           sessionUri = NULL, bytesUploaded = sizeBytes, lastError = NULL
           WHERE status IN ('PENDING','UPLOADING','PAUSED','FAILED')
           AND displayName IN (SELECT fileName FROM youtube_uploads)"""
    )
    suspend fun markAlreadyOnYouTube(): Int
}

@Database(entities = [VideoEntity::class, YouTubeUpload::class], version = 4, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao

    companion object {
        /** v2: `manual` flag for videos shared to TubeDrive, `duplicateOf` for same-name videos not re-uploaded. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN manual INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE videos ADD COLUMN duplicateOf INTEGER")
            }
        }

        /** v3: `sharedAt` puts shared videos at the front of the upload queue. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE videos ADD COLUMN sharedAt INTEGER")
                // Shared videos still waiting keep their place ahead of the rest.
                db.execSQL("UPDATE videos SET sharedAt = discoveredAt WHERE manual = 1 AND status IN ('PENDING','UPLOADING','PAUSED')")
            }
        }

        /** v4: `youtube_uploads`, the TubeDrive videos already on the channel, so a reinstall doesn't upload them again. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `youtube_uploads` (`fileName` TEXT NOT NULL, " +
                        "`youtubeId` TEXT NOT NULL, `uploadedAt` INTEGER NOT NULL, PRIMARY KEY(`fileName`))"
                )
            }
        }
    }
}

/**
 * Marks queued videos whose file name is already on YouTube as "already uploaded" instead of uploading them
 * again. Returns the rows it marked, so copies of shared files can be cleaned up.
 */
suspend fun VideoDao.markQueuedDuplicates(): List<DuplicateMatch> {
    markAlreadyOnYouTube()
    val now = System.currentTimeMillis()
    return queuedDuplicates()
        .distinctBy { it.id }
        .filter { markDuplicate(it.id, it.originalId, it.youtubeId, now) > 0 }
}
