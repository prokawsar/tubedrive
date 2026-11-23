package com.tubedrive.data.auth

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.tubedrive.work.Notifications

/**
 * Keeps the app process running while the user signs in in the browser.
 *
 * Without it, Android may freeze or kill TubeDrive as soon as the Custom Tab covers it. The 127.0.0.1 server
 * then can't answer Google's redirect, and the browser shows a connection error. A short foreground service
 * (Android 14+: up to about 3 minutes) prevents that. It's started from a button tap, while the app is visible.
 */
class SignInKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
        try {
            ServiceCompat.startForeground(this, Notifications.ID_SIGN_IN, Notifications.signingIn(this), type)
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't keep the app alive during sign-in", e)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    // Android 14 / 15+: the short-service time limit is up. Sign-in keeps waiting, just without protection.
    override fun onTimeout(startId: Int) = stopSelf()
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    companion object {
        private const val TAG = "TubeDriveAuth"

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, SignInKeepAliveService::class.java))
            }.onFailure { Log.w(TAG, "Couldn't start the sign-in keep-alive", it) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, SignInKeepAliveService::class.java)) }
        }
    }
}
