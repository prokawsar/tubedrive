package com.tubedrive.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class AppSettings(
    /** Setup wizard finished and the user gave explicit consent to automatic uploads. */
    val setupComplete: Boolean = false,
    /** User paused automatic uploads. */
    val paused: Boolean = false,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    /** Also upload videos that existed before setup. */
    val includeExisting: Boolean = false,
    /** When setup finished (epoch ms). Videos added after this are "new". */
    val setupAtMs: Long = 0,
    /** Selected MediaStore bucket ids. Empty = all folders. */
    val folderIds: Set<String> = emptySet(),
    /** "private" or "unlisted". */
    val privacy: String = PRIVACY_PRIVATE,
    /** Uploads paused until this time because of a YouTube limit. */
    val limitPausedUntil: Long = 0,
    val limitReason: String? = null,
    /** Something the user must fix (re-sign-in etc). Uploads stop until cleared. */
    val accountIssue: String? = null,
    /** When the list of videos already on the channel was last read (0 = never, e.g. after a reinstall). */
    val youtubeIndexedAt: Long = 0,
) {
    val backupActive: Boolean get() = setupComplete && !paused && accountIssue == null

    /** Only videos added to MediaStore at/after this (epoch seconds) are queued. */
    val scanFromEpochSec: Long get() = if (includeExisting) 0 else setupAtMs / 1000

    companion object {
        const val PRIVACY_PRIVATE = "private"
        const val PRIVACY_UNLISTED = "unlisted"
    }
}

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsStore(context: Context) {
    private val store = context.applicationContext.dataStore

    val flow: Flow<AppSettings> = store.data.map { it.toSettings() }

    suspend fun current(): AppSettings = flow.first()

    suspend fun completeSetup(
        includeExisting: Boolean,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        folderIds: Set<String>,
        privacy: String,
    ) = store.edit {
        it[SETUP_COMPLETE] = true
        it[PAUSED] = false
        it[INCLUDE_EXISTING] = includeExisting
        it[WIFI_ONLY] = wifiOnly
        it[CHARGING_ONLY] = chargingOnly
        it[FOLDERS] = folderIds
        it[PRIVACY] = privacy
        it[SETUP_AT] = System.currentTimeMillis()
        it.remove(ACCOUNT_ISSUE)
    }

    suspend fun setPaused(v: Boolean) = store.edit { it[PAUSED] = v }
    suspend fun setWifiOnly(v: Boolean) = store.edit { it[WIFI_ONLY] = v }
    suspend fun setChargingOnly(v: Boolean) = store.edit { it[CHARGING_ONLY] = v }
    suspend fun setIncludeExisting(v: Boolean) = store.edit { it[INCLUDE_EXISTING] = v }
    suspend fun setFolders(ids: Set<String>) = store.edit { it[FOLDERS] = ids }
    suspend fun setPrivacy(v: String) = store.edit { it[PRIVACY] = v }

    suspend fun setLimitPause(untilMs: Long, reason: String?) = store.edit {
        it[LIMIT_UNTIL] = untilMs
        if (reason == null) it.remove(LIMIT_REASON) else it[LIMIT_REASON] = reason
    }

    suspend fun setAccountIssue(message: String?) = store.edit {
        if (message == null) it.remove(ACCOUNT_ISSUE) else it[ACCOUNT_ISSUE] = message
    }

    suspend fun setYouTubeIndexedAt(ms: Long) = store.edit { it[YT_INDEXED_AT] = ms }

    suspend fun reset() = store.edit { it.clear() }

    private fun Preferences.toSettings() = AppSettings(
        setupComplete = this[SETUP_COMPLETE] ?: false,
        paused = this[PAUSED] ?: false,
        wifiOnly = this[WIFI_ONLY] ?: true,
        chargingOnly = this[CHARGING_ONLY] ?: false,
        includeExisting = this[INCLUDE_EXISTING] ?: false,
        setupAtMs = this[SETUP_AT] ?: 0L,
        folderIds = this[FOLDERS] ?: emptySet(),
        privacy = this[PRIVACY] ?: AppSettings.PRIVACY_PRIVATE,
        limitPausedUntil = this[LIMIT_UNTIL] ?: 0L,
        limitReason = this[LIMIT_REASON],
        accountIssue = this[ACCOUNT_ISSUE],
        youtubeIndexedAt = this[YT_INDEXED_AT] ?: 0L,
    )

    private companion object {
        val SETUP_COMPLETE = booleanPreferencesKey("setup_complete")
        val PAUSED = booleanPreferencesKey("paused")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val CHARGING_ONLY = booleanPreferencesKey("charging_only")
        val INCLUDE_EXISTING = booleanPreferencesKey("include_existing")
        val SETUP_AT = longPreferencesKey("setup_at")
        val FOLDERS = stringSetPreferencesKey("folders")
        val PRIVACY = stringPreferencesKey("privacy")
        val LIMIT_UNTIL = longPreferencesKey("limit_until")
        val LIMIT_REASON = stringPreferencesKey("limit_reason")
        val ACCOUNT_ISSUE = stringPreferencesKey("account_issue")
        val YT_INDEXED_AT = longPreferencesKey("youtube_indexed_at")
    }
}
