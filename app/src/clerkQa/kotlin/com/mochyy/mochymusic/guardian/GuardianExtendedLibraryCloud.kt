package com.mochyy.mochymusic.guardian

import com.mochyy.mochymusic.db.MusicDatabase
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/** Explicit, reviewed extended-metadata requests. No automatic upload or
 * restore. Keep this adapter separate from V2 automatic playlist backup. */
internal class GuardianExtendedLibraryCloud(
    database: () -> MusicDatabase,
    private val client: GuardianAccountClient,
    private val ownsLibrary: (String) -> Boolean,
    private val isCurrent: () -> Boolean,
) {
    constructor(database: MusicDatabase, client: GuardianAccountClient,
                ownsLibrary: (String) -> Boolean, isCurrent: () -> Boolean) :
        this({ database }, client, ownsLibrary, isCurrent)

    private val localDatabase = OwnerStorageAccess(ownsLibrary, isCurrent, database)
    data class Remote(val account: String, val revision: Long, val snapshot: ExtendedLibraryV1.Snapshot?)
    data class WritePreview(val remote: Remote, val local: GuardianExtendedLibrarySnapshot.Preview,
                            val includesHistory: Boolean, val outgoing: ExtendedLibraryV1.Snapshot)
    enum class ClearScope { HISTORY_ONLY, ALL_EXTENDED_METADATA }
    data class ClearPreview(val remote: Remote, val scope: ClearScope)

    private suspend fun requireAccount(account: String, active: Boolean = false, local: Boolean = false) {
        require(account.matches(Regex("[a-f0-9]{32}")))
        check(isCurrent() && (!local || ownsLibrary(account)))
        val status = client.request("status", emptyMap())
        check(isCurrent() && status.getString("account") == account && (!local || ownsLibrary(account)))
        if (active) check(status.getString("status") == "active")
    }

    private fun convert(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is JSONObject -> value.keys().asSequence().associateWith { convert(value.get(it)) }
        is JSONArray -> List(value.length()) { convert(value.get(it)) }
        is String, is Boolean, is Int, is Long -> value
        else -> error("Invalid extended metadata")
    }

    private suspend fun read(account: String): Remote {
        val response = client.request("extended_read", emptyMap())
        check(isCurrent())
        require(response.keys().asSequence().toSet() == setOf("revision", "library"))
        val revision = response.getLong("revision")
        require(revision in 0 until Long.MAX_VALUE)
        check(response.isNull("library") == (revision == 0L))
        val snapshot = if (revision == 0L) null else {
            val body = response.getJSONObject("library")
            ExtendedLibraryV1.parse(body.keys().asSequence().associateWith { convert(body.get(it)) })
        }
        return Remote(account, revision, snapshot)
    }

    suspend fun inspect(account: String): Remote {
        requireAccount(account)
        return read(account)
    }

    /** Explicit metadata-only export to a user-selected Android document.
     * A revision change requires a new export preview; never write credentials. */
    suspend fun writeExport(context: android.content.Context, destination: android.net.Uri, approved: Remote) {
        require(destination.scheme == "content")
        require(approved.snapshot != null)
        val remote = inspect(approved.account)
        check(remote == approved && isCurrent()) { "Cloud data changed; review again" }
        val json = JSONObject().put("format", "void-extended-library-v1")
            .put("revision", remote.revision)
            .put("library", JSONObject(ExtendedLibraryV1.body(requireNotNull(remote.snapshot))))
        val bytes = json.toString().toByteArray(Charsets.UTF_8)
        require(bytes.size <= 600 * 1024)
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            check(isCurrent())
            val stream = requireNotNull(context.contentResolver.openOutputStream(destination, "wt"))
            stream.use {
                check(isCurrent())
                it.write(bytes)
                it.flush()
            }
            check(isCurrent())
        }
    }

    suspend fun prepareAutomatic(account: String, approved: Remote): CloudSyncPolicy.Baseline {
        requireAccount(account, active = true, local = true)
        val remote = read(account)
        check(remote == approved && remote.snapshot != null && remote.revision > 0)
        val local = GuardianExtendedLibrarySnapshot.capture(localDatabase.get(account), false) {
            isCurrent() && ownsLibrary(account)
        }.snapshot
        val baseline = CloudSyncPolicy.Baseline(account, remote.revision,
            ExtendedAutomaticSyncPolicy.digest(remote.snapshot))
        check(ExtendedAutomaticSyncPolicy.additions(account, baseline, remote.revision, remote.snapshot, local) == null) {
            "Review and save current library before enabling automatic backup"
        }
        check(isCurrent() && ownsLibrary(account))
        return baseline
    }

    suspend fun automaticPass(account: String, baseline: CloudSyncPolicy.Baseline): CloudSyncPolicy.Baseline {
        requireAccount(account, active = true, local = true)
        val remote = read(account)
        val snapshot = requireNotNull(remote.snapshot)
        val active = { isCurrent() && ownsLibrary(account) }
        val local = GuardianExtendedLibrarySnapshot.capture(localDatabase.get(account), false, active)
        val decision = ExtendedAutomaticSyncPolicy.additions(account, baseline, remote.revision, snapshot, local.snapshot)
            ?: return baseline
        check(active() && GuardianExtendedLibrarySnapshot.capture(localDatabase.get(account), false, active) == local && active())
        val result = client.request("extended_write", mapOf(
            "revision" to baseline.revision, "library" to ExtendedLibraryV1.body(decision.outgoing)))
        check(active() && result.keys().asSequence().toSet() == setOf("revision"))
        check(result.getLong("revision") == baseline.revision + 1)
        return CloudSyncPolicy.Baseline(account, baseline.revision + 1, ExtendedAutomaticSyncPolicy.digest(decision.expected))
    }

    suspend fun previewWrite(account: String, includeHistory: Boolean): WritePreview {
        requireAccount(account, active = true, local = true)
        val remote = read(account)
        val local = GuardianExtendedLibrarySnapshot.capture(localDatabase.get(account), includeHistory) {
            isCurrent() && ownsLibrary(account)
        }
        // Save additions only; omitted private files cannot erase remote data.
        // The server preserves previous history if the outgoing history is null.
        val outgoing = ExtendedLibraryV1.merge(remote.snapshot, local.snapshot)
        check(isCurrent() && ownsLibrary(account))
        val body = ExtendedLibraryV1.body(outgoing)
        AccountProofV2.canonicalBody("extended_write", mapOf("revision" to remote.revision, "library" to body))
        return WritePreview(remote, local, includeHistory, outgoing)
    }

    suspend fun confirmWrite(approved: WritePreview, confirmed: Boolean): Long {
        require(confirmed)
        val account = approved.remote.account
        check(previewWrite(account, approved.includesHistory) == approved) { "Library changed; review again" }
        check(isCurrent() && ownsLibrary(account))
        val response = client.request("extended_write", mapOf(
            "revision" to approved.remote.revision,
            "library" to ExtendedLibraryV1.body(approved.outgoing)))
        check(isCurrent() && ownsLibrary(account))
        require(response.keys().asSequence().toSet() == setOf("revision"))
        return response.getLong("revision").also {
            check(it > 0 && it in approved.remote.revision..(approved.remote.revision + 1))
        }
    }

    suspend fun prepareHistoryAutomatic(account: String, approved: Remote): CloudSyncPolicy.Baseline {
        requireAccount(account, active = true, local = true)
        val remote = read(account)
        check(remote == approved && remote.revision > 0L && remote.snapshot?.history != null) {
            "Save and review a listening-history backup before enabling automatic history sync"
        }
        val local = GuardianExtendedLibrarySnapshot.capture(localDatabase.get(account), true) {
            isCurrent() && ownsLibrary(account)
        }
        // Validate the full account history union before consent is persisted.
        ExtendedHistorySyncPolicy.mergeForUpload(requireNotNull(remote.snapshot), local.snapshot)
        check(isCurrent() && ownsLibrary(account))
        return CloudSyncPolicy.Baseline(account, remote.revision,
            ExtendedAutomaticSyncPolicy.digest(requireNotNull(remote.snapshot)))
    }

    /** One bounded background pass: append local events, then restore at most
     * 250 missing events and 100 distinct song records to this installation. */
    suspend fun automaticHistoryPass(
        account: String,
        baseline: CloudSyncPolicy.Baseline,
    ): CloudSyncPolicy.Baseline {
        requireAccount(account, active = true, local = true)
        require(baseline.account == account && baseline.revision > 0L)
        val active = { isCurrent() && ownsLibrary(account) }
        var remote = read(account)
        repeat(3) {
            check(active())
            val cloudSnapshot = remote.snapshot
            check(remote.revision > 0L && cloudSnapshot?.history != null) {
                "Cloud listening history is empty or was cleared; review before syncing again"
            }
            val local = GuardianExtendedLibrarySnapshot.capture(localDatabase.get(account), true, active)
            val merged = ExtendedHistorySyncPolicy.mergeForUpload(cloudSnapshot, local.snapshot)
            if (merged != cloudSnapshot) {
                try {
                    val result = client.request("extended_write", mapOf(
                        "revision" to remote.revision,
                        "library" to ExtendedLibraryV1.body(merged),
                    ))
                    check(active())
                    require(result.keys().asSequence().toSet() == setOf("revision"))
                    val writtenRevision = result.getLong("revision")
                    check(writtenRevision in remote.revision..(remote.revision + 1))
                } catch (e: GuardianAccountClient.RequestFailed) {
                    if (e.status == 409) {
                        remote = read(account)
                        return@repeat
                    }
                    throw e
                }
                remote = read(account)
                check(remote.snapshot?.history != null && active())
            }

            val latestLocal = GuardianExtendedLibrarySnapshot.capture(localDatabase.get(account), true, active)
            val batch = ExtendedHistorySyncPolicy.restoreBatch(requireNotNull(remote.snapshot), latestLocal.snapshot)
            if (!batch.history.isNullOrEmpty()) {
                val database = localDatabase.get(account)
                val plan = GuardianExtendedLibraryRestore.preview(database, batch, true, active)
                check(plan.ready) { "Some history records conflict with private or unavailable local music" }
                var cloudChangedDuringRestore = false
                try {
                    GuardianExtendedLibraryRestore.apply(
                        database, batch, true, plan, active
                    ) {
                        requireAccount(account, active = true, local = true)
                        val latest = read(account)
                        cloudChangedDuringRestore = latest != remote
                        !cloudChangedDuringRestore && active()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (cloudChangedDuringRestore && active()) {
                        remote = read(account)
                        return@repeat
                    }
                    throw e
                }
            }
            check(active())
            val finalRemote = read(account)
            check(finalRemote.snapshot?.history != null)
            return CloudSyncPolicy.Baseline(account, finalRemote.revision,
                ExtendedAutomaticSyncPolicy.digest(requireNotNull(finalRemote.snapshot)))
        }
        throw IllegalStateException("Cloud history changed repeatedly; review before syncing again")
    }

    data class RestorePreview(val remote: Remote, val includeHistory: Boolean,
                              val plan: ExtendedLibraryRestorePlan.Plan)

    suspend fun previewRestore(account: String, includeHistory: Boolean): RestorePreview? {
        requireAccount(account, active = true, local = true)
        val remote = read(account)
        val snapshot = remote.snapshot ?: return null
        val current = { isCurrent() && ownsLibrary(account) }
        return RestorePreview(remote, includeHistory,
            GuardianExtendedLibraryRestore.preview(localDatabase.get(account), snapshot, includeHistory, current))
    }

    suspend fun confirmRestore(approved: RestorePreview, confirmed: Boolean) {
        require(confirmed && approved.plan.ready)
        val account = approved.remote.account
        requireAccount(account, active = true, local = true)
        val current = { isCurrent() && ownsLibrary(account) }
        check(read(account) == approved.remote && current()) { "Cloud metadata changed; review again" }
        GuardianExtendedLibraryRestore.apply(localDatabase.get(account), requireNotNull(approved.remote.snapshot),
            approved.includeHistory, approved.plan, current) {
            requireAccount(account, active = true, local = true)
            read(account) == approved.remote && current()
        }
    }

    suspend fun previewClear(account: String, scope: ClearScope): ClearPreview? {
        val remote = inspect(account)
        if (remote.snapshot == null) return null
        if (scope == ClearScope.HISTORY_ONLY && remote.snapshot.history == null) return null
        return ClearPreview(remote, scope)
    }

    suspend fun confirmClear(approved: ClearPreview, confirmed: Boolean): Long {
        require(confirmed)
        check(previewClear(approved.remote.account, approved.scope) == approved && isCurrent()) {
            "Cloud metadata changed; review again"
        }
        val action = when (approved.scope) {
            ClearScope.HISTORY_ONLY -> "extended_history_clear"
            ClearScope.ALL_EXTENDED_METADATA -> "extended_clear"
        }
        val response = client.request(action, mapOf("revision" to approved.remote.revision))
        check(isCurrent())
        require(response.keys().asSequence().toSet() == setOf("revision"))
        return response.getLong("revision").also { check(it == approved.remote.revision + 1) }
    }
}
