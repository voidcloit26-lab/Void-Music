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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import java.io.IOException

/** Separate, explicit opt-in for append-only listening-history upload and restore. */
internal object GuardianHistoryAutoSync {
    enum class Status { DISABLED, ENABLED, SYNCING, REVIEW_REQUIRED }

    private data class Config(
        val account: String,
        val baseline: CloudSyncPolicy.Baseline,
        val cloud: GuardianExtendedLibraryCloud,
        val current: () -> Boolean,
        val app: Context,
    )

    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow(Status.DISABLED)
    val status = state.asStateFlow()
    private var configuration: Config? = null
    private var generation = 0L
    private var preparing = false
    private var pending = false
    private var job: Job? = null
    private var observer: Job? = null

    fun ticket(): Long = synchronized(lock) { generation }

    fun watch(account: String, changes: Flow<Set<String>>, current: () -> Boolean) = synchronized(lock) {
        observer?.cancel()
        observer = scope.launch {
            changes.collectLatest {
                delay(5_000L)
                if (current()) schedule(account)
            }
        }
    }

    suspend fun enable(
        context: Context,
        account: String,
        cloud: GuardianExtendedLibraryCloud,
        approved: GuardianExtendedLibraryCloud.Remote,
        current: () -> Boolean,
        ticket: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!reserveStart(context, account, current, ticket)) return@withContext false
        try {
            val baseline = cloud.prepareHistoryAutomatic(account, approved)
            install(context, account, cloud, baseline, current, ticket)
        } finally {
            synchronized(lock) { preparing = false }
        }
    }

    suspend fun resume(
        context: Context,
        account: String,
        cloud: GuardianExtendedLibraryCloud,
        current: () -> Boolean,
        ticket: Long,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!reserveStart(context, account, current, ticket)) return@withContext false
        try {
            val baseline = GuardianSyncConsent.read(context, account, history = true)
                ?: return@withContext false
            install(context, account, cloud, baseline, current, ticket)
        } finally {
            synchronized(lock) { preparing = false }
        }
    }

    private fun reserveStart(
        context: Context,
        account: String,
        current: () -> Boolean,
        ticket: Long,
    ): Boolean = synchronized(lock) {
        if (ticket != generation || preparing || configuration != null || job?.isCompleted == false ||
            !current() || !GuardianSyncConsent.owns(context, account)
        ) return@synchronized false
        preparing = true
        true
    }

    private fun install(
        context: Context,
        account: String,
        cloud: GuardianExtendedLibraryCloud,
        baseline: CloudSyncPolicy.Baseline,
        current: () -> Boolean,
        ticket: Long,
    ): Boolean = synchronized(lock) {
        if (ticket != generation || configuration != null || job?.isCompleted == false || !current()) {
            return@synchronized false
        }
        check(baseline.account == account && baseline.revision > 0L)
        GuardianSyncConsent.write(context, baseline, history = true)
        configuration = Config(account, baseline, cloud, current, context.applicationContext)
        state.value = Status.ENABLED
        true
    }

    fun disable(context: Context, forget: Boolean, account: String? = null) = synchronized(lock) {
        if (forget && (account == null || !GuardianSyncConsent.owns(context, account))) return@synchronized
        generation++
        configuration = null
        observer?.cancel()
        observer = null
        pending = false
        job?.cancel()
        if (forget) GuardianSyncConsent.clear(context, requireNotNull(account), history = true)
        state.value = Status.DISABLED
    }

    fun schedule(account: String): Unit = synchronized(lock) {
        val selected = configuration ?: return@synchronized
        if (selected.account != account) return@synchronized
        if (job?.isCompleted == false) {
            pending = true
            return@synchronized
        }
        pending = false
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                check(selected.current())
                val updated = selected.cloud.automaticHistoryPass(account, selected.baseline)
                synchronized(lock) {
                    if (configuration === selected) {
                        if (selected.current()) {
                            check(updated.account == account && updated.revision > 0L)
                            GuardianSyncConsent.write(selected.app, updated, history = true)
                            configuration = selected.copy(baseline = updated)
                            state.value = Status.ENABLED
                        } else {
                            configuration = null
                            state.value = Status.DISABLED
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(lock) {
                    if (configuration === selected) {
                        val retryable = e is IOException ||
                            (e is GuardianAccountClient.RequestFailed &&
                                (e.status == 401 || e.status == 429 || e.status in 500..599))
                        if (retryable && selected.current()) {
                            state.value = Status.ENABLED
                        } else {
                            configuration = null
                            observer?.cancel()
                            observer = null
                            pending = false
                            GuardianSyncConsent.clear(selected.app, selected.account, history = true)
                            state.value = Status.REVIEW_REQUIRED
                        }
                    }
                }
            }
        }
        job = next
        next.invokeOnCompletion {
            val runAgain: Boolean = synchronized(lock) {
                if (configuration === selected && pending && selected.current()) {
                    pending = false
                    true
                } else {
                    pending = false
                    false
                }
            }
            if (runAgain) schedule(account)
        }
        state.value = Status.SYNCING
        next.start()
    }
}
