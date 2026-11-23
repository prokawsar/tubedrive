package com.tubedrive.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tubedrive.ui.theme.Td
import com.tubedrive.ui.theme.TdIcons

// ---------- Type (design sizes) ----------

object TdType {
    val h1 = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Normal)
    val title = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Normal)
    val body = TextStyle(fontSize = 16.sp, lineHeight = 24.sp)
    val bodyMedium = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium)
    val small = TextStyle(fontSize = 14.sp, lineHeight = 20.sp)
    val label = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.1.sp)
    val caption = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
}

/** `**bold**` → medium-weight span, as used in the design's instructions. */
fun rich(text: String): AnnotatedString = buildAnnotatedString {
    val parts = text.split("**")
    parts.forEachIndexed { i, part ->
        if (i % 2 == 1) withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(part) } else append(part)
    }
}

// ---------- Banners ----------

enum class Tone { Info, Warning, Success, Error }

/** Rounded 16dp message card: Info (s2), Warning (amber), Error (red), Success (green). */
@Composable
fun Banner(
    tone: Tone,
    title: String?,
    text: String? = null,
    modifier: Modifier = Modifier,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = Td.c
    val (bg, fg, iconTint, icon) = when (tone) {
        Tone.Info -> Quad(c.s2, c.on, c.onv, TdIcons.Info)
        Tone.Warning -> Quad(c.wnc, c.onwnc, c.wn, TdIcons.Warning)
        Tone.Error -> Quad(c.erc, c.onerc, c.er, TdIcons.AlertCircle)
        Tone.Success -> Quad(c.okc, c.onokc, c.onokc, TdIcons.CheckCircle)
    }
    val oneLine = text == null
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (actions != null) 8.dp else 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = if (oneLine) Alignment.CenterVertically else Alignment.Top,
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (title != null) Text(title, style = TdType.bodyMedium, color = fg)
                if (text != null) {
                    Text(text, style = TdType.small, color = if (tone == Tone.Info) c.onv else fg)
                }
            }
        }
        if (actions != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = actions)
        }
    }
}

private data class Quad(val bg: Color, val fg: Color, val tint: Color, val icon: ImageVector)

// ---------- Setup wizard pieces ----------

@Composable
fun StepHeader(kicker: String?, title: String, subtitle: String? = null) {
    val c = Td.c
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (kicker != null) Text(kicker, style = TdType.label, color = c.p)
        Text(title, style = TdType.h1, color = c.on)
        if (subtitle != null) Text(subtitle, style = TdType.body, color = c.onv)
    }
}

@Composable
fun NumberedSteps(steps: List<String>, modifier: Modifier = Modifier) {
    val c = Td.c
    Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        steps.forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                NumberBadge(i + 1, 28)
                Text(rich(step), style = TdType.body, color = c.on, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
fun NumberBadge(n: Int, sizeDp: Int) {
    val c = Td.c
    Box(
        Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(c.pc),
        contentAlignment = Alignment.Center,
    ) {
        Text("$n", style = if (sizeDp >= 28) TdType.label else TdType.caption.copy(fontWeight = FontWeight.Medium), color = c.onpc)
    }
}

/** Big tonal button that opens a Google Cloud page, with the "progress is saved" caption. */
@Composable
fun ExternalLinkButton(text: String, url: String) {
    val ctx = LocalContext.current
    val c = Td.c
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = { ctx.openUrl(url) },
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(28.dp),
            colors = ButtonDefaults.buttonColors(containerColor = c.pc, contentColor = c.onpc),
        ) {
            Text(text, style = TdType.bodyMedium)
            Spacer(Modifier.width(8.dp))
            Icon(TdIcons.ExternalLink, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        Text(
            "Opens in your browser. Your progress here is saved.",
            style = TdType.caption,
            color = c.onv,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------- Buttons ----------

@Composable
fun FilledButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Int = 48,
    container: Color = Td.c.p,
    content: Color = Td.c.onp,
) {
    val c = Td.c
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(height.dp),
        shape = RoundedCornerShape((height / 2).dp),
        contentPadding = PaddingValues(horizontal = 24.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = container, contentColor = content,
            disabledContainerColor = c.dis, disabledContentColor = c.ondis,
        ),
    ) { Text(text, style = if (height >= 56) TdType.bodyMedium else TdType.label) }
}

@Composable
fun TonalButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) =
    FilledButton(text, onClick, modifier, container = Td.c.pc, content = Td.c.onpc)

@Composable
fun OutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    color: Color = Td.c.p,
    borderColor: Color = Td.c.ol,
    height: Int = 48,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(height.dp),
        shape = RoundedCornerShape((height / 2).dp),
        border = BorderStroke(1.dp, borderColor),
        contentPadding = PaddingValues(horizontal = 20.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = TdType.label)
    }
}

@Composable
fun PlainButton(text: String, onClick: () -> Unit, color: Color = Td.c.p, enabled: Boolean = true) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.height(48.dp),
        shape = RoundedCornerShape(24.dp),
        contentPadding = PaddingValues(horizontal = 12.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = color, disabledContentColor = Td.c.ondis),
    ) { Text(text, style = TdType.label) }
}

// ---------- Progress ----------

/** 4dp rounded progress bar, as drawn in the design (no M3 gap/stop dot). */
@Composable
fun Bar(fraction: Float, modifier: Modifier = Modifier, color: Color = Td.c.p, track: Color = Td.c.pc) {
    Box(
        modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(track)
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
    }
}

// ---------- Form rows ----------

@Composable
fun SwitchRow(label: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Td.c
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = TdType.body, color = c.on)
            if (hint != null) Text(hint, style = TdType.small, color = c.onv)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
fun CheckRow(label: String, trailing: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = Td.c
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.size(24.dp))
        Text(label, style = TdType.body, color = c.on, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = TdType.small, color = c.onv)
    }
}

@Composable
fun RadioRow(label: String, hint: String?, selected: Boolean, onClick: () -> Unit) {
    val c = Td.c
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.size(24.dp))
        Column {
            Text(label, style = TdType.body, color = c.on)
            if (hint != null) Text(hint, style = TdType.small, color = c.onv)
        }
    }
}

@Composable
fun SectionTitle(text: String, color: Color = Td.c.on, style: TextStyle = TdType.bodyMedium, modifier: Modifier = Modifier) {
    Text(text, style = style, color = color, modifier = modifier.padding(bottom = 4.dp))
}

@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Td.c.olv)
    )
}

/** Card with a 2dp border, used for the consent checkbox. */
fun Modifier.outlinedCard(color: Color, bg: Color) = this
    .clip(RoundedCornerShape(16.dp))
    .background(bg)
    .border(2.dp, color, RoundedCornerShape(16.dp))

// ---------- Utils ----------

fun Context.openUrl(url: String) {
    val uri = Uri.parse(url)
    try {
        CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(this, uri)
    } catch (_: ActivityNotFoundException) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var v = bytes / 1024.0
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024; i++
    }
    return if (v >= 10 || i < 2) "%.0f %s".format(v, units[i]) else "%.1f %s".format(v, units[i])
}

fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"
