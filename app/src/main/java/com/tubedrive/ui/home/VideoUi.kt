package com.tubedrive.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.tubedrive.data.db.Status
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.ui.Bar
import com.tubedrive.ui.MainViewModel
import com.tubedrive.ui.PlainButton
import com.tubedrive.ui.TdType
import com.tubedrive.ui.formatBytes
import com.tubedrive.ui.openUrl
import com.tubedrive.ui.theme.DarkTd
import com.tubedrive.ui.theme.LightTd
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TdIcons
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val rowDate = SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault())

fun VideoEntity.percent(): Int = if (sizeBytes > 0) (bytesUploaded * 100 / sizeBytes).toInt().coerceIn(0, 100) else 0

/**
 * One video with its actions:
 * uploading / queued → Pause + Remove · paused → Resume + Remove · failed → Retry + Remove · backed up → Open.
 */
@Composable
fun VideoRow(v: VideoEntity, vm: MainViewModel, waitingLabel: String, modifier: Modifier = Modifier) {
    val c = Td.c
    val ctx = LocalContext.current
    val pct = v.percent()
    val started = v.bytesUploaded > 0

    data class Look(val text: String, val color: Color?, val showError: Boolean)
    val look = when (v.status) {
        Status.UPLOADING -> Look("Uploading $pct%", c.p, false)
        Status.PENDING -> Look(if (started) "$waitingLabel · $pct% sent" else waitingLabel, null, false)
        Status.PAUSED -> Look(if (started) "Paused at $pct%" else "Paused", c.wn, false)
        Status.DONE -> Look(if (v.duplicateOf != null) "Already uploaded" else "Backed up", c.ok, false)
        Status.FAILED -> Look("Failed", c.er, true)
        Status.SKIPPED -> Look("Skipped", c.onv, true)
        else -> Look(v.status, null, false)
    }
    val showBar = v.status == Status.UPLOADING || (started && (v.status == Status.PENDING || v.status == Status.PAUSED))

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.s3),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (v.manual) TdIcons.Share else TdIcons.Video,
                    contentDescription = if (v.manual) "Shared to TubeDrive" else null,
                    tint = c.onv, modifier = Modifier.size(24.dp),
                )
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(v.displayName, style = TdType.body, color = c.on, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    buildAnnotatedString {
                        append("${formatBytes(v.sizeBytes)} · ${rowDate.format(Date(v.dateTakenMs))} · ")
                        withStyle(
                            SpanStyle(
                                color = look.color ?: c.onv,
                                fontWeight = if (look.color != null) FontWeight.Medium else FontWeight.Normal,
                            )
                        ) { append(look.text) }
                    },
                    style = TdType.small, color = c.onv,
                )
                if (v.status == Status.DONE && v.duplicateOf != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(TdIcons.Info, contentDescription = null, tint = c.onv, modifier = Modifier.size(14.dp))
                        Text(
                            "A video with this name is already on YouTube, so it wasn’t uploaded again.",
                            style = TdType.caption, color = c.onv,
                        )
                    }
                }
                if (look.showError && v.lastError != null) {
                    Text(v.lastError, style = TdType.small, color = c.er, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (showBar) {
                    Bar(pct / 100f, Modifier.padding(top = 8.dp), color = if (v.status == Status.UPLOADING) c.p else c.ol)
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                when (v.status) {
                    Status.UPLOADING, Status.PENDING -> {
                        RowIcon(TdIcons.Pause, "Pause ${v.displayName}") { vm.pause(v.mediaId) }
                        RowIcon(TdIcons.Close, "Remove ${v.displayName}") { vm.remove(v) }
                    }
                    Status.PAUSED -> {
                        RowIcon(TdIcons.Play, "Resume ${v.displayName}", tint = c.p) { vm.resume(v.mediaId) }
                        RowIcon(TdIcons.Close, "Remove ${v.displayName}") { vm.remove(v) }
                    }
                    Status.FAILED, Status.SKIPPED -> {
                        PlainButton("Retry", onClick = { vm.retry(v.mediaId) })
                        RowIcon(TdIcons.Close, "Remove ${v.displayName}") { vm.remove(v) }
                    }
                    Status.DONE -> if (v.youtubeId != null) {
                        PlainButton("Open", onClick = { ctx.openUrl("https://studio.youtube.com/video/${v.youtubeId}/edit") })
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(c.olv)
        )
    }
}

@Composable
fun RowIcon(icon: ImageVector, description: String, tint: Color = Td.c.onv, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/** "Removed … · Undo" bar shown for a few seconds after a removal. */
@Composable
fun UndoBar(v: VideoEntity, onUndo: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val c = Td.c
    val inverseP = if (c.bg == DarkTd.bg) LightTd.p else DarkTd.p
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.on)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Removed ${v.displayName}",
            style = TdType.small, color = c.bg, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        PlainButton("Undo", onClick = onUndo, color = inverseP)
        IconButton(onClick = onDismiss, modifier = Modifier.size(44.dp)) {
            Icon(TdIcons.Close, contentDescription = "Dismiss", tint = c.bg, modifier = Modifier.size(18.dp))
        }
    }
}
