package com.tubedrive.ui.setup

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tubedrive.data.media.MediaAccess
import com.tubedrive.data.settings.AppSettings
import com.tubedrive.ui.Banner
import com.tubedrive.ui.ChannelState
import com.tubedrive.ui.CheckRow
import com.tubedrive.ui.Divider
import com.tubedrive.ui.ExternalLinkButton
import com.tubedrive.ui.FilledButton
import com.tubedrive.ui.MainViewModel
import com.tubedrive.ui.NumberBadge
import com.tubedrive.ui.NumberedSteps
import com.tubedrive.ui.OutlineButton
import com.tubedrive.ui.PlainButton
import com.tubedrive.ui.RadioRow
import com.tubedrive.ui.SectionTitle
import com.tubedrive.ui.SetupStep
import com.tubedrive.ui.SignInState
import com.tubedrive.ui.StepHeader
import com.tubedrive.ui.SwitchRow
import com.tubedrive.ui.TdType
import com.tubedrive.ui.TonalButton
import com.tubedrive.ui.Tone
import com.tubedrive.ui.formatBytes
import com.tubedrive.ui.openUrl
import com.tubedrive.ui.outlinedCard
import com.tubedrive.ui.plural
import com.tubedrive.ui.rich
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TdIcons
import kotlinx.coroutines.launch

@Composable
fun SetupScreen(vm: MainViewModel) {
    val step by vm.step.collectAsStateWithLifecycle()
    val c = Td.c
    if (step != SetupStep.WELCOME) BackHandler { vm.back() }

    val fraction by animateFloatAsState(
        targetValue = (SetupStep.entries.indexOf(step) + 1f) / SetupStep.entries.size,
        animationSpec = tween(350),
        label = "progress",
    )

    Column(
        Modifier
            .fillMaxSize()
            .background(c.bg)
            .imePadding()
    ) {
        // Top progress: pc track, p fill with a rounded leading edge.
        Box(
            Modifier
                .statusBarsPadding()
                .fillMaxWidth()
                .height(4.dp)
                .background(c.pc)
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(4.dp)
                    .clip(RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp))
                    .background(c.p)
            )
        }

        AnimatedContent(
            targetState = step,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                val forward = targetState.ordinal > initialState.ordinal
                val dir = if (forward) 1 else -1
                (slideInHorizontally(tween(300)) { w -> dir * w / 4 } + fadeIn(tween(300))) togetherWith
                    (slideOutHorizontally(tween(250)) { w -> -dir * w / 4 } + fadeOut(tween(200)))
            },
            label = "setupStep",
        ) { st ->
            when (st) {
                SetupStep.WELCOME -> WelcomeStep(vm)
                SetupStep.PROJECT -> GuideStep(
                    vm, "Step 1 of 6", "Create a Google Cloud project",
                    "A project is your own free space in Google Cloud. TubeDrive will upload through it.",
                    listOf(
                        "Sign in with the Google account that owns your YouTube channel.",
                        "Name the project **TubeDrive**. Leave Location as it is.",
                        "Tap **Create**, then come back here.",
                    ),
                    "Open Cloud Console", "https://console.cloud.google.com/projectcreate",
                )
                SetupStep.API -> GuideStep(
                    vm, "Step 2 of 6", "Enable the YouTube Data API",
                    "This lets your project upload videos to YouTube.",
                    listOf(
                        "Check that **TubeDrive** is the project shown at the top of the page.",
                        "Make sure the page says **YouTube Data API v3**.",
                        "Tap **Enable**. If it says **Manage**, it’s already on.",
                    ),
                    "Open YouTube Data API", "https://console.cloud.google.com/apis/library/youtube.googleapis.com",
                )
                SetupStep.AUTH_PLATFORM -> GuideStep(
                    vm, "Step 3 of 6", "Set up Google Auth Platform",
                    "This is the sign-in screen for your own app. Only you will use it.",
                    listOf(
                        "Tap **Get started**. App name: **TubeDrive**. Support email: your Gmail.",
                        "Audience: choose **External**.",
                        "Contact information: your Gmail again.",
                        "Agree to the user data policy and tap **Create**.",
                        "Open **Audience**, tap **Publish app**, then **Confirm**.",
                    ),
                    "Open Google Auth Platform", "https://console.cloud.google.com/auth/overview",
                ) {
                    Banner(
                        Tone.Warning, "Don’t skip “Publish app”",
                        "If the app stays in Testing, Google signs you out every 7 days and backups silently stop.",
                    )
                }
                SetupStep.CLIENT -> GuideStep(
                    vm, "Step 4 of 6", "Create an OAuth client",
                    "The client is the key TubeDrive uses to ask for permission to upload.",
                    listOf(
                        "Tap **Create client**.",
                        "Application type: **Desktop app**. Name: **TubeDrive**. Tap **Create**.",
                        "Tap **Download JSON**, or keep the page open to copy the Client ID and secret.",
                    ),
                    "Open Clients", "https://console.cloud.google.com/auth/clients",
                ) {
                    Banner(
                        Tone.Info, "It must be a “Desktop app” client.",
                        "Android, Web and other client types won’t work with TubeDrive.",
                    )
                }
                SetupStep.CREDENTIALS -> ConnectStep(vm)
                SetupStep.SIGN_IN -> SignInStep(vm)
                SetupStep.PREFERENCES -> ChooseStep(vm)
            }
        }
    }
}

// ---------- Shared step frame ----------

@Composable
private fun StepFrame(
    gap: Int = 24,
    bottom: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Td.c
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(gap.dp),
            content = content,
        )
        // Bottom bar: s1 with an olv hairline, extends under the navigation bar.
        Column(Modifier.background(c.s1)) {
            Divider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = bottom,
            )
        }
    }
}

@Composable
private fun RowScope.BackNext(vm: MainViewModel, nextEnabled: Boolean = true, nextLabel: String = "Next", backEnabled: Boolean = true) {
    PlainButton("Back", onClick = vm::back, enabled = backEnabled)
    Spacer(Modifier.weight(1f))
    FilledButton(nextLabel, onClick = vm::next, enabled = nextEnabled, modifier = Modifier.widthIn(min = 96.dp))
}

// ---------- Steps ----------

@Composable
private fun WelcomeStep(vm: MainViewModel) {
    val c = Td.c
    StepFrame(gap = 20, bottom = { BackNext(vm, nextLabel = "Let’s start", backEnabled = false) }) {
        WelcomeIllustration()
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Back up your videos to your own YouTube channel", style = TdType.h1, color = c.on)
            Text(
                "TubeDrive uploads the videos on this phone to your YouTube channel as private videos, " +
                    "so they don’t use your 15 GB of Google storage.",
                style = TdType.body, color = c.on,
            )
            Text(
                "You’ll connect TubeDrive to your own free Google Cloud project. It takes about 10 minutes, once. " +
                    "Videos go straight from your phone to YouTube. There is no TubeDrive server.",
                style = TdType.small, color = c.onv,
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(c.s2)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(TdIcons.Info, contentDescription = null, tint = c.onv, modifier = Modifier.size(20.dp))
                Text("Good to know", style = TdType.bodyMedium, color = c.on)
            }
            listOf(
                "YouTube re-compresses videos. You get a watchable copy, not the original file.",
                "YouTube limits uploads per channel per day, sometimes to about 10. A big backlog takes a while; TubeDrive carries on by itself each day.",
                "Videos longer than 15 minutes need a verified YouTube account.",
                "Turn off video backup in Google Photos yourself if you no longer want it.",
            ).forEach { line ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier
                            .padding(top = 7.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(c.onv)
                    )
                    Text(line, style = TdType.small, color = c.onv)
                }
            }
        }
    }
}

/** Phone → channel with a lock, drawn from the design's 350×150 illustration. */
@Composable
private fun WelcomeIllustration() {
    val c = Td.c
    Canvas(
        Modifier
            .fillMaxWidth()
            .aspectRatio(350f / 150f)
    ) {
        val k = size.width / 350f
        scale(k, k, pivot = Offset.Zero) {
            fun rr(x: Float, y: Float, w: Float, h: Float, r: Float, color: Color, alpha: Float = 1f) =
                drawRoundRect(color, Offset(x, y), Size(w, h), CornerRadius(r, r), alpha = alpha)

            rr(44f, 14f, 72f, 122f, 14f, c.s4)
            rr(50f, 26f, 60f, 98f, 6f, c.bg)
            rr(56f, 34f, 22f, 18f, 4f, c.pc); rr(82f, 34f, 22f, 18f, 4f, c.pc)
            rr(56f, 56f, 22f, 18f, 4f, c.pc); rr(82f, 56f, 22f, 18f, 4f, c.p)
            rr(56f, 78f, 22f, 18f, 4f, c.pc)

            drawLine(
                c.p, Offset(128f, 75f), Offset(210f, 75f), strokeWidth = 3f, cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2f, 8f)),
            )
            strokePath("M203 66l10 9-10 9", c.p, 3f)

            rr(226f, 30f, 96f, 94f, 18f, c.pc)
            rr(238f, 44f, 44f, 8f, 4f, c.onpc, alpha = 0.35f)
            rr(238f, 62f, 34f, 22f, 4f, c.bg); rr(276f, 62f, 34f, 22f, 4f, c.bg)
            rr(238f, 90f, 34f, 22f, 4f, c.bg); rr(276f, 90f, 34f, 22f, 4f, c.bg)

            drawCircle(c.ok, radius = 20f, center = Offset(318f, 32f))
            rr(310f, 31f, 16f, 12f, 2.5f, c.onok)
            strokePath("M313 31v-4a5 5 0 0 1 10 0v4", c.onok, 2.5f)
        }
    }
}

private fun DrawScope.strokePath(d: String, color: Color, width: Float) {
    drawPath(
        PathParser().parsePathString(d).toPath(), color,
        style = Stroke(width = width, cap = StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round),
    )
}

@Composable
private fun GuideStep(
    vm: MainViewModel,
    kicker: String,
    title: String,
    subtitle: String,
    steps: List<String>,
    linkText: String,
    url: String,
    note: (@Composable () -> Unit)? = null,
) {
    StepFrame(bottom = { BackNext(vm) }) {
        StepHeader(kicker, title, subtitle)
        NumberedSteps(steps)
        note?.invoke()
        ExternalLinkButton(linkText, url)
    }
}

@Composable
private fun ConnectStep(vm: MainViewModel) {
    val c = Td.c
    val account by vm.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var clientId by rememberSaveable { mutableStateOf(account.clientId.orEmpty()) }
    var secret by rememberSaveable { mutableStateOf("") }
    var showSecret by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(account.hasClient) }

    val pickJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            vm.readClientJson(uri).fold(
                onSuccess = {
                    clientId = it.clientId
                    secret = it.clientSecret
                    error = vm.saveClient(it.clientId, it.clientSecret)
                    saved = error == null
                },
                onFailure = { error = it.message; saved = false },
            )
        }
    }
    val idError = error?.contains("Client ID", ignoreCase = true) == true
    val secretError = error != null && !idError

    StepFrame(bottom = { BackNext(vm, nextEnabled = account.hasClient && saved) }) {
        StepHeader(
            "Step 5 of 6", "Connect your OAuth client",
            "Paste the Client ID and secret from Google Cloud, or import the JSON file you downloaded. " +
                "They’re stored encrypted on this phone only.",
        )
        OutlineButton(
            "Import JSON file",
            onClick = { pickJson.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) },
            icon = TdIcons.FileUpload,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Divider(Modifier.weight(1f))
            Text("or paste them", style = TdType.caption, color = c.onv)
            Divider(Modifier.weight(1f))
        }
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            OutlinedTextField(
                value = clientId,
                onValueChange = { clientId = it; saved = false; error = null },
                label = { Text("Client ID") },
                placeholder = { Text("1234-abc.apps.googleusercontent.com") },
                singleLine = true,
                isError = idError,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = secret,
                onValueChange = { secret = it; saved = false; error = null },
                label = { Text("Client secret") },
                placeholder = { Text(if (account.hasClient) "Saved. Enter again to change" else "GOCSPX-…") },
                singleLine = true,
                isError = secretError,
                supportingText = if (secretError) {
                    { Text("Check the secret. It should start with GOCSPX-.") }
                } else null,
                visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showSecret = !showSecret }) {
                        Icon(
                            if (showSecret) TdIcons.EyeOff else TdIcons.Eye,
                            contentDescription = if (showSecret) "Hide secret" else "Show secret",
                            tint = c.onv,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(TdIcons.Lock, contentDescription = null, tint = c.onv, modifier = Modifier.size(16.dp))
                Text("Encrypted on this phone. Never sent anywhere except Google.", style = TdType.caption, color = c.onv)
            }
        }
        TonalButton(
            "Save",
            onClick = {
                error = vm.saveClient(clientId, secret)
                saved = error == null
            },
            modifier = Modifier.fillMaxWidth(),
        )
        AnimatedVisibility(error != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Banner(Tone.Error, "Couldn’t save the client", error ?: "")
        }
        AnimatedVisibility(saved && error == null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Banner(Tone.Success, "Client saved. Tap Next to sign in.")
        }
    }
}

@Composable
private fun SignInStep(vm: MainViewModel) {
    val ctx = LocalContext.current
    val c = Td.c
    val signIn by vm.signIn.collectAsStateWithLifecycle()
    val channel by vm.channel.collectAsStateWithLifecycle()
    val account by vm.account.collectAsStateWithLifecycle()

    LaunchedEffect(account.signedIn) {
        if (account.signedIn && channel is ChannelState.Unknown) vm.checkChannel()
    }

    val connected = account.signedIn && channel is ChannelState.Found
    val waiting = signIn == SignInState.Waiting
    val checking = account.signedIn && channel == ChannelState.Checking

    StepFrame(bottom = { BackNext(vm, nextEnabled = connected) }) {
        StepHeader(
            "Step 6 of 6", "Sign in with Google",
            "Google will show “Google hasn’t verified this app”. That’s expected: it’s your own app, and you are its developer.",
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(c.s2)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("On the warning screen, tap", style = TdType.label, color = c.onv)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Advanced", "Go to TubeDrive (unsafe)", "Continue").forEachIndexed { i, label ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        NumberBadge(i + 1, 24)
                        Text(
                            label,
                            style = TdType.label,
                            color = c.on,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.bg)
                                .border(1.dp, c.olv, RoundedCornerShape(8.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            Text(
                "“Unsafe” only means Google hasn’t reviewed the app. It’s the project you just made.",
                style = TdType.caption, color = c.onv,
            )
        }

        if (!waiting && !connected && !checking && channel != ChannelState.Missing) {
            FilledButton(
                if (account.signedIn) "Sign in again" else "Sign in with Google",
                onClick = { vm.beginSignIn()?.let { ctx.openUrl(it.toString()) } },
                height = 56,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        AnimatedVisibility(waiting || checking, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(c.s2)
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(Modifier.size(24.dp), color = c.p, trackColor = c.pc, strokeWidth = 3.dp)
                Text(
                    if (checking) "Checking your YouTube channel…" else "Finish signing in in the browser…",
                    style = TdType.small, color = c.on, modifier = Modifier.weight(1f),
                )
                if (waiting) PlainButton("Cancel", onClick = vm::cancelSignIn) else Spacer(Modifier.height(48.dp))
            }
        }

        AnimatedVisibility(waiting, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            PasteRedirect(vm)
        }

        val err = signIn as? SignInState.Error
        AnimatedVisibility(err != null && !waiting, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            Banner(Tone.Error, "Sign-in failed", err?.message ?: "")
        }

        if (account.signedIn) {
            when (val ch = channel) {
                is ChannelState.Found -> Banner(Tone.Success, "Connected. Videos will go to “${ch.title}”.")
                ChannelState.Missing -> Banner(
                    Tone.Warning, "No YouTube channel yet",
                    "This Google account doesn’t have a channel. Create one (it’s free), then come back.",
                ) {
                    PlainButton("Check again", onClick = { vm.checkChannel() }, color = c.onwnc)
                    FilledButton(
                        "Create channel",
                        onClick = { ctx.openUrl("https://www.youtube.com/create_channel") },
                        height = 40, container = c.onwnc, content = c.wnc,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                is ChannelState.Error -> Banner(Tone.Error, "Couldn’t check your channel", ch.message) {
                    PlainButton("Try again", onClick = { vm.checkChannel() }, color = c.onerc)
                }
                else -> Unit
            }
        }
    }
}

/** Fallback when the browser can't reach the app's 127.0.0.1 server: paste the address it shows. */
@Composable
private fun PasteRedirect(vm: MainViewModel) {
    val c = Td.c
    var open by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    if (!open) {
        PlainButton("Browser showed an error at 127.0.0.1?", onClick = { open = true })
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "In the browser, copy the full page address (it starts with http://127.0.0.1 and contains “code=”). " +
                "In the tab, use ⋮ → Copy link, or open it in Chrome and copy from the address bar. Then paste it here:",
            style = TdType.small, color = c.onv,
        )
        OutlinedTextField(
            value = address,
            onValueChange = { address = it; error = null },
            label = { Text("Browser address") },
            placeholder = { Text("http://127.0.0.1:…/?state=…&code=…") },
            singleLine = true,
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            modifier = Modifier.fillMaxWidth(),
        )
        FilledButton(
            "Finish sign-in",
            onClick = { error = vm.submitRedirectUrl(address) },
            enabled = address.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun ChooseStep(vm: MainViewModel) {
    val c = Td.c
    val access by vm.mediaAccess.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val existing by vm.existing.collectAsStateWithLifecycle()
    val channel by vm.channel.collectAsStateWithLifecycle()
    val channelTitle = (channel as? ChannelState.Found)?.title

    var includeExisting by rememberSaveable { mutableStateOf(false) }
    var wifiOnly by rememberSaveable { mutableStateOf(true) }
    var chargingOnly by rememberSaveable { mutableStateOf(false) }
    var privacy by rememberSaveable { mutableStateOf(AppSettings.PRIVACY_PRIVATE) }
    var consent by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<List<String>?>(null) } // null = not initialised yet

    // Default selection: the Camera folder(s) if present, otherwise all folders.
    LaunchedEffect(folders) {
        if (selected == null && folders.isNotEmpty()) {
            selected = folders.filter { it.name.equals("Camera", ignoreCase = true) }.map { it.bucketId }
        }
    }
    val selectedSet = selected.orEmpty().toSet()
    LaunchedEffect(selectedSet, access) { vm.loadExisting(selectedSet, null) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshPermissions()
    }
    val requestPermissions = {
        val perms = buildList {
            when {
                Build.VERSION.SDK_INT >= 34 -> {
                    add(Manifest.permission.READ_MEDIA_VIDEO); add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                }
                Build.VERSION.SDK_INT >= 33 -> add(Manifest.permission.READ_MEDIA_VIDEO)
                else -> add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    val canStart = consent && access == MediaAccess.FULL
    StepFrame(gap = 28, bottom = {
        PlainButton("Back", onClick = vm::back)
        Spacer(Modifier.weight(1f))
        FilledButton(
            "Start backup",
            onClick = { vm.finishSetup(includeExisting, wifiOnly, chargingOnly, selectedSet, privacy) },
            enabled = canStart,
            height = 56,
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 220.dp),
        )
    }) {
        StepHeader("Almost done", "Choose what to back up")

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle("Access to videos")
            when (access) {
                MediaAccess.NONE -> {
                    Text(
                        rich("TubeDrive needs to see the videos on this phone to back them up. Choose **Allow all** when Android asks."),
                        style = TdType.small, color = c.onv,
                    )
                    TonalButton("Allow access", onClick = requestPermissions, modifier = Modifier.fillMaxWidth())
                }
                MediaAccess.PARTIAL -> Banner(
                    Tone.Warning, null,
                    "Only some videos are allowed. Choose “Allow all” so new videos are backed up too.",
                ) { PlainButton("Allow access", onClick = requestPermissions, color = c.onwnc) }
                MediaAccess.FULL -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(TdIcons.Check, contentDescription = null, tint = c.ok, modifier = Modifier.size(20.dp))
                    Text("Allowed for all videos on this phone", style = TdType.small, color = c.onv)
                }
            }
        }

        if (access != MediaAccess.NONE && folders.isNotEmpty()) {
            Column {
                SectionTitle("Folders")
                FolderChecklist(
                    folders = folders.map { Triple(it.bucketId, it.name, it.count) },
                    selected = selectedSet,
                    onChange = { selected = it.toList() },
                )
            }
        }

        Column {
            SectionTitle("Uploads")
            SwitchRow(
                "Also back up videos already on this phone",
                existing?.let { existingHint(it.count, it.bytes) },
                includeExisting,
            ) { includeExisting = it }
            SwitchRow("Upload only on Wi-Fi", "Saves your mobile data", wifiOnly) { wifiOnly = it }
            SwitchRow("Upload only while charging", "Saves battery", chargingOnly) { chargingOnly = it }
        }

        Column {
            SectionTitle("Visibility on YouTube")
            PrivacyOptions(privacy, "Applies to new uploads. You can change it later in Settings.") { privacy = it }
        }

        val folderText = when {
            selectedSet.isEmpty() -> "all folders"
            else -> folders.filter { it.bucketId in selectedSet }.joinToString { it.name }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .outlinedCard(if (consent) c.p else c.olv, c.s2)
                .toggleable(value = consent, role = Role.Checkbox, onValueChange = { consent = it })
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Checkbox(checked = consent, onCheckedChange = null, modifier = Modifier.size(24.dp))
            Text(
                rich(
                    "I want TubeDrive to automatically upload ${if (includeExisting) "existing and new" else "new"} videos " +
                        "from **$folderText** to my YouTube channel${channelTitle?.let { " **“$it”**" } ?: ""} as " +
                        "**${if (privacy == AppSettings.PRIVACY_PRIVATE) "private" else "unlisted"}** videos. " +
                        "I can pause or stop this at any time."
                ),
                style = TdType.body, color = c.on,
            )
        }
    }
}

fun existingHint(count: Int, bytes: Long): String =
    if (count == 0) "No videos yet" else "${plural(count, "video")}, about ${formatBytes(bytes)}"

// ---------- Shared with Settings ----------

@Composable
fun FolderChecklist(
    folders: List<Triple<String, String, Int>>,
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
) {
    Column {
        CheckRow("All folders", null, checked = selected.isEmpty()) { if (it) onChange(emptySet()) }
        folders.forEach { (id, name, count) ->
            CheckRow(name, plural(count, "video"), checked = id in selected) { on ->
                onChange(if (on) selected + id else selected - id)
            }
        }
    }
}

@Composable
fun PrivacyOptions(value: String, footnote: String, onChange: (String) -> Unit) {
    val c = Td.c
    Column {
        RadioRow("Private (recommended)", "Only you can see them.", value == AppSettings.PRIVACY_PRIVATE) {
            onChange(AppSettings.PRIVACY_PRIVATE)
        }
        RadioRow("Unlisted", "Anyone with the link can watch.", value == AppSettings.PRIVACY_UNLISTED) {
            onChange(AppSettings.PRIVACY_UNLISTED)
        }
        Text(footnote, style = TdType.caption, color = c.onv, modifier = Modifier.padding(start = 36.dp, top = 4.dp))
    }
}
