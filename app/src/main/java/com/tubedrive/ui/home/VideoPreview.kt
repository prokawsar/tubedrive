package com.tubedrive.ui.home

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.ui.TdType
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TdIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * Small video thumbnails for the lists, made with Android's own APIs (no image library).
 * Kept in a small in-memory cache; failures (deleted files, no access) aren't retried until the app restarts.
 */
object Thumbnails {
    private const val SIZE_PX = 192
    private val cache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val failed: MutableSet<String> = Collections.synchronizedSet(HashSet())
    /** Decoding frames is heavy: at most two at a time while scrolling. */
    private val gate = Semaphore(2)

    fun cached(uri: String): Bitmap? = cache.get(uri)

    suspend fun load(ctx: Context, uri: String): Bitmap? {
        cache.get(uri)?.let { return it }
        if (uri in failed) return null
        return gate.withPermit {
            withContext(Dispatchers.IO) {
                cache.get(uri) ?: runCatching { decode(ctx, Uri.parse(uri)) }.getOrNull()
                    ?.let(::shrink)
                    ?.also { cache.put(uri, it) }
                    ?: run { failed += uri; null }
            }
        }
    }

    private fun decode(ctx: Context, uri: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= 29) {
            val size = Size(SIZE_PX, SIZE_PX)
            return if (uri.scheme == "file") {
                ThumbnailUtils.createVideoThumbnail(File(uri.path ?: return null), size, null)
            } else {
                ctx.contentResolver.loadThumbnail(uri, size, null)
            }
        }
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            r.frameAtTime
        } finally {
            r.release()
        }
    }

    /** Thumbnails can come back larger than asked for; keep the cache small. */
    private fun shrink(b: Bitmap): Bitmap {
        val longest = maxOf(b.width, b.height)
        if (longest <= SIZE_PX * 3 / 2) return b
        val scale = SIZE_PX.toFloat() / longest
        val small = Bitmap.createScaledBitmap(b, (b.width * scale).toInt().coerceAtLeast(1), (b.height * scale).toInt().coerceAtLeast(1), true)
        if (small !== b) b.recycle()
        return small
    }
}

/** The 56 dp tile at the start of a video row: thumbnail (or an icon), tap to preview. */
@Composable
fun VideoThumb(v: VideoEntity, onClick: () -> Unit) {
    val c = Td.c
    val ctx = LocalContext.current.applicationContext
    val bitmap by produceState(Thumbnails.cached(v.contentUri), v.contentUri) {
        if (value == null) value = Thumbnails.load(ctx, v.contentUri)
    }
    Box(
        Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(c.s3)
            .clickable(onClickLabel = "Preview", role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val b = bitmap
        if (b != null) {
            Image(
                remember(b) { b.asImageBitmap() }, contentDescription = "Preview ${v.displayName}",
                contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize(),
            )
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(TdIcons.Play, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
            if (v.manual) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(3.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(TdIcons.Share, contentDescription = "Shared to TubeDrive", tint = Color.White, modifier = Modifier.size(11.dp))
                }
            }
        } else {
            Icon(
                if (v.manual) TdIcons.Share else TdIcons.Video,
                contentDescription = "Preview ${v.displayName}",
                tint = c.onv, modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** Full-screen preview with Android's built-in player (tap the video for play/pause and seeking). */
@Composable
fun VideoPreviewDialog(v: VideoEntity, onDismiss: () -> Unit) {
    var failed by remember(v.contentUri) { mutableStateOf(false) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (failed) {
                Text(
                    "This video can’t be played. It may have been deleted or moved.",
                    style = TdType.body, color = Color.White, textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                )
            } else {
                AndroidView(
                    factory = { context ->
                        FrameLayout(context).apply {
                            val video = VideoView(context)
                            addView(
                                video,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
                                ),
                            )
                            video.setMediaController(MediaController(context))
                            video.setOnPreparedListener { video.start() }
                            video.setOnErrorListener { _, _, _ -> failed = true; true }
                            video.setVideoURI(Uri.parse(v.contentUri))
                        }
                    },
                    onRelease = { (it.getChildAt(0) as? VideoView)?.stopPlayback() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.4f))
                    .padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    v.displayName, style = TdType.body, color = Color.White, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(TdIcons.Close, contentDescription = "Close preview", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}
