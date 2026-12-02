package com.tubedrive.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tubedrive.data.settings.AppSettings
import com.tubedrive.ui.Divider
import com.tubedrive.ui.MainViewModel
import com.tubedrive.ui.OutlineButton
import com.tubedrive.ui.PlainButton
import com.tubedrive.ui.SwitchRow
import com.tubedrive.ui.TdType
import com.tubedrive.ui.TonalButton
import com.tubedrive.ui.openUrl
import com.tubedrive.ui.rich
import com.tubedrive.ui.setup.FolderChecklist
import com.tubedrive.ui.setup.PrivacyOptions
import com.tubedrive.ui.setup.existingHint
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TdIcons

@Composable
fun SettingsScreen(vm: MainViewModel, s: AppSettings, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = Td.c
    val account by vm.account.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val existing by vm.existing.collectAsStateWithLifecycle()
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.loadFolders() }
    LaunchedEffect(s.folderIds, s.setupAtMs) { vm.loadExisting(s.folderIds, s.setupAtMs / 1000) }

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
            Text("Settings", style = TdType.title, color = c.on, modifier = Modifier.padding(start = 4.dp))
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 24.dp),
        ) {
            Section("Uploads") {
                SwitchRow("Upload only on Wi-Fi", "Saves your mobile data", s.wifiOnly) { vm.setWifiOnly(it) }
                SwitchRow("Only while charging", "Saves battery", s.chargingOnly) { vm.setChargingOnly(it) }
                SwitchRow(
                    "Also back up videos from before setup",
                    existing?.let { existingHint(it.count, it.bytes) },
                    s.includeExisting,
                ) { vm.setIncludeExisting(it) }
            }
            Divider(Modifier.padding(horizontal = 16.dp))

            Section("Folders") {
                if (folders.isEmpty()) {
                    Text("No video folders found.", style = TdType.small, color = c.onv, modifier = Modifier.padding(vertical = 8.dp))
                } else {
                    FolderChecklist(
                        folders = folders.map { Triple(it.bucketId, it.name, it.count) },
                        selected = s.folderIds,
                        onChange = { vm.setFolders(it) },
                    )
                }
            }
            Divider(Modifier.padding(horizontal = 16.dp))

            Section("Visibility on YouTube") {
                PrivacyOptions(s.privacy, "Applies to new uploads. Videos already on YouTube keep their setting.") {
                    vm.setPrivacy(it)
                }
            }
            Divider(Modifier.padding(horizontal = 16.dp))

            Section("Reliability", spacing = 12) {
                IconRow(TdIcons.Battery) {
                    Text(
                        rich("Some phones stop background apps to save battery. Set TubeDrive’s battery usage to **Unrestricted** so backups keep running."),
                        style = TdType.small, color = c.onv,
                    )
                }
                OutlineButton(
                    "Battery settings",
                    onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } },
                    height = 40,
                    modifier = Modifier.padding(start = 40.dp),
                )
            }
            Divider(Modifier.padding(horizontal = 16.dp))

            Section("Account") {
                IconRow(TdIcons.Person, minHeight = 64) {
                    Text("Channel", style = TdType.body, color = c.on)
                    Text(account.channelTitle ?: "Unknown", style = TdType.small, color = c.onv)
                }
                IconRow(TdIcons.Key, minHeight = 64) {
                    Text("OAuth client", style = TdType.body, color = c.on)
                    Text(
                        account.clientId?.let { "${it.substringBefore('-')}-…apps.googleusercontent.com" } ?: "None",
                        style = TdType.small, color = c.onv, maxLines = 1,
                    )
                }
                IconRow(TdIcons.Clock, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)) {
                    Text(
                        "YouTube limits how many videos each channel can upload per day, and it can be as low as about 10. " +
                            "Your Cloud project also allows about 100 uploads a day (resets at midnight Pacific time). " +
                            "When a limit is hit, TubeDrive pauses and carries on later by itself.",
                        style = TdType.small, color = c.onv,
                    )
                }
                Column(Modifier.padding(start = 40.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TonalButton(
                        "Sign in again",
                        onClick = { vm.beginSignIn()?.let { ctx.openUrl(it.toString()) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlineButton(
                        "Sign out and reset",
                        onClick = { confirmReset = true },
                        color = c.er, borderColor = c.er,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            containerColor = c.s3,
            icon = { Icon(TdIcons.Logout, contentDescription = null, tint = c.er) },
            title = {
                Text(
                    "Sign out and reset?",
                    style = TdType.title.copy(fontSize = 24.sp, lineHeight = 32.sp),
                    textAlign = TextAlign.Center,
                    color = c.on,
                )
            },
            text = {
                Text(
                    "TubeDrive will stop uploading, revoke its access and forget your OAuth client. " +
                        "Videos already on YouTube stay there, and nothing is deleted from this phone.",
                    style = TdType.small, color = c.onv,
                )
            },
            confirmButton = {
                PlainButton("Sign out", onClick = { confirmReset = false; vm.signOutAndReset(); onBack() }, color = c.er)
            },
            dismissButton = { PlainButton("Cancel", onClick = { confirmReset = false }) },
        )
    }
}

@Composable
private fun Section(title: String, spacing: Int = 0, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(spacing.dp),
    ) {
        Text(title, style = TdType.label, color = Td.c.p, modifier = Modifier.padding(vertical = 8.dp))
        content()
    }
}

@Composable
private fun IconRow(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    minHeight: Int = 0,
    content: @Composable ColumnScope.() -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = minHeight.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = if (minHeight > 0) Alignment.CenterVertically else Alignment.Top,
    ) {
        Icon(icon, contentDescription = null, tint = Td.c.onv, modifier = Modifier.size(24.dp))
        Column(content = content)
    }
}
