package com.tubedrive.data.youtube

import android.content.ContentResolver
import android.net.Uri
import com.tubedrive.data.AccountActionRequiredException
import com.tubedrive.data.PermanentUploadException
import com.tubedrive.data.QuotaExceededException
import com.tubedrive.data.auth.OAuthManager
import com.tubedrive.data.db.YouTubeUpload
import com.tubedrive.data.net.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import org.json.JSONObject
import android.os.ParcelFileDescriptor
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant

/**
 * The few YouTube Data API v3 calls TubeDrive needs, over plain HTTPS.
 * Uploads use the resumable protocol so they survive network drops and process death.
 */
class YouTubeApi(
    private val http: OkHttpClient,
    private val oauth: OAuthManager,
    private val resolver: ContentResolver,
) {
    data class Channel(val id: String, val title: String)

    data class VideoMeta(
        val title: String,
        val description: String,
        val privacy: String,
        /** RFC 3339, e.g. 2026-11-19T10:15:00Z */
        val recordingDate: String?,
    )

    sealed interface SessionState {
        data class Complete(val videoId: String) : SessionState
        /** Next byte the server expects. */
        data class Incomplete(val nextOffset: Long) : SessionState
        data object Expired : SessionState
    }

    /** The signed-in user's channel, or null if they don't have one yet. */
    suspend fun myChannel(): Channel? {
        val resp = authed { token ->
            Request.Builder()
                .url("$API/channels?part=snippet&mine=true")
                .header("Authorization", "Bearer $token")
                .get().build()
        }
        resp.use {
            val body = it.body.string().orEmpty()
            if (!it.isSuccessful) throw errorFrom(it.code, body)
            val items = JSONObject(body).optJSONArray("items") ?: return null
            if (items.length() == 0) return null
            val ch = items.getJSONObject(0)
            return Channel(ch.getString("id"), ch.getJSONObject("snippet").optString("title", "Your channel"))
        }
    }

    /**
     * Every video on the user's channel that TubeDrive uploaded, keyed by the original file name from the
     * "Original file:" line of its description. Costs 1 quota unit per 50 videos.
     */
    suspend fun listTubeDriveUploads(): List<YouTubeUpload> {
        val uploadsPlaylist = authed { token ->
            Request.Builder()
                .url("$API/channels?part=contentDetails&mine=true&fields=items/contentDetails/relatedPlaylists/uploads")
                .header("Authorization", "Bearer $token")
                .get().build()
        }.use {
            val body = it.body.string().orEmpty()
            if (!it.isSuccessful) throw errorFrom(it.code, body)
            JSONObject(body).optJSONArray("items")?.optJSONObject(0)
                ?.optJSONObject("contentDetails")?.optJSONObject("relatedPlaylists")?.optString("uploads")
                ?.takeIf { p -> p.isNotBlank() }
        } ?: return emptyList()

        val found = LinkedHashMap<String, YouTubeUpload>()
        var pageToken: String? = null
        do {
            val url = "$API/playlistItems?part=snippet&maxResults=50&playlistId=$uploadsPlaylist" +
                "&fields=nextPageToken,items/snippet(description,publishedAt,resourceId/videoId)" +
                (pageToken?.let { "&pageToken=$it" } ?: "")
            pageToken = authed { token ->
                Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
            }.use {
                val body = it.body.string().orEmpty()
                // A channel that has never uploaded has no uploads playlist yet.
                if (it.code == 404) return found.values.toList()
                if (!it.isSuccessful) throw errorFrom(it.code, body)
                val json = JSONObject(body)
                val items = json.optJSONArray("items")
                for (i in 0 until (items?.length() ?: 0)) {
                    val sn = items!!.getJSONObject(i).optJSONObject("snippet") ?: continue
                    val name = ORIGINAL_FILE.find(sn.optString("description"))?.groupValues?.get(1)?.trim()
                        ?.takeIf { n -> n.isNotEmpty() } ?: continue
                    val id = sn.optJSONObject("resourceId")?.optString("videoId")?.takeIf { v -> v.isNotBlank() } ?: continue
                    val at = runCatching { Instant.parse(sn.optString("publishedAt")).toEpochMilli() }
                        .getOrDefault(System.currentTimeMillis())
                    // Newest first, so the first one seen for a name is kept.
                    found.putIfAbsent(name, YouTubeUpload(name, id, at))
                }
                json.optString("nextPageToken").takeIf { t -> t.isNotBlank() }
            }
        } while (pageToken != null)
        return found.values.toList()
    }

    /** Opens a resumable upload session and returns its URL. */
    suspend fun startUpload(meta: VideoMeta, size: Long, mimeType: String): String {
        val parts = buildList {
            add("snippet"); add("status")
            if (meta.recordingDate != null) add("recordingDetails")
        }
        val json = JSONObject().apply {
            put("snippet", JSONObject().apply {
                put("title", meta.title)
                put("description", meta.description)
                put("categoryId", "22") // People & Blogs
            })
            put("status", JSONObject().apply {
                put("privacyStatus", meta.privacy)
                put("selfDeclaredMadeForKids", false)
            })
            meta.recordingDate?.let { put("recordingDetails", JSONObject().put("recordingDate", it)) }
        }
        val resp = authed { token ->
            Request.Builder()
                .url("$UPLOAD_API/videos?uploadType=resumable&notifySubscribers=false&part=${parts.joinToString(",")}")
                .header("Authorization", "Bearer $token")
                .header("X-Upload-Content-Length", size.toString())
                .header("X-Upload-Content-Type", mimeType)
                .post(json.toString().toRequestBody(JSON))
                .build()
        }
        resp.use {
            val body = it.body.string().orEmpty()
            if (!it.isSuccessful) throw errorFrom(it.code, body)
            return it.header("Location") ?: throw IOException("Upload session has no Location header")
        }
    }

    /** Asks the server how much of the file it already has. */
    suspend fun queryProgress(sessionUri: String, size: Long): SessionState {
        val resp = authed { token ->
            Request.Builder().url(sessionUri)
                .header("Authorization", "Bearer $token")
                .header("Content-Range", "bytes */$size")
                .put(ByteArray(0).toRequestBody(null))
                .build()
        }
        return resp.use { sessionState(it) }
    }

    /** Sends bytes [offset, offset+length) of the file. */
    suspend fun uploadChunk(
        sessionUri: String,
        fileUri: Uri,
        offset: Long,
        length: Long,
        totalSize: Long,
        mimeType: String,
        onBytesSent: (Long) -> Unit,
    ): SessionState {
        val resp = authed { token ->
            Request.Builder().url(sessionUri)
                .header("Authorization", "Bearer $token")
                .header("Content-Range", "bytes $offset-${offset + length - 1}/$totalSize")
                .put(FileRangeBody(resolver, fileUri, offset, length, mimeType, onBytesSent))
                .build()
        }
        return resp.use { sessionState(it) }
    }

    private fun sessionState(resp: Response): SessionState {
        val body = resp.body.string().orEmpty()
        return when (resp.code) {
            200, 201 -> SessionState.Complete(JSONObject(body).getString("id"))
            308 -> {
                // "Range: bytes=0-12345" -> next offset 12346; no Range header means nothing stored yet.
                val last = resp.header("Range")?.substringAfterLast('-')?.toLongOrNull()
                SessionState.Incomplete(if (last == null) 0 else last + 1)
            }
            404, 410 -> SessionState.Expired
            else -> throw errorFrom(resp.code, body)
        }
    }

    /** Runs a request, refreshing the access token once on 401. */
    private suspend fun authed(build: (String) -> Request): Response {
        val first = http.newCall(build(oauth.accessToken())).await()
        if (first.code != 401) return first
        first.close()
        val retry = http.newCall(build(oauth.accessToken(forceRefresh = true))).await()
        if (retry.code == 401) {
            retry.close()
            throw AccountActionRequiredException("YouTube rejected your sign-in. Sign in again.")
        }
        return retry
    }

    private fun errorFrom(code: Int, body: String): Exception {
        val err = runCatching { JSONObject(body).getJSONObject("error") }.getOrNull()
        val reason = runCatching { err!!.getJSONArray("errors").getJSONObject(0).getString("reason") }.getOrNull()
        val message = err?.optString("message")?.takeIf { it.isNotBlank() } ?: "HTTP $code"
        return when {
            reason == "quotaExceeded" || reason == "dailyLimitExceeded" -> QuotaExceededException(reason)
            reason == "uploadLimitExceeded" -> QuotaExceededException(reason)
            reason == "rateLimitExceeded" || reason == "userRateLimitExceeded" -> IOException("Rate limited: $message")
            reason == "youtubeSignupRequired" -> AccountActionRequiredException(
                "Your Google account has no YouTube channel yet. Create one at youtube.com, then tap Retry."
            )
            reason == "accessNotConfigured" || message.contains("has not been used in project") ->
                AccountActionRequiredException("YouTube Data API v3 isn't enabled in your Google Cloud project. Enable it, then tap Retry.")
            reason == "insufficientPermissions" || reason == "forbidden" && code == 403 ->
                AccountActionRequiredException("TubeDrive is missing YouTube permission. Sign in again and allow all requested access.")
            code == 429 || code >= 500 -> IOException("YouTube server error $code: $message")
            else -> PermanentUploadException("$message${reason?.let { " ($it)" } ?: ""}")
        }
    }

    /** Streams a byte range of a content:// file. Re-opens the file on each write so OkHttp retries work. */
    private class FileRangeBody(
        private val resolver: ContentResolver,
        private val uri: Uri,
        private val offset: Long,
        private val length: Long,
        mimeType: String,
        private val onBytesSent: (Long) -> Unit,
    ) : RequestBody() {
        private val type = mimeType.toMediaTypeOrNull()

        override fun contentType() = type
        override fun contentLength() = length

        override fun writeTo(sink: BufferedSink) {
            val pfd = resolver.openFileDescriptor(uri, "r") ?: throw FileNotFoundException(uri.toString())
            // AutoCloseInputStream owns the descriptor and closes it with the stream.
            ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
                input.channel.position(offset)
                val buf = ByteArray(64 * 1024)
                var remaining = length
                while (remaining > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                    if (n < 0) throw IOException("File ended early (was it edited?)")
                    sink.write(buf, 0, n)
                    remaining -= n
                    onBytesSent(n.toLong())
                }
            }
        }
    }

    private companion object {
        const val API = "https://www.googleapis.com/youtube/v3"
        const val UPLOAD_API = "https://www.googleapis.com/upload/youtube/v3"
        val JSON = "application/json; charset=UTF-8".toMediaType()
        /** Matches the line Uploader writes into every description. */
        val ORIGINAL_FILE = Regex("""(?m)^Original file: (.+)$""")
    }
}
