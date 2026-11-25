package com.tubedrive.ui.share

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tubedrive.AppGraph
import com.tubedrive.data.settings.AppSettings
import com.tubedrive.data.share.ShareImporter
import com.tubedrive.ui.Bar
import com.tubedrive.ui.FilledButton
import com.tubedrive.ui.MainActivity
import com.tubedrive.ui.OutlineButton
import com.tubedrive.ui.TdType
import com.tubedrive.ui.plural
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TdIcons
import com.tubedrive.ui.theme.TubeDriveTheme
import com.tubedrive.work.WorkScheduler
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Receives videos from a gallery's share button and adds them to the upload queue. */
class ShareActivity : ComponentActivity() {
    private val vm: ShareViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm.start(sharedUris(intent))
        setContent {
            TubeDriveTheme {
                ShareDialog(
                    vm,
                    onOpenApp = {
                        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        finish()
                    },
                    onClose = {
                        vm.cancel()
                        finish()
                    },
                )
            }
        }
    }

    private fun sharedUris(intent: Intent): List<Uri> {
        val out = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(out::add)
            Intent.ACTION_SEND_MULTIPLE ->
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(out::addAll)
        }
        intent.clipData?.let { clip ->
            for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(out::add)
        }
        return out.distinct()
    }
}

sealed interface ShareState {
    data class Working(val copyingName: String? = null, val copied: Long = 0, val total: Long = 0) : ShareState
    data object NeedsSetup : ShareState
    data class Finished(val report: ShareImporter.Report, val note: String?) : ShareState
}

class ShareViewModel(app: Application) : AndroidViewModel(app) {
    private val g = AppGraph.get(app)
    private val _state = MutableStateFlow<ShareState>(ShareState.Working())
    val state: StateFlow<ShareState> = _state.asStateFlow()
    private var job: Job? = null

    /** Runs once per share (survives rotation). */
    fun start(uris: List<Uri>) {
        if (job != null) return
        job = viewModelScope.launch {
            val s = g.settings.current()
            if (!s.setupComplete || !g.credentials.hasClient) {
                _state.value = ShareState.NeedsSetup
                return@launch
            }
            if (uris.isEmpty()) {
                _state.value = ShareState.Finished(ShareImporter.Report(failed = listOf("No video was shared.")), null)
                return@launch
            }
            var lastUpdate = 0L
            val report = g.shares.import(uris) { name, copied, total ->
                val now = System.currentTimeMillis()
                if (now - lastUpdate > 150 || copied == total) {
                    lastUpdate = now
                    _state.value = ShareState.Working(name, copied, total)
                }
            }
            if (report.added > 0 && s.backupActive) WorkScheduler.enqueueUpload(getApplication(), s)
            _state.value = ShareState.Finished(report, if (report.added > 0) noteFor(s) else null)
        }
    }

    fun cancel() {
        job?.cancel()
    }

    private fun noteFor(s: AppSettings): String {
        val privacy = if (s.privacy == AppSettings.PRIVACY_PRIVATE) "private" else "unlisted"
        return when {
            s.accountIssue != null -> "TubeDrive needs your attention before it can upload. Open it to fix this."
            s.paused -> "Uploads are paused. Resume them in TubeDrive."
            s.wifiOnly && s.chargingOnly -> "They’ll upload as $privacy videos on Wi-Fi while charging."
            s.wifiOnly -> "They’ll upload as $privacy videos on Wi-Fi."
            s.chargingOnly -> "They’ll upload as $privacy videos while charging."
            else -> "They’ll upload as $privacy videos shortly."
        }
    }
}

@Composable
private fun ShareDialog(vm: ShareViewModel, onOpenApp: () -> Unit, onClose: () -> Unit) {
    val c = Td.c
    val state by vm.state.collectAsStateWithLifecycle()
    val busy = state is ShareState.Working

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                enabled = !busy, onClick = onClose,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(c.s1)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (val st = state) {
                is ShareState.Working -> {
                    Header(TdIcons.Upload, c.p, c.onp, "Adding to TubeDrive…")
                    if (st.copyingName != null) {
                        val pct = if (st.total > 0) (st.copied * 100 / st.total).toInt().coerceIn(0, 100) else 0
                        Text(
                            "Preparing ${st.copyingName}${if (st.total > 0) " · $pct%" else ""}",
                            style = TdType.small, color = c.onv, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Bar(if (st.total > 0) pct / 100f else 0f)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        OutlineButton("Cancel", onClick = onClose)
                    }
                }
                ShareState.NeedsSetup -> {
                    Header(TdIcons.Info, c.wn, c.wnc, "Set up TubeDrive first")
                    Text(
                        "Connect TubeDrive to your YouTube channel, then share the video again.",
                        style = TdType.body, color = c.onv,
                    )
                    Buttons(onOpenApp, onClose, primary = "Open TubeDrive", secondary = "Close", primaryOpens = true)
                }
                is ShareState.Finished -> Finished(st, onOpenApp, onClose)
            }
        }
    }
}

@Composable
private fun Finished(st: ShareState.Finished, onOpenApp: () -> Unit, onClose: () -> Unit) {
    val c = Td.c
    val r = st.report
    val (icon, title) = when {
        r.added > 0 -> TdIcons.Check to "Added ${plural(r.added, "video")}"
        r.alreadyUploaded.isNotEmpty() && r.failed.isEmpty() && r.alreadyQueued == 0 ->
            TdIcons.Check to "Already uploaded"
        r.alreadyQueued > 0 && r.failed.isEmpty() -> TdIcons.Clock to "Already in the queue"
        else -> TdIcons.AlertCircle to "Couldn’t add the video"
    }
    val ok = r.failed.isEmpty() || r.added > 0
    Header(icon, if (ok) c.ok else c.er, if (ok) c.onok else c.oner, title)

    st.note?.let { Text(it, style = TdType.body, color = c.onv) }
    if (r.alreadyUploaded.isNotEmpty()) {
        InfoLine(
            TdIcons.Info, c.onv,
            "Already on YouTube, not uploaded again: ${r.alreadyUploaded.joinToString(", ")}",
        )
    }
    if (r.alreadyQueued > 0) {
        InfoLine(TdIcons.Clock, c.onv, "${plural(r.alreadyQueued, "video")} already waiting in the queue.")
    }
    r.failed.forEach { InfoLine(TdIcons.AlertCircle, c.er, it) }

    Buttons(onOpenApp, onClose, primary = "Done", secondary = "Open TubeDrive", primaryOpens = false)
}

@Composable
private fun Header(icon: ImageVector, bg: Color, fg: Color, title: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp)) }
        Text(title, style = TdType.title, color = Td.c.on)
    }
}

@Composable
private fun InfoLine(icon: ImageVector, tint: Color, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier
            .padding(top = 2.dp)
            .size(16.dp))
        Text(text, style = TdType.small, color = if (tint == Td.c.er) tint else Td.c.onv)
    }
}

@Composable
private fun Buttons(onOpenApp: () -> Unit, onClose: () -> Unit, primary: String, secondary: String, primaryOpens: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
        OutlineButton(secondary, onClick = if (primaryOpens) onClose else onOpenApp)
        FilledButton(primary, onClick = if (primaryOpens) onOpenApp else onClose)
    }
}
