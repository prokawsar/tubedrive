package com.tubedrive

import android.content.Context
import androidx.room.Room
import com.tubedrive.data.auth.CredentialStore
import com.tubedrive.data.auth.OAuthManager
import com.tubedrive.data.db.AppDatabase
import com.tubedrive.data.media.MediaScanner
import com.tubedrive.data.settings.SettingsStore
import com.tubedrive.data.share.ShareImporter
import com.tubedrive.data.youtube.ChannelIndex
import com.tubedrive.data.youtube.Uploader
import com.tubedrive.data.youtube.YouTubeApi
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Hand-rolled dependency container (one per process). */
class AppGraph private constructor(context: Context) {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    val db: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, "tubedrive.db")
        .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4)
        .build()
    val dao = db.videoDao()
    val settings = SettingsStore(context)
    val credentials = CredentialStore(context)
    val oauth = OAuthManager(credentials, http)
    val youtube = YouTubeApi(http, oauth, context.contentResolver)
    val scanner = MediaScanner(context, dao, settings)
    val uploader = Uploader(context, dao, youtube)
    val channelIndex = ChannelIndex(youtube, dao, settings)
    val shares = ShareImporter(context, dao, scanner)

    companion object {
        @Volatile
        private var instance: AppGraph? = null

        fun get(context: Context): AppGraph =
            instance ?: synchronized(this) {
                instance ?: AppGraph(context.applicationContext).also { instance = it }
            }
    }
}
