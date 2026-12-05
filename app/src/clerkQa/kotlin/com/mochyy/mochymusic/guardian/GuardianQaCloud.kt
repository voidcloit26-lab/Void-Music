package com.mochyy.mochymusic.guardian

import android.content.Context
import androidx.datastore.preferences.core.edit
import com.mochyy.mochymusic.constants.RepeatModeKey
import com.mochyy.mochymusic.constants.ShuffleModeKey
import com.mochyy.mochymusic.constants.RememberShuffleAndRepeatKey
import com.mochyy.mochymusic.utils.dataStore
import kotlinx.coroutines.flow.first
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.models.toMediaMetadata
import org.json.JSONObject
import org.json.JSONArray

/** Explicit first backup only. No automatic upload, overwrite or restore.
 * Local storage is shared; consent must establish the user's ownership.
 */
internal class GuardianQaCloud(
    context: Context,
    database: () -> MusicDatabase,
    private val client: GuardianAccountClient,
    private val ownsLibrary: (String) -> Boolean,
    private val isCurrent: () -> Boolean
) : GuardianAutomaticSync.Port {
    constructor(context: Context, database: MusicDatabase, client: GuardianAccountClient,
                ownsLibrary: (String) -> Boolean, isCurrent: () -> Boolean) :
        this(context, { database }, client, ownsLibrary, isCurrent)

    private val app = context.applicationContext
    private val localDatabase = OwnerStorageAccess(ownsLibrary, isCurrent, database)
    private val localSettings = OwnerStorageAccess(ownsLibrary, isCurrent) { app.dataStore }
    data class UpgradeBackup(val account: String, val revision: Long, val snapshot: GuardianCloudSnapshot.Preview)
    data class UpgradeReceipt(val revision: Long, val recovery: String)

    suspend fun previewUpgradeBackup(account: String): UpgradeBackup {
        requireAccount(account, active = true)
        val remote = client.request("cloud_read", emptyMap())
        val revision = remote.getLong("revision")
        require(revision >= 0L && (remote.isNull("library") == (revision == 0L)))
        val preferences = if (revision == 0L) emptyMap() else prefsOf(remoteBody(remote))
        val snapshot = GuardianCloudSnapshot.capture(localDatabase.get(account), preferences)
        check(isCurrent() && ownsLibrary(account))
        return UpgradeBackup(account, revision, snapshot)
    }

    suspend fun confirmUpgradeBackup(approved: UpgradeBackup): UpgradeReceipt {
        requireAccount(approved.account, active = true)
        check(previewUpgradeBackup(approved.account) == approved) { "Library changed; review again" }
        check(isCurrent() && ownsLibrary(approved.account))
        val reply = client.request("backup_for_upgrade", mapOf("revision" to approved.revision, "library" to approved.snapshot.body))
        check(isCurrent() && ownsLibrary(approved.account))
        val revision = reply.getLong("revision")
        val recovery = reply.getString("recovery")
        require(revision > 0L && revision in approved.revision..(approved.revision + 1))
        require(Regex("[A-Za-z0-9_-]{43}").matches(recovery))
        return UpgradeReceipt(revision, recovery)
    }

    data class FirstBackup(val account: String, val preview: GuardianCloudSnapshot.Preview)
    data class UpdatePreview(val account: String, val revision: Long, val remoteDigest: String, val local: GuardianCloudSnapshot.Preview, val changes: CloudLibraryChange)
    data class RestorePreview(val account: String, val revision: Long, val library: CloudRestorePlan.Library, val plan: CloudRestorePlan.Plan)

    private suspend fun requireAccount(account: String, active: Boolean = false) {
        require(account.matches(Regex("[a-f0-9]{32}")))
        check(isCurrent() && ownsLibrary(account)) { "Local library owner mismatch" }
        val status = client.request("status", emptyMap())
        check(isCurrent() && ownsLibrary(account) && status.getString("account") == account)
        if (active) check(status.getString("status") == "active") { "Active membership required" }
    }

    suspend fun previewFirst(account: String): FirstBackup {
        requireAccount(account, active = true)
        val remote = client.request("cloud_read", emptyMap())
        check(remote.getLong("revision") == 0L && remote.isNull("library")) {
            "Existing backup must not be overwritten"
        }
        val local = GuardianCloudSnapshot.capture(localDatabase.get(account))
        check(isCurrent())
        return FirstBackup(account, local)
    }

    suspend fun confirmFirst(approved: FirstBackup, confirmed: Boolean): Long {
        require(confirmed)
        requireAccount(approved.account, active = true)
        val local = GuardianCloudSnapshot.capture(localDatabase.get(approved.account))
        check(local == approved.preview && isCurrent()) { "Library changed; preview again" }
        // Compare-and-swap with revision zero prevents overwriting any existing backup,
        // including one created by a concurrent request after preview.
        val response = client.request("cloud_write", mapOf("revision" to 0L, "library" to local.body))
        check(isCurrent())
        return response.getLong("revision").also { check(it == 1L) }
    }

    suspend fun previewRestore(account: String): RestorePreview? {
        requireAccount(account)
        val remote = client.request("cloud_read", emptyMap())
        val revision = remote.getLong("revision")
        if (remote.isNull("library")) {
            check(revision == 0L)
            return null
        }
        require(revision > 0L)
        val library = GuardianCloudRestore.parse(remote.getJSONObject("library"))
        val plan = GuardianCloudRestore.preview(localDatabase.get(account), library)
        check(isCurrent())
        return RestorePreview(account, revision, library, plan)
    }

    /** Called only after explicit account/library restore consent. Resolve only
     * the exact song identifiers in the authenticated cloud snapshot. */
    suspend fun restoreAccountLibrary(account: String): RestorePreview? {
        requireAccount(account, active = true)
        val original = previewRestore(account) ?: return null
        check(original.plan.conflictingPlaylists.isEmpty()) { "Review conflicting playlists before restore" }
        val missing = original.plan.missingTracks
        for (batch in missing.chunked(25)) {
            check(isCurrent() && ownsLibrary(account))
            val songs = com.music.innertube.YouTube.queue(batch).getOrThrow()
            val expected = batch.toSet()
            val resolved = songs.filter { it.id in expected }.distinctBy { it.id }
            localDatabase.get(account).withTransaction {
                check(isCurrent() && ownsLibrary(account))
                resolved.forEach { song ->
                    if (getSongByIdBlocking(song.id) == null) insert(song.toMediaMetadata())
                }
                check(isCurrent() && ownsLibrary(account))
            }
        }
        val current = requireNotNull(previewRestore(account))
        check(current.revision == original.revision && current.library == original.library) {
            "Cloud library changed; review again"
        }
        check(current.plan.ready) { "Some songs are unavailable or conflict with local files" }
        confirmRestore(current, confirmed = true)
        return current
    }

    suspend fun confirmRestore(approved: RestorePreview, confirmed: Boolean) {
        require(confirmed && approved.plan.ready)
        requireAccount(approved.account, active = true)
        val remote = client.request("cloud_read", emptyMap())
        check(remote.getLong("revision") == approved.revision && !remote.isNull("library"))
        val library = GuardianCloudRestore.parse(remote.getJSONObject("library"))
        check(library == approved.library && isCurrent()) { "Backup changed; preview again" }
        GuardianCloudRestore.apply(localDatabase.get(approved.account), library, approved.plan, confirmed = true,
            stillCurrent = { isCurrent() && ownsLibrary(approved.account) })
    }

    private fun convert(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> value.keys().asSequence().associateWith { convert(value.get(it)) }
        is JSONArray -> List(value.length()) { convert(value.get(it)) }
        is String, is Boolean, is Int, is Long -> value
        else -> throw IllegalArgumentException("Invalid backup metadata")
    }
    private fun remoteBody(remote: JSONObject): Map<String, Any?> =
        remote.getJSONObject("library").let { obj -> obj.keys().asSequence().associateWith { convert(obj.get(it)) } }

    /** Explicit reviewed replacement. Automatic sync remains additive-only. */
    suspend fun previewUpdate(account: String): UpdatePreview {
        requireAccount(account, active = true)
        val remote = client.request("cloud_read", emptyMap())
        val revision = remote.getLong("revision")
        require(revision > 0L && !remote.isNull("library"))
        val existing = remoteBody(remote)
        val remoteMetadata = CloudMetadata.parse(existing)
        // Preserve validated remote preferences unchanged during a music-only update.
        // The device preferences are shared; do not upload or apply them automatically.
        val rawPreferences = requireNotNull(existing["preferences"] as? Map<*, *>)
        val remotePreferences = rawPreferences.entries.associate { (key, value) ->
            requireNotNull(key as? String) to value
        }
        val local = GuardianCloudSnapshot.capture(localDatabase.get(account), preferences = remotePreferences)
        val localMetadata = CloudMetadata.parse(local.body)
        check(local.excludedEntries == 0) { "Unsupported local entries prevent a complete replacement" }
        check(localMetadata.digest() != remoteMetadata.digest()) { "Backup already current" }
        val changes = CloudLibraryChange.compare(existing, local.body)
        check(isCurrent() && ownsLibrary(account))
        return UpdatePreview(account, revision, remoteMetadata.digest(), local, changes)
    }

    suspend fun confirmUpdate(approved: UpdatePreview, confirmed: Boolean): Long {
        require(confirmed)
        val current = previewUpdate(approved.account)
        check(current == approved && isCurrent() && ownsLibrary(approved.account)) {
            "Library or backup changed; preview again"
        }
        // This is a user-reviewed replacement; ordinary cloud_write is additive-only.
        val response = client.request("cloud_replace_reviewed",
            mapOf("revision" to approved.revision, "library" to approved.local.body))
        check(isCurrent() && ownsLibrary(approved.account))
        return response.getLong("revision").also { check(it == approved.revision + 1) }
    }

    data class ClearPreview(val account: String, val revision: Long, val digest: String,
        val favorites: Int, val playlists: Int)

    /** Read authenticated remote metadata independently of local ownership.
     * This operation never reads or modifies another account's local library. */
    private suspend fun requireRemoteAccount(account: String) {
        require(account.matches(Regex("[a-f0-9]{32}")))
        check(isCurrent()) { "Account changed" }
        val status = client.request("status", emptyMap())
        check(isCurrent() && status.getString("account") == account) { "Account changed" }
    }

    suspend fun previewClear(account: String): ClearPreview? {
        requireRemoteAccount(account)
        val remote = client.request("cloud_read", emptyMap())
        check(isCurrent())
        val revision = remote.getLong("revision")
        if (remote.isNull("library")) {
            check(revision == 0L)
            return null
        }
        require(revision in 1 until Long.MAX_VALUE)
        val snapshot = CloudRemoteData.inspect(revision, remoteBody(remote))
        return ClearPreview(account, revision, snapshot.digest, snapshot.favorites, snapshot.playlists)
    }

    suspend fun confirmClear(approved: ClearPreview, confirmed: Boolean): Long {
        require(confirmed)
        check(previewClear(approved.account) == approved && isCurrent()) { "Backup changed; review again" }
        val response = client.request("cloud_clear", mapOf("revision" to approved.revision))
        check(isCurrent())
        return response.getLong("revision").also { check(it == approved.revision + 1) }
    }

    /** Export only the authenticated remote snapshot; no recovery material,
     * device identity, OAuth credentials or local paths. */
    private suspend fun exportRemote(account: String): ByteArray {
        requireRemoteAccount(account)
        val remote = client.request("cloud_read", emptyMap())
        check(isCurrent())
        val revision = remote.getLong("revision")
        check(revision > 0L && !remote.isNull("library"))
        return CloudRemoteData.inspect(revision, remoteBody(remote)).json.toByteArray(Charsets.UTF_8)
    }

    suspend fun writeRemoteExport(account: String, destination: android.net.Uri) {
        require(destination.scheme == "content")
        val bytes = exportRemote(account)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            check(isCurrent()) { "Account changed" }
            val stream = requireNotNull(app.contentResolver.openOutputStream(destination, "w"))
            stream.use {
                check(isCurrent()) { "Account changed" }
                it.write(bytes)
                it.flush()
            }
        }
    }

    data class PreferencePreview(val account: String, val revision: Long, val digest: String,
        val local: GuardianPlaybackPreferences.Saved, val remote: GuardianPlaybackPreferences.Saved?)

    private suspend fun savedPlayback(account: String): GuardianPlaybackPreferences.Saved {
        val prefs = localSettings.get(account).data.first()
        return GuardianPlaybackPreferences.capture(prefs[RepeatModeKey] ?: 0, prefs[ShuffleModeKey] ?: false)
    }

    private fun prefsOf(body: Map<String, Any?>): Map<String, Any?> =
        requireNotNull(body["preferences"] as? Map<*, *>).entries.associate { (key, value) ->
            requireNotNull(key as? String) to value
        }

    suspend fun previewPreferences(account: String): PreferencePreview {
        requireAccount(account, active = true)
        val remote = client.request("cloud_read", emptyMap())
        val revision = remote.getLong("revision")
        require(revision > 0L && !remote.isNull("library")) { "Create a library backup first" }
        val body = remoteBody(remote)
        val digest = CloudMetadata.parse(body).digest()
        val local = savedPlayback(account)
        check(isCurrent() && ownsLibrary(account))
        return PreferencePreview(account, revision, digest, local,
            GuardianPlaybackPreferences.read(prefsOf(body)))
    }

    suspend fun savePreferences(approved: PreferencePreview, confirmed: Boolean): Long {
        require(confirmed)
        check(previewPreferences(approved.account) == approved) { "Settings or backup changed; preview again" }
        val remote = client.request("cloud_read", emptyMap())
        check(remote.getLong("revision") == approved.revision && !remote.isNull("library"))
        val body = remoteBody(remote)
        check(CloudMetadata.parse(body).digest() == approved.digest)
        val next = body + ("preferences" to GuardianPlaybackPreferences.merge(prefsOf(body), approved.local))
        CloudMetadata.parse(next)
        check(isCurrent() && ownsLibrary(approved.account) && savedPlayback(approved.account) == approved.local)
        val response = client.request("cloud_write", mapOf("revision" to approved.revision, "library" to next))
        check(isCurrent() && ownsLibrary(approved.account))
        return response.getLong("revision").also { check(it == approved.revision + 1) }
    }

    suspend fun restorePreferences(approved: PreferencePreview, confirmed: Boolean) {
        require(confirmed)
        val remote = requireNotNull(approved.remote)
        check(previewPreferences(approved.account) == approved) { "Settings or backup changed; preview again" }
        localSettings.get(approved.account).edit { prefs ->
            check(isCurrent() && ownsLibrary(approved.account))
            check(GuardianPlaybackPreferences.capture(prefs[RepeatModeKey] ?: 0, prefs[ShuffleModeKey] ?: false) == approved.local)
            prefs[RepeatModeKey] = remote.repeatMode()
            prefs[ShuffleModeKey] = remote.shuffle
            prefs[RememberShuffleAndRepeatKey] = true
            check(isCurrent() && ownsLibrary(approved.account))
        }
    }

    /** Opt-in only after an exact, fully eligible local/remote match.
     * No implicit initial upload, restore, deletion or preference changes. */
    override suspend fun prepareAutomatic(account: String): CloudSyncPolicy.Baseline {
        requireAccount(account, active = true)
        val remote = client.request("cloud_read", emptyMap())
        val revision = remote.getLong("revision")
        if (revision == 0L && remote.isNull("library")) {
            // This entry point is called only after the user explicitly enables sync.
            val initial = GuardianCloudSnapshot.capture(localDatabase.get(account))
            check(initial.excludedEntries == 0 && isCurrent() && ownsLibrary(account)) {
                "Review unsupported local entries before first synchronization"
            }
            val digest = CloudMetadata.parse(initial.body).digest()
            check(GuardianCloudSnapshot.capture(localDatabase.get(account)) == initial && isCurrent() && ownsLibrary(account))
            val reply = client.request("cloud_write", mapOf("revision" to 0L, "library" to initial.body))
            check(reply.getLong("revision") == 1L && isCurrent() && ownsLibrary(account))
            return CloudSyncPolicy.Baseline(account, 1L, digest)
        }
        require(revision in 1 until Long.MAX_VALUE && !remote.isNull("library")) { "Review a manual backup first" }
        val body = remoteBody(remote)
        val digest = CloudMetadata.parse(body).digest()
        val local = GuardianCloudSnapshot.capture(localDatabase.get(account), preferences = prefsOf(body))
        check(local.excludedEntries == 0 && CloudMetadata.parse(local.body).digest() == digest) {
            "Local and cloud libraries must match before enabling sync"
        }
        check(isCurrent() && ownsLibrary(account))
        return CloudSyncPolicy.Baseline(account, revision, digest)
    }

    override suspend fun automaticPass(account: String, baseline: CloudSyncPolicy.Baseline): CloudSyncPolicy.Baseline {
        requireAccount(account, active = true)
        check(baseline.account == account)
        val remote = client.request("cloud_read", emptyMap())
        val revision = remote.getLong("revision")
        require(revision in 1 until Long.MAX_VALUE && !remote.isNull("library"))
        val body = remoteBody(remote)
        val local = GuardianCloudSnapshot.capture(localDatabase.get(account), preferences = prefsOf(body))
        // Do not automatically publish a destructive snapshot. Local edits which
        // remove or replace metadata require a separate explicit review.
        val remoteDigest = CloudMetadata.parse(body).digest()
        val localDigest = CloudMetadata.parse(local.body).digest()
        check(isCurrent() && ownsLibrary(account))
        return when (AccountLibrarySyncPolicy.decide(baseline, revision, remoteDigest,
            localDigest, local.excludedEntries, CloudMetadata.parse(local.body).additiveTo(CloudMetadata.parse(body)))) {
            AccountLibrarySyncPolicy.Action.CURRENT -> baseline
            AccountLibrarySyncPolicy.Action.ALREADY_SAVED ->
                CloudSyncPolicy.Baseline(account, revision, remoteDigest)
            AccountLibrarySyncPolicy.Action.UPLOAD -> {
                check(GuardianCloudSnapshot.capture(localDatabase.get(account), preferences = prefsOf(body)) == local)
                check(isCurrent() && ownsLibrary(account))
                val response = client.request("cloud_write", mapOf("revision" to revision, "library" to local.body))
                check(isCurrent() && ownsLibrary(account))
                check(response.getLong("revision") == revision + 1)
                CloudSyncPolicy.Baseline(account, revision + 1, localDigest)
            }
            AccountLibrarySyncPolicy.Action.REVIEW -> error("Library changed; manual review required")
        }
    }
}
