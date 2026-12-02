package com.mochyy.mochymusic.guardian

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Independent opt-in album/artist backup, scheduled only after a successful
 * membership refresh. No new timers, no automatic restore, no history upload.
 * Never persist credentials or a second account's consent. */
internal object GuardianExtendedAutoSync {
    enum class Status { DISABLED, ENABLED, SYNCING, REVIEW_REQUIRED }
    private data class Config(val account: String, val baseline: CloudSyncPolicy.Baseline,
                              val cloud: GuardianExtendedLibraryCloud, val current: () -> Boolean,
                              val app: Context)
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow(Status.DISABLED)
    val status = state.asStateFlow()
    private var configuration: Config? = null
    private var generation = 0L
    // Do not release an in-flight preparation merely because consent changes.
    private var preparing = false
    private var job: Job? = null

    fun ticket(): Long = synchronized(lock) { generation }

    suspend fun enable(context: Context, account: String, cloud: GuardianExtendedLibraryCloud,
                       approved: GuardianExtendedLibraryCloud.Remote, current: () -> Boolean,
                       ticket: Long): Boolean = withContext(Dispatchers.IO) {
        if (!reserveStart(context, account, current, ticket)) return@withContext false
        try {
            val baseline = cloud.prepareAutomatic(account, approved)
            install(context, account, cloud, baseline, current, ticket)
        } finally {
            synchronized(lock) { preparing = false }
        }
    }

    suspend fun resume(context: Context, account: String, cloud: GuardianExtendedLibraryCloud,
                       current: () -> Boolean, ticket: Long): Boolean = withContext(Dispatchers.IO) {
        if (!reserveStart(context, account, current, ticket)) return@withContext false
        try {
            val baseline = GuardianSyncConsent.read(context, account, extended = true) ?: return@withContext false
            install(context, account, cloud, baseline, current, ticket)
        } finally {
            synchronized(lock) { preparing = false }
        }
    }

    private fun reserveStart(context: Context, account: String, current: () -> Boolean, ticket: Long): Boolean =
        synchronized(lock) {
            if (ticket != generation || preparing || configuration != null || job?.isCompleted == false ||
                !current() || !GuardianSyncConsent.owns(context, account)) return@synchronized false
            preparing = true
            true
        }

    private fun install(context: Context, account: String, cloud: GuardianExtendedLibraryCloud,
                        baseline: CloudSyncPolicy.Baseline, current: () -> Boolean, ticket: Long): Boolean =
        synchronized(lock) {
            if (ticket != generation || configuration != null || job?.isCompleted == false || !current()) return@synchronized false
            check(baseline.account == account)
            GuardianSyncConsent.write(context, baseline, extended = true)
            configuration = Config(account, baseline, cloud, current, context.applicationContext)
            state.value = Status.ENABLED
            true
        }

    // Invalidate generation before clearing persisted consent; a stale write
    // response may not recreate consent after cancellation.
    fun disable(context: Context, forget: Boolean, account: String? = null) = synchronized(lock) {
        if (forget && (account == null || !GuardianSyncConsent.owns(context, account))) return@synchronized
        generation++
        configuration = null
        job?.cancel()
        if (forget) GuardianSyncConsent.clear(context, requireNotNull(account), extended = true)
        state.value = Status.DISABLED
    }

    fun schedule(account: String) = synchronized(lock) {
        val selected = configuration ?: return@synchronized
        if (selected.account != account || job?.isCompleted == false) return@synchronized
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                check(selected.current())
                val updated = selected.cloud.automaticPass(account, selected.baseline)
                synchronized(lock) {
                    if (configuration === selected) {
                        if (selected.current()) {
                            check(updated.account == account && (updated == selected.baseline ||
                                updated.revision == selected.baseline.revision + 1))
                            GuardianSyncConsent.write(selected.app, updated, extended = true)
                            configuration = selected.copy(baseline = updated)
                            state.value = Status.ENABLED
                        } else {
                            configuration = null
                            state.value = Status.DISABLED
                        }
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                synchronized(lock) {
                    if (configuration === selected) {
                        val retryable = e is java.io.IOException ||
                            (e is GuardianAccountClient.RequestFailed && (e.status == 401 || e.status == 429 || e.status in 500..599))
                        if (retryable && selected.current()) state.value = Status.ENABLED
                        else {
                            configuration = null
                            GuardianSyncConsent.clear(selected.app, selected.account, extended = true)
                            state.value = Status.REVIEW_REQUIRED
                        }
                    }
                }
            }
        }
        job = next
        state.value = Status.SYNCING
        next.start()
    }
}
