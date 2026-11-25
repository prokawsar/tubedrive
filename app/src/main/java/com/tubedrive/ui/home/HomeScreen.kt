package com.tubedrive.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import com.tubedrive.data.db.Status
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.data.db.VideoFilter
import com.tubedrive.data.settings.AppSettings
import com.tubedrive.ui.Bar
import com.tubedrive.ui.FilledButton
import com.tubedrive.ui.MainViewModel
import com.tubedrive.ui.OutlineButton
import com.tubedrive.ui.PlainButton
import com.tubedrive.ui.SignInState
import com.tubedrive.ui.TdType
import com.tubedrive.ui.formatBytes
import com.tubedrive.ui.openUrl
import com.tubedrive.ui.plural
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TdIcons
import com.tubedrive.work.limitMessage
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tubedrive.work.LIMIT_TITLE
import com.tubedrive.work.limitDetails
import java.text.SimpleDateFormat
import java.util.Locale

private enum class HomeStatus { CaughtUp, Uploading, Queued, Paused, Limit, Action }

@Composable
fun HomeScreen(vm: MainViewModel, s: AppSettings, onOpenSettings: () -> Unit, onOpenList: (VideoFilter) -> Unit) {
    val c = Td.c
    val account by vm.account.collectAsStateWithLifecycle()
    val videos by vm.videos.collectAsStateWithLifecycle()
    val counts by vm.counts.collectAsStateWithLifecycle()
    val today by vm.uploadedToday.collectAsStateWithLifecycle()
    val work by vm.uploadWork.collectAsStateWithLifecycle()
    val signIn by vm.signIn.collectAsStateWithLifecycle()

    val queued = (counts[Status.PENDING] ?: 0) + (counts[Status.UPLOADING] ?: 0)
    val held = counts[Status.PAUSED] ?: 0
    val failedOnly = counts[Status.FAILED] ?: 0
    val failed = failedOnly + (counts[Status.SKIPPED] ?: 0)
    val current = videos.firstOrNull { it.status == Status.UPLOADING }
    val status = when {
        s.accountIssue != null -> HomeStatus.Action
        s.paused -> HomeStatus.Paused
        s.limitPausedUntil > System.currentTimeMillis() -> HomeStatus.Limit
        queued > 0 && (work == WorkInfo.State.RUNNING || current != null) -> HomeStatus.Uploading
        queued > 0 -> HomeStatus.Queued
        else -> HomeStatus.CaughtUp
    }
    val waitingFor = when {
        s.wifiOnly && s.chargingOnly -> "Wi-Fi and charging"
        s.wifiOnly -> "Wi-Fi"
        s.chargingOnly -> "charging"
        else -> "a connection"
    }
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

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
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("TubeDrive", style = TdType.title, color = c.on)
                account.channelTitle?.let { Text(it, style = TdType.caption, color = c.onv) }
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                Icon(TdIcons.Settings, contentDescription = "Settings", tint = c.onv)
            }
        }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp + navBottom),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "status") {
                StatusCard(vm, status, s, queued, waitingFor, current, signIn)
            }
            item(key = "buttons") {
                AnimatedVisibility(
                    status != HomeStatus.Paused && status != HomeStatus.Action,
                    enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically(),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledButton(
                            "Upload now",
                            onClick = { vm.uploadNow() },
                            enabled = status != HomeStatus.CaughtUp && status != HomeStatus.Limit && work != WorkInfo.State.RUNNING,
                            modifier = Modifier.weight(1f),
                        )
                        OutlineButton("Pause", onClick = { vm.setPaused(true) }, modifier = Modifier.weight(1f))
                    }
                }
            }
            item(key = "stats") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("${queued + held}", null, "Queued", c.on, Modifier.weight(1f)) { onOpenList(VideoFilter.QUEUED) }
                    Stat("${counts[Status.DONE] ?: 0}", null, "Backed up", c.on, Modifier.weight(1f)) { onOpenList(VideoFilter.DONE) }
                    Stat("$today", " / ~100", "Today", c.on, Modifier.weight(1f))
                    Stat("$failed", null, "Failed", if (failed > 0) c.er else c.on, Modifier.weight(1f)) { onOpenList(VideoFilter.FAILED) }
                }
            }
            if (failedOnly > 0 && status != HomeStatus.Action) {
                item(key = "retryAll") {
                    OutlineButton(
                        "Retry failed uploads", onClick = { vm.retryFailed() },
                        icon = TdIcons.Retry, modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                    )
                }
            }
            item(key = "videosTitle") {
                Text("Videos", style = TdType.bodyMedium, color = c.on, modifier = Modifier.padding(top = 8.dp))
            }
            if (videos.isEmpty()) {
                item(key = "empty") { EmptyState() }
            }
            items(videos, key = { it.mediaId }) { v ->
                VideoRow(
                    v, vm,
                    waitingLabel = if (status == HomeStatus.Queued && s.wifiOnly) "Waiting for Wi-Fi" else "Queued",
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun StatusCard(
    vm: MainViewModel,
    status: HomeStatus,
    s: AppSettings,
    queued: Int,
    waitingFor: String,
    current: VideoEntity?,
    signIn: SignInState,
) {
    val c = Td.c
    val ctx = LocalContext.current
    data class Look(val bg: Color, val fg: Color, val iconBg: Color, val iconFg: Color, val icon: ImageVector)

    val neutral = Look(c.s3, c.on, c.p, c.onp, TdIcons.Upload)
    val look = when (status) {
        HomeStatus.CaughtUp -> Look(c.okc, c.onokc, c.ok, c.onok, TdIcons.Check)
        HomeStatus.Uploading -> neutral
        HomeStatus.Queued -> neutral.copy(icon = TdIcons.Wifi)
        HomeStatus.Paused -> Look(c.wnc, c.onwnc, c.wn, c.wnc, TdIcons.Pause)
        HomeStatus.Limit -> Look(c.wnc, c.onwnc, c.wn, c.wnc, TdIcons.Clock)
        HomeStatus.Action -> Look(c.erc, c.onerc, c.er, c.oner, TdIcons.AlertCircle)
    }
    val (title, message) = when (status) {
        HomeStatus.CaughtUp -> "All caught up" to "New videos upload automatically."
        HomeStatus.Uploading -> "Uploading" to "${plural(queued, "video")} left."
        HomeStatus.Queued -> "Queued" to "${plural(queued, "video")} waiting for $waitingFor."
        HomeStatus.Paused -> "Paused" to "Automatic uploads are paused."
        HomeStatus.Limit -> LIMIT_TITLE to limitMessage(s.limitPausedUntil)
        HomeStatus.Action -> "Action needed" to (s.accountIssue ?: "Open settings to fix your account.")
    }
    val anim = tween<Color>(400)
    val bg by animateColorAsState(look.bg, anim, label = "statusBg")
    val fg by animateColorAsState(look.fg, anim, label = "statusFg")
    val iconBg by animateColorAsState(look.iconBg, anim, label = "statusIconBg")
    val iconFg by animateColorAsState(look.iconFg, anim, label = "statusIconFg")

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(bg)
            .animateContentSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(look.icon, label = "statusIcon") { icon ->
                    Icon(icon, contentDescription = null, tint = iconFg, modifier = Modifier.size(26.dp))
                }
            }
            Column(Modifier.padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (status == HomeStatus.Limit) {
                    var showInfo by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, style = TdType.title, color = fg, modifier = Modifier.weight(1f, fill = false))
                        IconButton(onClick = { showInfo = !showInfo }, modifier = Modifier.size(32.dp)) {
                            Icon(
                                TdIcons.Info, contentDescription = if (showInfo) "Hide details" else "Why?",
                                tint = fg, modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Text(message, style = TdType.small, color = fg)
                    if (showInfo) Text(limitDetails(s.limitReason), style = TdType.caption, color = fg)
                } else {
                    Text(title, style = TdType.title, color = fg)
                    Text(message, style = TdType.small, color = fg)
                }
            }
        }

        if (status == HomeStatus.Uploading && current != null) {
            val pct = current.percent()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Bar(pct / 100f)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${current.displayName} · $pct% of ${formatBytes(current.sizeBytes)}",
                        style = TdType.caption, color = c.onv, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    RowIcon(TdIcons.Pause, "Pause this video", tint = fg) { vm.pause(current.mediaId) }
                    RowIcon(TdIcons.Close, "Remove this video", tint = fg) { vm.remove(current) }
                }
            }
        }
        if (status == HomeStatus.Paused) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                FilledButton("Resume", onClick = { vm.setPaused(false) })
            }
        }
        if (status == HomeStatus.Action) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                PlainButton("Retry", onClick = { vm.uploadNow() }, color = c.onerc)
                FilledButton("Sign in again", onClick = { vm.beginSignIn()?.let { ctx.openUrl(it.toString()) } })
            }
            when (signIn) {
                SignInState.Waiting -> Text("Finish signing in in the browser…", style = TdType.caption, color = fg)
                is SignInState.Error -> Text(signIn.message, style = TdType.caption, color = fg)
                else -> Unit
            }
        }
    }
}

@Composable
private fun Stat(
    value: String,
    suffix: String?,
    label: String,
    valueColor: Color,
    modifier: Modifier,
    onClick: (() -> Unit)? = null,
) {
    val c = Td.c
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(c.s2)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Show $label videos", onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            buildAnnotatedString {
                append(value)
                if (suffix != null) {
                    withStyle(SpanStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, color = c.onv)) { append(suffix) }
                }
            },
            fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Medium, color = valueColor,
            maxLines = 1, overflow = TextOverflow.Clip,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, style = TdType.caption, color = c.onv, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (onClick != null) {
                Icon(TdIcons.ChevronRight, contentDescription = null, tint = c.onv, modifier = Modifier.size(14.dp))
            }
        }
    }
}

@Composable
private fun EmptyState() {
    val c = Td.c
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(c.s3),
            contentAlignment = Alignment.Center,
        ) { Icon(TdIcons.Video, contentDescription = null, tint = c.onv, modifier = Modifier.size(32.dp)) }
        Text("New videos you record will appear here.", style = TdType.body, color = c.onv, textAlign = TextAlign.Center)
    }
}
