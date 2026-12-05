package com.mochyy.mochymusic.guardian

import android.content.Context
import android.content.Intent
import android.util.Base64
import com.clerk.api.Clerk
import com.mochyy.mochymusic.MainActivity
import com.mochyy.mochymusic.ui.screens.profile.ProfileStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec

/** Explicitly gated staging runtime. No V1 fallback. A process restart requires
 * a restored Clerk session and a valid encrypted device lease. A reboot
 * invalidates the monotonic time anchor and still requires online verification.
 */
internal object GuardianV2Runtime {
    private data class Binding(val subject:String,val session:String,val account:String) {
        fun cached() = GuardianLeaseCache.SessionBinding(account, subject, session)
    }
    @Volatile private var binding: Binding? = null
    private val mutex = Mutex()
    private val stateLock = Any()
    private var generation = 0L
    private val workEpoch = AuthorizedWorkEpoch<Binding>()
    private val flags = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
    private val origin = com.mochyy.mochymusic.BuildConfig.VOID_V2_ACCOUNT_ORIGIN
    private val publicKey = com.mochyy.mochymusic.BuildConfig.VOID_V2_LEASE_PUBLIC_KEY
    private fun decode(s:String,max:Int):ByteArray {
        require(s.length in 1..max && Regex("[A-Za-z0-9_-]+").matches(s))
        return Base64.decode(s,flags).also { require(Base64.encodeToString(it,flags)==s) }
    }
    private var gateCache: GuardianLeaseCache? = null
    private fun cache(context:Context): GuardianLeaseCache = synchronized(stateLock) {
        gateCache ?: GuardianLeaseCache(context.applicationContext, KeyFactory.getInstance("EC")
            .generatePublic(X509EncodedKeySpec(decode(publicKey,256))), "gate").also { gateCache = it }
    }
    private fun current(b:Binding)=Clerk.isInitialized.value &&
        Clerk.userFlow.value?.id==b.subject && Clerk.session?.id==b.session

    fun allowed(context:Context):Boolean = synchronized(stateLock) {
        if (!GuardianOfficialClient.allowed(context)) return@synchronized false
        val b=binding ?: return@synchronized false
        runCatching { current(b) && GuardianLocalLibraryOwner.status(context, b.account) == LocalLibraryBinding.Status.MATCH && cache(context).active(b.account, b.cached()) }.getOrDefault(false)
    }

    /** Restore only an existing, verified, session-bound same-install lease.
     * Never claim an unowned library or issue a new lease during local restore. */
    suspend fun restore(context: Context, subject: String, session: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!GuardianOfficialClient.allowed(context)) return@withContext false
            val restored = synchronized(stateLock) {
                if (!Clerk.isInitialized.value || Clerk.userFlow.value?.id != subject || Clerk.session?.id != session)
                    return@synchronized null
                val account = runCatching { cache(context).restoreAccount(subject, session) }.getOrNull() ?: return@synchronized null
                val candidate = Binding(subject, session, account)
                if (!current(candidate) || GuardianLocalLibraryOwner.status(context, account) != LocalLibraryBinding.Status.MATCH)
                    return@synchronized null
                binding = candidate
                workEpoch.publish(candidate)
                candidate
            } ?: return@withContext false
            GuardianGate.changed()
            val app = context.applicationContext
            if (binding == restored && allowed(app)) runCatching {
                GuardianMembershipNotifications.ensure(app, restored.subject, restored.session, restored.account)
            }
            // Optional cloud work must never delay the returning user's entry.
            val syncTicket = GuardianAutomaticSync.ticket()
            (app as com.mochyy.mochymusic.App).applicationScope.launch(Dispatchers.IO) {
                if (binding == restored && allowed(app)) {
                    launch(Dispatchers.IO) {
                        if (binding == restored && allowed(app)) {
                            val localName = ProfileStore.currentName(app)
                            syncProfileName(app, localName, explicitSave = false)
                        }
                    }
                    resumeAutomaticSync(app, restored, syncTicket)
                }
            }
            allowed(context)
        }
    }

    /** Returns an internal account ID only for the current authorized session. */
    fun authorizedAccount(context: Context): String? = synchronized(stateLock) {
        if (allowed(context)) binding?.account else null
    }

    fun authorizedWorkTicket(context: Context): Any? = synchronized(stateLock) {
        if (allowed(context)) workEpoch.current() else null
    }

    /**
     * Synchronize the editable app profile name after account authorization.
     * A pending offline edit is uploaded only if its base revision is still current;
     * otherwise the cloud value is recorded for explicit user review.
     */
    suspend fun syncProfileName(context: Context, localName: String, explicitSave: Boolean): Boolean =
        withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val b = synchronized(stateLock) {
                binding?.takeIf { allowed(app) && current(it) }
            } ?: return@withContext false
            val active = { binding == b && current(b) && allowed(app) }
            val client = GuardianAccountClient(
                origin,
                { ClerkQaBridge.currentSession() },
                b.subject,
                b.session,
                operationAllowed = active,
            )
            try {
                val remote = client.request("profile_name_read", emptyMap())
                check(active()) { "Profile sync authorization changed" }
                val revision = remote.getLong("revision")
                val cloudName = remote.opt("display_name").let {
                    if (it == null || it == JSONObject.NULL) null else it as? String
                }?.takeIf { it.isNotBlank() }

                var savedAccount = ProfileStore.syncAccount(app)
                if (explicitSave && savedAccount != null && savedAccount != b.account) {
                    // A deliberate save after switching accounts adopts the
                    // current remote revision, not the previous account's revision.
                    ProfileStore.bindPendingEditToAccount(app, b.account, revision)
                    savedAccount = b.account
                }
                val localBelongsToAccount = ProfileNameSyncPolicy.localNameBelongsToAccount(savedAccount, b.account)
                if (!localBelongsToAccount) ProfileStore.clearCloudConflict(app)
                if (!localBelongsToAccount && cloudName == null && !explicitSave) {
                    // Never seed a new account from the previous account's local name.
                    return@withContext false
                }
                val effectiveLocalName = if (localBelongsToAccount || explicitSave) localName else ""
                val pending = (localBelongsToAccount || explicitSave) && ProfileStore.hasPendingSync(app)
                val baseRevision = if (savedAccount == b.account) ProfileStore.pendingBaseRevision(app) else revision
                when (val decision = ProfileNameSyncPolicy.decide(
                    localName = effectiveLocalName,
                    pendingLocalEdit = pending,
                    baseRevision = baseRevision,
                    cloudRevision = revision,
                    cloudName = cloudName,
                    explicitSave = explicitSave,
                )) {
                    is ProfileNameSyncPolicy.Decision.Upload -> {
                        val saved = client.request(
                            "profile_name_write",
                            mapOf("revision" to decision.expectedRevision, "display_name" to effectiveLocalName),
                        )
                        check(active()) { "Profile sync authorization changed" }
                        ProfileStore.markCloudSynced(app, b.account, saved.getLong("revision"), effectiveLocalName)
                    }
                    is ProfileNameSyncPolicy.Decision.ApplyCloud ->
                        ProfileStore.applyCloudName(app, b.account, decision.name, decision.revision)
                    is ProfileNameSyncPolicy.Decision.Conflict -> {
                        if (decision.remoteName != null) {
                            ProfileStore.recordCloudConflict(app, decision.remoteName, revision)
                        }
                        return@withContext false
                    }
                    is ProfileNameSyncPolicy.Decision.MarkSynced ->
                        ProfileStore.markCloudSynced(app, b.account, decision.revision)
                }
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: GuardianAccountClient.RequestFailed) {
                if (e.status == 409 && active()) {
                    try {
                        val latest = client.request("profile_name_read", emptyMap())
                        val latestRevision = latest.getLong("revision")
                        val latestName = latest.opt("display_name").let {
                            if (it == null || it == JSONObject.NULL) null else it as? String
                        }?.takeIf { it.isNotBlank() }
                        if (latestName != null && active()) {
                            ProfileStore.recordCloudConflict(app, latestName, latestRevision)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // Keep the durable local pending edit; the next account refresh retries.
                    }
                }
                false
            } catch (_: Exception) {
                false
            }
        }

    suspend fun keepLocalProfileName(context: Context, localName: String): Boolean = withContext(Dispatchers.IO) {
        val normalizedName = ProfileNameSyncPolicy.normalizeName(localName)
        val app = context.applicationContext
        val b = synchronized(stateLock) {
            binding?.takeIf { allowed(app) && current(it) }
        } ?: return@withContext false
        val active = { binding == b && current(b) && allowed(app) }
        val client = GuardianAccountClient(
            origin,
            { ClerkQaBridge.currentSession() },
            b.subject,
            b.session,
            operationAllowed = active,
        )
        try {
            val remote = client.request("profile_name_read", emptyMap())
            check(active()) { "Profile sync authorization changed" }
            val saved = client.request(
                "profile_name_write",
                mapOf("revision" to remote.getLong("revision"), "display_name" to normalizedName),
            )
            check(active()) { "Profile sync authorization changed" }
            ProfileStore.markCloudSynced(app, b.account, saved.getLong("revision"), normalizedName)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    suspend fun acceptCloudProfileName(context: Context): Boolean = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val b = synchronized(stateLock) {
            binding?.takeIf { allowed(app) && current(it) }
        } ?: return@withContext false
        val active = { binding == b && current(b) && allowed(app) }
        val client = GuardianAccountClient(
            origin,
            { ClerkQaBridge.currentSession() },
            b.subject,
            b.session,
            operationAllowed = active,
        )
        try {
            val remote = client.request("profile_name_read", emptyMap())
            check(active()) { "Profile sync authorization changed" }
            val revision = remote.getLong("revision")
            val name = remote.opt("display_name").let {
                if (it == null || it == JSONObject.NULL) null else it as? String
            }?.takeIf { it.isNotBlank() } ?: return@withContext false
            ProfileStore.applyCloudName(app, b.account, name, revision)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }

    private fun revokeLocked(context: Context) {
        generation++
        binding = null
        workEpoch.revoke()
        runCatching { cache(context).clear() }
    }

    fun clear(context: Context) {
        synchronized(stateLock) { revokeLocked(context) }
        GuardianGate.changed()
        GuardianAutomaticSync.disable()
        GuardianExtendedAutoSync.disable(context.applicationContext, forget = false)
        GuardianHistoryAutoSync.disable(context.applicationContext, forget = false)
    }

    /** Recheck under the same lock as lease publication so a stale observer
     * cannot revoke a freshly authorized session. Never hold stateLock while
     * cancelling sync, whose session predicate also acquires stateLock. */
    fun clearIfLocked(context: Context): Boolean {
        synchronized(stateLock) {
            if (allowed(context)) return false
            revokeLocked(context)
        }
        GuardianGate.changed()
        GuardianAutomaticSync.disable()
        GuardianExtendedAutoSync.disable(context.applicationContext, forget = false)
        GuardianHistoryAutoSync.disable(context.applicationContext, forget = false)
        return true
    }

    suspend fun authorize(context: Context, client: GuardianAccountClient, account: String,
                          confirmLocalLibrary: Boolean = false): Boolean =
        authorizeInternal(context, client, account, confirmLocalLibrary, null)

    private data class RefreshAttempt(val binding: Binding, val generation: Long)

    private fun sameAttempt(attempt: RefreshAttempt): Boolean =
        GuardianRefreshFence.matches(attempt.binding, attempt.generation, binding, generation)

    private suspend fun authorizeInternal(context: Context, client: GuardianAccountClient, account: String,
                                          confirmLocalLibrary: Boolean, refresh: RefreshAttempt?): Boolean =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                if (!GuardianOfficialClient.allowed(context)) return@withContext false
                val startGeneration = synchronized(stateLock) {
                    if (refresh != null && !sameAttempt(refresh)) null else generation
                } ?: return@withContext false
                var attempted: Binding? = null
                try {
                    val initial=ClerkQaBridge.currentSession()
                    val b=Binding(initial.subject,initial.sessionId,account)
                    attempted = b
                    if (refresh != null && b != refresh.binding) return@withContext false
                    if (!synchronized(stateLock) {
                        generation == startGeneration && current(b) &&
                            (refresh == null || sameAttempt(refresh))
                    }) return@withContext false
                    require(Regex("[a-f0-9]{32}").matches(account))
                    if (!LocalLibraryBinding.canUse(GuardianLocalLibraryOwner.status(context, account), confirmLocalLibrary)) return@withContext false
                    // The signed lease endpoint already resolves the authenticated
                    // account, checks device ownership and active membership.
                    // Verifying its signed account/device/expiry is authoritative;
                    // a duplicate status challenge + execution only adds latency.
                    val lease=cache(context)
                    val anchor=lease.anchor()
                    val reply=try {
                        GuardianStableUpdate.lease(context,client)
                    } catch (e: GuardianAccountClient.RequestFailed) {
                        // A short-lived token or proof challenge can expire while
                        // the request is in flight. Only retry this read-like
                        // lease operation; never retry activation or mutations.
                        if (!GuardianRefreshPolicy.retryOnce(e.status)) throw e
                        delay(350L)
                        check(synchronized(stateLock) { generation == startGeneration && current(b) })
                        GuardianStableUpdate.lease(context,client)
                    }
                    val payload=decode(reply.getString("payload"),4096)
                    val sig=decode(reply.getString("signature"),128)
                    val epoch=JSONObject(String(payload,Charsets.US_ASCII)).getLong("issued_at")
                    val saved=synchronized(stateLock) {
                        if (generation != startGeneration || !current(b) ||
                            (refresh != null && !sameAttempt(refresh))) return@synchronized false
                        if(!lease.saveFresh(payload,sig,account,epoch,anchor,b.cached())) return@synchronized false
                        if (!lease.active(account,b.cached()) || !GuardianLocalLibraryOwner.claim(context, account, confirmLocalLibrary)) {
                            lease.clear(); return@synchronized false
                        }
                        binding=b
                        workEpoch.publish(b)
                        true
                    }
                    if(saved) {
                        GuardianGate.changed()
                        val app = context.applicationContext
                        if (refresh == null && binding == b && allowed(app)) runCatching {
                            GuardianMembershipNotifications.ensure(app, b.subject, b.session, b.account)
                        }
                        val syncTicket = GuardianAutomaticSync.ticket()
                        (app as com.mochyy.mochymusic.App).applicationScope.launch(Dispatchers.IO) {
                            if (binding == b && allowed(app)) {
                                launch(Dispatchers.IO) {
                                    if (binding == b && allowed(app)) {
                                        val localName = ProfileStore.currentName(app)
                                        syncProfileName(app, localName, explicitSave = false)
                                    }
                                }
                                resumeAutomaticSync(app, b, syncTicket)
                            }
                        }
                    }
                    saved
                } catch(e:CancellationException){throw e}
                catch(e:GuardianAccountClient.RequestFailed){
                    if(GuardianRefreshPolicy.invalidateLease(e.status)) {
                        val invalidated = synchronized(stateLock) {
                            val requested = attempted
                            if (generation != startGeneration || requested == null || !current(requested) ||
                                (refresh != null && !sameAttempt(refresh)) ||
                                (binding != null && binding != requested)) false
                            else { revokeLocked(context); true }
                        }
                        if (invalidated) {
                            GuardianGate.changed()
                            GuardianAutomaticSync.disable()
                            GuardianExtendedAutoSync.disable(context.applicationContext, forget = false)
                            GuardianHistoryAutoSync.disable(context.applicationContext, forget = false)
                        }
                    }
                    false
                } catch(_:Exception){false}
            }
        }

    suspend fun refresh(context:Context):Boolean {
        val attempt = synchronized(stateLock) {
            binding?.let { RefreshAttempt(it, generation) }
        } ?: return false
        val b = attempt.binding
        if (!current(b)) {
            clearStaleRefresh(context, attempt)
            return false
        }
        val client=GuardianAccountClient(origin,{ClerkQaBridge.currentSession()},b.subject,b.session)
        val refreshed = authorizeInternal(context, client, b.account, false, attempt)
        if (refreshed && allowed(context)) {
            GuardianAutomaticSync.schedule(b.account)
            val app = context.applicationContext
            val ticket = GuardianExtendedAutoSync.ticket()
            (app as com.mochyy.mochymusic.App).applicationScope.launch(Dispatchers.IO) {
                if (binding == b && allowed(app)) {
                    if (GuardianExtendedAutoSync.status.value == GuardianExtendedAutoSync.Status.DISABLED) {
                        try {
                            GuardianExtendedAutoSync.resume(app, b.account, extendedCloud(app, b, ticket),
                                { binding == b && allowed(app) }, ticket)
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { /* Optional backup must not interrupt playback. */ }
                    }
                    GuardianExtendedAutoSync.schedule(b.account)
                    resumeHistorySync(app, b)
                    GuardianHistoryAutoSync.schedule(b.account)
                }
            }
        } else clearStaleRefresh(context, attempt)
        return refreshed
    }

    /** A queued refresh from an old binding may not clear a newer authorization. */
    private fun clearStaleRefresh(context: Context, attempt: RefreshAttempt) {
        val revoked = synchronized(stateLock) {
            if (!sameAttempt(attempt) || allowed(context)) false
            else { revokeLocked(context); true }
        }
        if (revoked) {
            GuardianGate.changed()
            GuardianAutomaticSync.disable()
            GuardianExtendedAutoSync.disable(context.applicationContext, forget = false)
            GuardianHistoryAutoSync.disable(context.applicationContext, forget = false)
        }
    }

    private fun extendedCloud(app: Context, b: Binding, syncTicket: Long): GuardianExtendedLibraryCloud {
        val active = { GuardianExtendedAutoSync.ticket() == syncTicket && binding == b && current(b) && allowed(app) }
        val client = GuardianAccountClient(origin, { ClerkQaBridge.currentSession() }, b.subject, b.session,
            operationAllowed = active)
        return GuardianExtendedLibraryCloud({ (app as com.mochyy.mochymusic.App).musicDatabase }, client,
            ownsLibrary = { id -> GuardianLocalLibraryOwner.status(app, id) == LocalLibraryBinding.Status.MATCH },
            isCurrent = active)
    }

    private fun historyCloud(app: Context, b: Binding, syncTicket: Long): GuardianExtendedLibraryCloud {
        val active = { GuardianHistoryAutoSync.ticket() == syncTicket && binding == b && current(b) && allowed(app) }
        val client = GuardianAccountClient(origin, { ClerkQaBridge.currentSession() }, b.subject, b.session,
            operationAllowed = active)
        return GuardianExtendedLibraryCloud({ (app as com.mochyy.mochymusic.App).musicDatabase }, client,
            ownsLibrary = { id -> GuardianLocalLibraryOwner.status(app, id) == LocalLibraryBinding.Status.MATCH },
            isCurrent = active)
    }

    suspend fun enableHistorySync(context: Context, account: String,
                                  approved: GuardianExtendedLibraryCloud.Remote): Boolean {
        val app = context.applicationContext
        val b = binding ?: return false
        if (b.account != account || !allowed(app)) return false
        val ticket = GuardianHistoryAutoSync.ticket()
        val enabled = GuardianHistoryAutoSync.enable(app, account, historyCloud(app, b, ticket), approved,
            { binding == b && allowed(app) }, ticket)
        if (enabled) {
            GuardianHistoryAutoSync.watch(account, (app as com.mochyy.mochymusic.App).musicDatabase.historyChanges()) {
                binding == b && allowed(app)
            }
            GuardianHistoryAutoSync.schedule(account)
        }
        return enabled
    }

    fun disableHistorySync(context: Context, account: String) {
        if (!GuardianSyncConsent.owns(context, account)) return
        GuardianHistoryAutoSync.disable(context.applicationContext, forget = true, account = account)
    }

    private suspend fun resumeHistorySync(context: Context, b: Binding) {
        if (GuardianHistoryAutoSync.status.value != GuardianHistoryAutoSync.Status.DISABLED) return
        val ticket = GuardianHistoryAutoSync.ticket()
        try {
            val app = context.applicationContext
            val resumed = GuardianHistoryAutoSync.resume(
                app, b.account, historyCloud(app, b, ticket),
                { binding == b && allowed(app) }, ticket
            )
            if (resumed) {
                GuardianHistoryAutoSync.watch(b.account, (app as com.mochyy.mochymusic.App).musicDatabase.historyChanges()) {
                    binding == b && allowed(app)
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Optional history sync must never block playback startup. */ }
    }

    suspend fun enableExtendedSync(context: Context, account: String,
                                   approved: GuardianExtendedLibraryCloud.Remote): Boolean {
        val app = context.applicationContext
        val b = binding ?: return false
        if (b.account != account || !allowed(app)) return false
        val ticket = GuardianExtendedAutoSync.ticket()
        return GuardianExtendedAutoSync.enable(app, account, extendedCloud(app, b, ticket), approved,
            { binding == b && allowed(app) }, ticket)
    }

    private suspend fun resumeAutomaticSync(context: Context, b: Binding, syncTicket: Long) {
        if (GuardianAutomaticSync.status.value == GuardianAutomaticSync.Status.DISABLED) {
            val baseline = GuardianSyncConsent.read(context, b.account)
            if (baseline != null) {
                try {
                    configureAutomaticSync(context, b, baseline, syncTicket)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* Playback never depends on optional synchronization. */ }
            }
        }
        resumeHistorySync(context, b)
        GuardianHistoryAutoSync.schedule(b.account)
    }

    fun disableAutomaticSync(context: Context, account: String) {
        if (!GuardianSyncConsent.owns(context, account)) return
        GuardianAutomaticSync.disable { GuardianSyncConsent.clear(context.applicationContext, account) }
    }

    suspend fun enableAutomaticSync(context: Context, account: String): Boolean {
        val syncTicket = GuardianAutomaticSync.ticket()
        return withContext(Dispatchers.IO) {
            val app = context.applicationContext
            val b = binding ?: return@withContext false
            if (b.account != account || !allowed(app)) return@withContext false
            configureAutomaticSync(app, b, null, syncTicket)
        }
    }

    private suspend fun configureAutomaticSync(app: Context, b: Binding, baseline: CloudSyncPolicy.Baseline?, syncTicket: Long): Boolean {
        val active = { GuardianAutomaticSync.ticket() == syncTicket && binding == b && current(b) && allowed(app) }
        val client = GuardianAccountClient(origin, { ClerkQaBridge.currentSession() }, b.subject, b.session,
            operationAllowed = active)
        val database = (app as com.mochyy.mochymusic.App).musicDatabase
        val cloud = GuardianQaCloud(app, database, client,
            ownsLibrary = { id -> GuardianLocalLibraryOwner.status(app, id) == LocalLibraryBinding.Status.MATCH },
            isCurrent = active)
        val enabled = GuardianAutomaticSync.enable(b.account, cloud, active, resume = baseline,
            onBaseline = { GuardianSyncConsent.write(app, it) },
            onReview = { GuardianSyncConsent.clear(app, b.account) }, changes = database.libraryChanges(),
            expectedGeneration = syncTicket)
        if (enabled) GuardianAutomaticSync.schedule(b.account)
        return enabled
    }

    fun openMusic(context:Context): Boolean {
        if(!allowed(context)) return false
        context.startActivity(Intent(context,MainActivity::class.java).apply {
            action=Intent.ACTION_MAIN
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        (context as? android.app.Activity)?.finish()
        return true
    }
}
