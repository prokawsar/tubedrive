package com.tubedrive.work

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.ForegroundInfo
import com.tubedrive.R
import com.tubedrive.ui.MainActivity
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

object Notifications {
    private const val CH_PROGRESS = "uploads"
    private const val CH_ALERTS = "alerts"

    const val ID_PROGRESS = 1
    private const val ID_ALERT = 2
    private const val ID_SUMMARY = 3
    const val ID_SIGN_IN = 4

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_PROGRESS, "Upload progress", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while videos are uploading"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERTS, "Alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Sign-in problems, YouTube limits and finished uploads"
            }
        )
    }

    /** Ongoing: "Uploading to YouTube · 42%" / "VID_….mp4 · 2 more after this", with a Pause action. */
    fun progressInfo(context: Context, fileName: String, remainingAfter: Int, sent: Long, total: Long): ForegroundInfo {
        val pct = if (total > 0) ((sent * 100) / total).toInt() else 0
        val title = if (total > 0) "Uploading to YouTube · $pct%" else "Preparing upload…"
        val text = buildString {
            append(fileName)
            if (remainingAfter > 0) append(" · $remainingAfter more after this")
        }
        val n = builder(context, CH_PROGRESS)
            .setContentTitle(title)
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(100, pct, total <= 0)
            .addAction(0, "Pause", pauseIntent(context))
            .build()
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(ID_PROGRESS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(ID_PROGRESS, n)
        }
    }

    /** Ongoing while the user signs in in the browser (see SignInKeepAliveService). */
    fun signingIn(context: Context): Notification =
        builder(context, CH_PROGRESS)
            .setContentTitle("Signing in to YouTube…")
            .setContentText("Finish signing in in the browser.")
            .setOngoing(true)
            .setSilent(true)
            .build()

    fun limitReached(context: Context, reason: String?, untilMs: Long) =
        post(context, ID_ALERT, limitTitle(reason), limitMessage(reason, untilMs))

    fun needsAttention(context: Context, message: String) =
        post(
            context, ID_ALERT, "TubeDrive needs your attention",
            "$message Uploads are on hold until you fix this.",
            action = "Sign in again",
        )

    fun summary(context: Context, uploaded: Int) =
        post(
            context, ID_SUMMARY,
            "Backed up $uploaded video${if (uploaded == 1) "" else "s"}",
            "Saved to your YouTube channel as private.",
        )

    private fun post(context: Context, id: Int, title: String, text: String, action: String? = null) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val b = builder(context, CH_ALERTS)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
        if (action != null) b.addAction(0, action, openApp(context))
        NotificationManagerCompat.from(context).notify(id, b.build())
    }

    private fun builder(context: Context, channel: String) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_upload)
            .setColor(ContextCompat.getColor(context, R.color.brand))
            .setContentIntent(openApp(context))

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun pauseIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 1,
        Intent(context, NotificationActionReceiver::class.java).setAction(NotificationActionReceiver.ACTION_PAUSE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/** Which YouTube limit paused uploads (the `reason` from the API error). */
fun limitTitle(reason: String?): String =
    if (reason == "uploadLimitExceeded") "YouTube channel upload limit reached" else "Daily YouTube API quota used up"

fun limitMessage(reason: String?, untilMs: Long): String {
    val resume = "Uploads continue automatically ${resumeWhen(untilMs)}."
    return if (reason == "uploadLimitExceeded") {
        "YouTube lets each channel upload only so many videos a day. $resume " +
            "Verifying your channel at youtube.com/verify can raise the limit."
    } else {
        "Your Google Cloud project has used today’s YouTube API quota. $resume"
    }
}

/** "around 18:30 today", "tomorrow around 10:25", or "on Thu, 27 Nov around 10:25". */
fun resumeWhen(untilMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(untilMs))
    val day = { ms: Long ->
        Calendar.getInstance().apply {
            timeInMillis = ms
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
    }
    val target = day(untilMs)
    val today = day(nowMs)
    val tomorrow = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
    return when (target) {
        today -> "around $time today"
        tomorrow -> "tomorrow around $time"
        else -> "on ${android.text.format.DateFormat.format("EEE, d MMM", untilMs)} around $time"
    }
}
