package com.tubedrive.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tubedrive.data.db.Status
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.data.db.VideoFilter
import com.tubedrive.data.settings.AppSettings
import com.tubedrive.ui.MainViewModel
import com.tubedrive.ui.OutlineButton
import com.tubedrive.ui.TdType
import com.tubedrive.ui.formatBytes
import com.tubedrive.ui.plural
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TdIcons

/** All videos in one group (Queued / Backed up / Failed), opened from the Home stats. */
@Composable
fun VideoListScreen(vm: MainViewModel, s: AppSettings, filter: VideoFilter, onBack: () -> Unit) {
    val c = Td.c
    val flow = remember(filter) { vm.videos(filter) }
    val videos by flow.collectAsStateWithLifecycle(initialValue = null as List<VideoEntity>?)
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val waitingLabel = if (s.wifiOnly) "Waiting for Wi-Fi" else "Queued"

    Column(
        Modifier
            .fillMaxSize()
            .background(c.bg)
    ) {
        Row(
            Modifier
                .statusBarsPadding()
                .fillMaxWidth()
                .height(64.dp)
                .padding(start = 4.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(TdIcons.Back, contentDescription = "Back", tint = c.on)
            }
            Column(Modifier.padding(start = 4.dp)) {
                Text(filter.title, style = TdType.title, color = c.on)
                videos?.let { list ->
                    Text(
                        "${plural(list.size, "video")} · ${formatBytes(list.sumOf { it.sizeBytes })}",
                        style = TdType.caption, color = c.onv,
                    )
                }
            }
        }

        val list = videos ?: return@Column
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp + navBottom),
        ) {
            if (filter == VideoFilter.FAILED && list.any { it.status == Status.FAILED }) {
                item(key = "retryAll") {
                    OutlineButton(
                        "Retry failed uploads", onClick = { vm.retryFailed() }, icon = TdIcons.Retry,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    )
                }
            }
            if (list.isEmpty()) {
                item(key = "empty") {
                    Text(
                        when (filter) {
                            VideoFilter.QUEUED -> "Nothing waiting to upload."
                            VideoFilter.DONE -> "No videos backed up yet."
                            VideoFilter.FAILED -> "No failed uploads."
                        },
                        style = TdType.body, color = c.onv, textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 56.dp),
                    )
                }
            }
            items(list, key = { it.mediaId }) { v ->
                VideoRow(v, vm, waitingLabel, Modifier.animateItem())
            }
        }
    }
}
