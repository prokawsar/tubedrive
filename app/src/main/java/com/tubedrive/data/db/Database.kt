package com.tubedrive.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

object Status {
    const val PENDING = "PENDING"
    const val UPLOADING = "UPLOADING"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
    const val SKIPPED = "SKIPPED"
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
)

data class StatusCount(val status: String, val count: Int)

@Dao
interface VideoDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(items: List<VideoEntity>): List<Long>

    @Query("SELECT * FROM videos WHERE status IN ('PENDING','UPLOADING') ORDER BY dateTakenMs ASC LIMIT 1")
    suspend fun nextToUpload(): VideoEntity?

    @Query("SELECT COUNT(*) FROM videos WHERE status IN ('PENDING','UPLOADING')")
    suspend fun pendingCount(): Int

    @Query(
        """SELECT * FROM videos ORDER BY
           CASE status WHEN 'UPLOADING' THEN 0 WHEN 'PENDING' THEN 1 WHEN 'FAILED' THEN 2 ELSE 3 END,
           COALESCE(completedAt, dateTakenMs) DESC
           LIMIT :limit"""
    )
    fun observeList(limit: Int): Flow<List<VideoEntity>>

    @Query("SELECT status, COUNT(*) AS count FROM videos GROUP BY status")
    fun observeCounts(): Flow<List<StatusCount>>

    @Query("SELECT COUNT(*) FROM videos WHERE status = 'DONE' AND completedAt >= :sinceMs")
    fun observeDoneSince(sinceMs: Long): Flow<Int>

    @Query("UPDATE videos SET status = 'UPLOADING', attempts = attempts + 1 WHERE mediaId = :id")
    suspend fun markUploading(id: Long)

    /** Back to the queue, keeping the resumable session so we continue where we left off. */
    @Query("UPDATE videos SET status = 'PENDING', lastError = :error WHERE mediaId = :id")
    suspend fun markPending(id: Long, error: String?)

    @Query("UPDATE videos SET sessionUri = :session, sessionSize = :size, bytesUploaded = 0 WHERE mediaId = :id")
    suspend fun setSession(id: Long, session: String?, size: Long)

    @Query("UPDATE videos SET bytesUploaded = :bytes WHERE mediaId = :id")
    suspend fun setProgress(id: Long, bytes: Long)

    @Query(
        """UPDATE videos SET status = 'DONE', youtubeId = :youtubeId, completedAt = :at,
           sessionUri = NULL, bytesUploaded = sizeBytes, lastError = NULL WHERE mediaId = :id"""
    )
    suspend fun markDone(id: Long, youtubeId: String, at: Long)

    @Query("UPDATE videos SET status = 'FAILED', lastError = :error, completedAt = :at WHERE mediaId = :id")
    suspend fun markFailed(id: Long, error: String?, at: Long)

    @Query("UPDATE videos SET status = 'SKIPPED', lastError = :reason, sessionUri = NULL, completedAt = :at WHERE mediaId = :id")
    suspend fun markSkipped(id: Long, reason: String, at: Long)

    @Query("UPDATE videos SET status = 'PENDING', lastError = NULL, completedAt = NULL WHERE status = 'FAILED'")
    suspend fun retryAllFailed(): Int

    @Query("UPDATE videos SET status = 'PENDING', lastError = NULL, completedAt = NULL WHERE mediaId = :id AND status IN ('FAILED','SKIPPED')")
    suspend fun retry(id: Long)

    /** Drop queued items from folders the user deselected (never touches finished ones). */
    @Query("DELETE FROM videos WHERE status = 'PENDING' AND sessionUri IS NULL AND (bucketId IS NULL OR bucketId NOT IN (:bucketIds))")
    suspend fun deletePendingOutside(bucketIds: List<String>)

    /** Drop queued items older than the backup start (when "include existing videos" is turned off). */
    @Query("DELETE FROM videos WHERE status = 'PENDING' AND sessionUri IS NULL AND dateAddedMs < :beforeMs")
    suspend fun deletePendingBefore(beforeMs: Long)

    @Query("DELETE FROM videos")
    suspend fun clear()
}

@Database(entities = [VideoEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun videoDao(): VideoDao
}
