package com.tubedrive.ui

import android.util.Log
import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.tubedrive.AppGraph
import com.tubedrive.data.auth.ClientConfigParser
import com.tubedrive.data.auth.OAuthManager
import com.tubedrive.data.auth.SignInKeepAliveService
import com.tubedrive.data.db.Status
import com.tubedrive.data.db.StatusCount
import com.tubedrive.data.db.VideoEntity
import com.tubedrive.data.db.VideoFilter
import com.tubedrive.data.media.MediaAccess
import com.tubedrive.data.media.MediaScanner
import com.tubedrive.data.settings.AppSettings
import com.tubedrive.work.WorkScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SetupStep { WELCOME, PROJECT, API, AUTH_PLATFORM, CLIENT, CREDENTIALS, SIGN_IN, PREFERENCES }

data class AccountUi(
    val hasClient: Boolean = false,
    val signedIn: Boolean = false,
    val clientId: String? = null,
    val channelTitle: String? = null,
)

sealed interface SignInState {
    data object Idle : SignInState
    data object Waiting : SignInState
    data class Error(val message: String) : SignInState
    data object Done : SignInState
}

sealed interface ChannelState {
    data object Unknown : ChannelState
    data object Checking : ChannelState
    data class Found(val title: String) : ChannelState
    data object Missing : ChannelState
    data class Error(val message: String) : ChannelState
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val g = AppGraph.get(app)
    private val ctx: Application get() = getApplication()

    val settings: StateFlow<AppSettings?> =
        g.settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val account: StateFlow<AccountUi> = g.credentials.version
        .map {
            AccountUi(
                hasClient = g.credentials.hasClient,
                signedIn = g.credentials.isSignedIn,
                clientId = g.credentials.clientId,
                channelTitle = g.credentials.channelTitle,
            )
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, AccountUi())

    val videos: StateFlow<List<VideoEntity>> =
        g.dao.observeList(300).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val counts: StateFlow<Map<String, Int>> = g.dao.observeCounts()
        .map { list: List<StatusCount> -> list.associate { it.status to it.count } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val uploadedToday: StateFlow<Int> = g.dao.observeDoneSince(WorkScheduler.quotaDayStart())
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val uploadWork: StateFlow<WorkInfo.State?> = WorkManager.getInstance(app)
        .getWorkInfosForUniqueWorkFlow(WorkScheduler.UPLOAD)
        .map { infos -> (infos.firstOrNull { !it.state.isFinished } ?: infos.firstOrNull())?.state }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _step = MutableStateFlow(initialStep())
    val step: StateFlow<SetupStep> = _step.asStateFlow()

    private val _signIn = MutableStateFlow<SignInState>(SignInState.Idle)
    val signIn: StateFlow<SignInState> = _signIn.asStateFlow()

    private val _channel = MutableStateFlow<ChannelState>(
        g.credentials.channelTitle?.let { ChannelState.Found(it) } ?: ChannelState.Unknown
    )
    val channel: StateFlow<ChannelState> = _channel.asStateFlow()

    private val _mediaAccess = MutableStateFlow(g.scanner.access())
    val mediaAccess: StateFlow<MediaAccess> = _mediaAccess.asStateFlow()

    private val _folders = MutableStateFlow<List<MediaScanner.Folder>>(emptyList())
    val folders: StateFlow<List<MediaScanner.Folder>> = _folders.asStateFlow()

    private var signInJob: Job? = null
    private var pendingAuth: OAuthManager.PendingAuth? = null

    private fun initialStep(): SetupStep = when {
        g.credentials.isSignedIn -> SetupStep.SIGN_IN
        g.credentials.hasClient -> SetupStep.SIGN_IN
        else -> SetupStep.WELCOME
    }

    fun onResume() {
        refreshPermissions()
        refreshChannelIndex(force = false)
    }

    /**
     * Learns which videos are already on the channel and marks them backed up. Runs on app open too, not only
     * before uploads, so the list is right even while uploads are paused by a daily limit.
     */
    private fun refreshChannelIndex(force: Boolean) {
        if (!g.credentials.isSignedIn) return
        viewModelScope.launch {
            runCatching { g.channelIndex.refresh(force) }
                .onFailure { Log.w("UploadWorker", "Couldn't read the channel's videos", it) }
        }
    }

    fun refreshPermissions() {
        val before = _mediaAccess.value
        _mediaAccess.value = g.scanner.access()
        if (_mediaAccess.value != MediaAccess.NONE && (before == MediaAccess.NONE || _folders.value.isEmpty())) {
            loadFolders()
        }
    }

    fun loadFolders() = viewModelScope.launch {
        _folders.value = g.scanner.listFolders()
    }

    private val _existing = MutableStateFlow<MediaScanner.Summary?>(null)
    /** Videos already on the phone (for the "Also back up existing videos" hint). */
    val existing: StateFlow<MediaScanner.Summary?> = _existing.asStateFlow()

    fun loadExisting(folderIds: Set<String>, beforeSec: Long?) = viewModelScope.launch {
        _existing.value = g.scanner.summary(folderIds, beforeSec)
    }

    // ---------- Setup wizard ----------

    fun goTo(step: SetupStep) {
        _step.value = step
    }

    fun next() {
        val all = SetupStep.entries
        _step.value = all[(all.indexOf(_step.value) + 1).coerceAtMost(all.lastIndex)]
    }

    fun back() {
        val all = SetupStep.entries
        _step.value = all[(all.indexOf(_step.value) - 1).coerceAtLeast(0)]
    }

    /** @return error message, or null when saved. */
    fun saveClient(clientId: String, clientSecret: String): String? =
        ClientConfigParser.validate(clientId, clientSecret).fold(
            onSuccess = { g.credentials.saveClient(it.clientId, it.clientSecret); null },
            onFailure = { it.message },
        )

    /** Reads a downloaded client_secret_*.json. Returns the parsed values or an error message. */
    suspend fun readClientJson(uri: Uri): Result<ClientConfigParser.ClientConfig> = withContext(Dispatchers.IO) {
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                ?: error("Couldn't open the file")
        }.mapCatching { ClientConfigParser.parseJson(it).getOrThrow() }
    }

    /** Starts the sign-in; returns the URL to open in a Custom Tab (or null on immediate failure). */
    fun beginSignIn(): Uri? {
        signInJob?.cancel()
        val pending = try {
            g.oauth.begin()
        } catch (e: Exception) {
            _signIn.value = SignInState.Error(e.message ?: "Couldn't start sign-in")
            return null
        }
        _signIn.value = SignInState.Waiting
        pendingAuth = pending
        SignInKeepAliveService.start(ctx)
        signInJob = viewModelScope.launch {
            try {
                try {
                    g.oauth.complete(pending)
                } finally {
                    // A newer attempt may already have replaced this one; leave its service running.
                    if (pendingAuth === pending) {
                        pendingAuth = null
                        SignInKeepAliveService.stop(ctx)
                    }
                }
                _signIn.value = SignInState.Done
                checkChannelNow()
                refreshChannelIndex(force = true)
                g.settings.setAccountIssue(null)
                resync(replaceUpload = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _signIn.value = SignInState.Error(e.message ?: "Sign-in failed")
            }
        }
        return pending.authUrl
    }

    /**
     * Fallback when the browser couldn't reach the app at 127.0.0.1: finish sign-in from the address it shows.
     * @return error message, or null when accepted.
     */
    fun submitRedirectUrl(url: String): String? {
        val pending = pendingAuth ?: return "Tap “Sign in with Google” first."
        return if (pending.submitRedirectUrl(url)) null
        else "That isn’t the right address. Copy the one that starts with http://127.0.0.1 and contains “code=”."
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        _signIn.value = SignInState.Idle
    }

    fun checkChannel() = viewModelScope.launch { checkChannelNow() }

    private suspend fun checkChannelNow() {
        _channel.value = ChannelState.Checking
        _channel.value = try {
            val ch = g.youtube.myChannel()
            if (ch == null) {
                ChannelState.Missing
            } else {
                g.credentials.channelId = ch.id
                g.credentials.channelTitle = ch.title
                ChannelState.Found(ch.title)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ChannelState.Error(e.message ?: "Couldn't reach YouTube")
        }
    }

    fun finishSetup(
        includeExisting: Boolean,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        folderIds: Set<String>,
        privacy: String,
    ) = viewModelScope.launch {
        g.settings.completeSetup(includeExisting, wifiOnly, chargingOnly, folderIds, privacy)
        resync(replaceUpload = true)
    }

    // ---------- Home / settings ----------

    fun uploadNow() = viewModelScope.launch {
        g.settings.setAccountIssue(null)
        resync(replaceUpload = uploadWork.value != WorkInfo.State.RUNNING)
    }

    fun setPaused(paused: Boolean) = viewModelScope.launch {
        g.settings.setPaused(paused)
        resync(replaceUpload = false)
    }

    fun retryFailed() = viewModelScope.launch {
        g.dao.retryAllFailed()
        resync(replaceUpload = false)
    }

    fun retry(id: Long) = viewModelScope.launch {
        g.dao.retry(id)
        resync(replaceUpload = false)
    }

    /** One Home list (Queued / Backed up / Failed). */
    fun videos(filter: VideoFilter): Flow<List<VideoEntity>> = g.dao.observeByStatus(filter.statuses)

    /** Holds one video. If it's uploading, the worker stops it and moves on; progress is kept. */
    fun pause(id: Long) = viewModelScope.launch { g.dao.pause(id) }

    fun resume(id: Long) = viewModelScope.launch {
        g.dao.resume(id)
        resync(replaceUpload = false)
    }

    private val _preview = MutableStateFlow<VideoEntity?>(null)
    /** The video shown full screen (tapped thumbnail), or null. */
    val preview: StateFlow<VideoEntity?> = _preview.asStateFlow()

    fun preview(v: VideoEntity?) {
        _preview.value = v
    }

    private val _removed = MutableStateFlow<VideoEntity?>(null)
    /** The video just removed, for the "Undo" bar. */
    val removed: StateFlow<VideoEntity?> = _removed.asStateFlow()
    private var removedTimer: Job? = null

    /** Removes a video from TubeDrive (stops it if it's uploading). It won't be queued again by scans. */
    fun remove(v: VideoEntity) = viewModelScope.launch {
        g.dao.remove(v.mediaId, System.currentTimeMillis())
        _removed.value = v
        removedTimer?.cancel()
        removedTimer = viewModelScope.launch {
            delay(6000)
            _removed.value = null
        }
    }

    fun undoRemove() = viewModelScope.launch {
        val v = _removed.value ?: return@launch
        removedTimer?.cancel()
        _removed.value = null
        // An upload that was running goes back to the queue and resumes from its last chunk.
        val status = if (v.status == Status.UPLOADING) Status.PENDING else v.status
        g.dao.unremove(v.mediaId, status, v.completedAt)
        resync(replaceUpload = false)
    }

    fun dismissRemoved() {
        removedTimer?.cancel()
        _removed.value = null
    }

    fun setWifiOnly(v: Boolean) = viewModelScope.launch { g.settings.setWifiOnly(v); resync(true) }
    fun setChargingOnly(v: Boolean) = viewModelScope.launch { g.settings.setChargingOnly(v); resync(true) }
    fun setIncludeExisting(v: Boolean) = viewModelScope.launch { g.settings.setIncludeExisting(v); resync(false) }
    fun setFolders(ids: Set<String>) = viewModelScope.launch { g.settings.setFolders(ids); resync(false) }
    fun setPrivacy(v: String) = viewModelScope.launch { g.settings.setPrivacy(v) }

    /** Signs out, forgets the OAuth client and returns to the setup wizard. Upload history is kept. */
    fun signOutAndReset() = viewModelScope.launch {
        signInJob?.cancel()
        runCatching { g.oauth.signOut() }
        g.credentials.clearAll()
        g.settings.reset()
        WorkScheduler.sync(ctx, AppSettings())
        _signIn.value = SignInState.Idle
        _channel.value = ChannelState.Unknown
        _step.value = SetupStep.WELCOME
    }

    /** Apply settings to WorkManager: (un)schedule scans, and queue an upload run if needed. */
    private suspend fun resync(replaceUpload: Boolean) {
        val s = g.settings.current()
        WorkScheduler.sync(ctx, s)
        if (!s.backupActive) return
        runCatching { g.scanner.scan() }
        if (g.dao.pendingCount() > 0) WorkScheduler.enqueueUpload(ctx, s, replace = replaceUpload)
    }
}
