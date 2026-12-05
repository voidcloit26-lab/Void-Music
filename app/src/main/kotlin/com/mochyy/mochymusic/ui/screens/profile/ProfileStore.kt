// ProfileStore.kt
//
// Saving the profile's name and picture. The picture is copied into the app's own files, because
// the one the picker hands over can vanish (a cropped copy in the cache, a deleted gallery photo).

package com.mochyy.mochymusic.ui.screens.profile

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import com.mochyy.mochymusic.constants.ProfilePicUriKey
import com.mochyy.mochymusic.constants.ProfileCloudRevisionKey
import com.mochyy.mochymusic.constants.ProfileSyncAccountKey
import com.mochyy.mochymusic.constants.ProfileSyncBaseRevisionKey
import com.mochyy.mochymusic.constants.ProfileSyncConflictRemoteNameKey
import com.mochyy.mochymusic.constants.ProfileSyncConflictRemoteRevisionKey
import com.mochyy.mochymusic.constants.ProfileSyncPendingKey
import com.mochyy.mochymusic.constants.UsernameKey
import com.mochyy.mochymusic.guardian.GuardianV2Runtime
import com.mochyy.mochymusic.guardian.ProfileNameSyncPolicy
import com.mochyy.mochymusic.utils.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File

object ProfileStore {

    private const val PhotoPrefix = "profile_pic_"

    /** Copies [uri] into the app's files and returns the new file's path, or null if it couldn't be read. */
    fun copyPhoto(context: Context, uri: Uri): String? = runCatching {
        // a fresh name each time, so image caches never hand back the old picture
        val file = File(context.filesDir, "$PhotoPrefix${System.currentTimeMillis()}.jpg")
        context.contentResolver.openInputStream(uri)!!.use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        file.absolutePath
    }.onFailure { Timber.w(it, "Couldn't copy the profile picture") }.getOrNull()

    /**
     * Saves [name], and [photo] if a new one was picked. It finishes even if the screen that asked
     * goes away halfway, so a closed sheet never leaves a picture copied but not saved.
     */
    suspend fun save(context: Context, name: String, photo: Uri?) = withContext(NonCancellable + Dispatchers.IO) {
        val app = context.applicationContext
        val normalizedName = ProfileNameSyncPolicy.normalizeName(name)
        val newPath = photo?.let { copyPhoto(app, it) }
        var oldPath: String? = null
        app.dataStore.edit { prefs ->
            prefs[UsernameKey] = normalizedName
            val currentRevision = prefs[ProfileCloudRevisionKey] ?: 0L
            prefs[ProfileSyncBaseRevisionKey] = currentRevision
            prefs[ProfileSyncPendingKey] = true
            prefs.remove(ProfileSyncConflictRemoteNameKey)
            if (newPath != null) {
                oldPath = prefs[ProfilePicUriKey]
                prefs[ProfilePicUriKey] = newPath
            }
        }
        oldPath?.let { deleteOldPhoto(app, it) }
        if (normalizedName.isNotBlank()) {
            // Local edits are durable immediately; network synchronization must not
            // block closing the editor or depend on the current screen's lifecycle.
            (app as com.mochyy.mochymusic.App).applicationScope.launch(Dispatchers.IO) {
                runCatching { GuardianV2Runtime.syncProfileName(app, normalizedName, explicitSave = true) }
            }
        }
    }

    suspend fun currentName(context: Context): String =
        context.applicationContext.dataStore.data.first()[UsernameKey].orEmpty()

    suspend fun pendingBaseRevision(context: Context): Long =
        context.applicationContext.dataStore.data.first()[ProfileSyncBaseRevisionKey] ?: 0L

    suspend fun hasPendingSync(context: Context): Boolean =
        context.applicationContext.dataStore.data.first()[ProfileSyncPendingKey] == true

    suspend fun syncAccount(context: Context): String? =
        context.applicationContext.dataStore.data.first()[ProfileSyncAccountKey]

    suspend fun bindPendingEditToAccount(context: Context, account: String, revision: Long) {
        require(account.matches(Regex("[a-f0-9]{32}")) && revision >= 0L)
        context.applicationContext.dataStore.edit { prefs ->
            if (prefs[ProfileSyncPendingKey] == true) {
                prefs[ProfileSyncAccountKey] = account
                prefs[ProfileSyncBaseRevisionKey] = revision
            }
        }
    }

    suspend fun applyCloudName(context: Context, account: String, name: String, revision: Long) {
        require(account.matches(Regex("[a-f0-9]{32}")) && name.isNotBlank() && revision >= 0L)
        context.applicationContext.dataStore.edit { prefs ->
            prefs[ProfileSyncAccountKey] = account
            prefs[UsernameKey] = name
            prefs[ProfileCloudRevisionKey] = revision
            prefs[ProfileSyncBaseRevisionKey] = revision
            prefs[ProfileSyncPendingKey] = false
            prefs.remove(ProfileSyncConflictRemoteNameKey)
            prefs.remove(ProfileSyncConflictRemoteRevisionKey)
        }
    }

    suspend fun markCloudSynced(context: Context, account: String, revision: Long, name: String? = null) {
        require(account.matches(Regex("[a-f0-9]{32}")) && revision >= 0L)
        context.applicationContext.dataStore.edit { prefs ->
            prefs[ProfileSyncAccountKey] = account
            if (name != null) prefs[UsernameKey] = name
            prefs[ProfileCloudRevisionKey] = revision
            prefs[ProfileSyncBaseRevisionKey] = revision
            prefs[ProfileSyncPendingKey] = false
            prefs.remove(ProfileSyncConflictRemoteNameKey)
            prefs.remove(ProfileSyncConflictRemoteRevisionKey)
        }
    }

    suspend fun recordCloudConflict(context: Context, remoteName: String, revision: Long) {
        require(remoteName.isNotBlank() && revision > 0L)
        context.applicationContext.dataStore.edit { prefs ->
            prefs[ProfileSyncConflictRemoteNameKey] = remoteName
            prefs[ProfileSyncConflictRemoteRevisionKey] = revision
        }
    }

    suspend fun acceptCloudConflict(context: Context): Boolean =
        GuardianV2Runtime.acceptCloudProfileName(context)

    suspend fun keepLocalConflict(context: Context, name: String): Boolean =
        GuardianV2Runtime.keepLocalProfileName(context, ProfileNameSyncPolicy.normalizeName(name))

    suspend fun clearCloudConflict(context: Context) {
        context.applicationContext.dataStore.edit { prefs ->
            prefs.remove(ProfileSyncConflictRemoteNameKey)
            prefs.remove(ProfileSyncConflictRemoteRevisionKey)
        }
    }

    suspend fun cloudConflictName(context: Context): String =
        context.applicationContext.dataStore.data.first()[ProfileSyncConflictRemoteNameKey].orEmpty()

    /** Removes a picture this class copied earlier; anything else (a content uri, someone else's file) stays. */
    private fun deleteOldPhoto(context: Context, path: String) {
        val file = File(path)
        if (file.parentFile == context.filesDir && file.name.startsWith(PhotoPrefix)) file.delete()
    }
}
