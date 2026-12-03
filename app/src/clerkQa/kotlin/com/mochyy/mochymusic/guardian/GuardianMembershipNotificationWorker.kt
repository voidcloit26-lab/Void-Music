package com.mochyy.mochymusic.guardian

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.clerk.api.Clerk
import com.mochyy.mochymusic.BuildConfig
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.constants.OfflineModeKey
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.utils.OfflineMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Best-effort, network-constrained reminders. Does not authorize playback or alter membership. */
class GuardianMembershipNotificationWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        if (!GuardianGate.v2Enforced || !GuardianOfficialClient.allowed(app) ||
            OfflineMode.isOn || !GuardianMembershipNotifications.permitted(app)) return Result.success()
        val ticket = GuardianMembershipNotifications.snapshot(app) ?: return Result.success()
        return try {
            if (!onlineAllowed(app)) return Result.success()
            withContext(Dispatchers.Main) { ClerkQaBridge.initialize(app) }
            if (withTimeoutOrNull(20_000L) { Clerk.isInitialized.first { it } } != true)
                return Result.success()
            if (!onlineAllowed(app) || !GuardianMembershipNotifications.current(app, ticket)) return Result.success()
            val client = GuardianAccountClient(BuildConfig.VOID_V2_ACCOUNT_ORIGIN,
                { ClerkQaBridge.currentSession() }, ticket.subject, ticket.session,
                operationAllowed = { !OfflineMode.isOn && GuardianMembershipNotifications.permitted(app) &&
                    GuardianMembershipNotifications.current(app, ticket) })
            val status = client.request("status", emptyMap())
            if (onlineAllowed(app)) GuardianMembershipNotifications.deliver(app, ticket, status)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A stale session, offline device or server outage is never evidence of expiry.
            Result.success()
        }
    }

    /** App settings initialize asynchronously on a WorkManager cold start.
     * Read the persisted non-secret setting before authentication and status work.
     * If settings are unavailable, defer to the next scheduled run. */
    private suspend fun onlineAllowed(app: Context): Boolean {
        if (OfflineMode.isOn) return false
        val savedOffline = withTimeoutOrNull(5_000L) {
            app.dataStore.data.first()[OfflineModeKey] ?: false
        }
        return MembershipNotificationPolicy.networkAllowed(savedOffline, OfflineMode.isOn)
    }
}

internal object GuardianMembershipNotifications {
    private const val WorkName = "void_membership_expiry_v1"
    private const val Channel = "void_membership_reminders"
    private const val NoticeId = 61092
    private val lock = Any()
    data class Ticket(val subject: String, val session: String, val account: String, val generation: String)
    private fun prefs(context: Context) = context.getSharedPreferences("void_membership_reminder_v1", Context.MODE_PRIVATE)
    private fun manager(context: Context) = requireNotNull(context.getSystemService(NotificationManager::class.java))
    private fun sameSession(subject: String, session: String) =
        Clerk.isInitialized.value && Clerk.userFlow.value?.id == subject && Clerk.session?.id == session

    fun permitted(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < 26 || manager(context).getNotificationChannel(Channel)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun snapshot(context: Context): Ticket? = synchronized(lock) {
        val p = prefs(context)
        Ticket(p.getString("subject", "").orEmpty(), p.getString("session", "").orEmpty(),
            p.getString("account", "").orEmpty(), p.getString("generation", "").orEmpty()).takeIf {
            it.generation.isNotEmpty() && it.subject.matches(Regex("user_[A-Za-z0-9]{1,120}")) &&
                it.session.matches(Regex("sess_[A-Za-z0-9]{1,120}")) && it.account.matches(Regex("[a-f0-9]{32}"))
        }
    }

    fun current(context: Context, ticket: Ticket): Boolean = synchronized(lock) {
        snapshot(context) == ticket && sameSession(ticket.subject, ticket.session)
    }

    /** Only a current authenticated session can register a reminder. No token is persisted. */
    fun ensure(context: Context, subject: String, session: String, account: String) = synchronized(lock) {
        if (!GuardianGate.v2Enforced || !sameSession(subject, session) ||
            !account.matches(Regex("[a-f0-9]{32}"))) return@synchronized
        val old = snapshot(context)
        if (old == null || old.subject != subject || old.session != session || old.account != account) {
            manager(context).cancel(NoticeId)
            if (!prefs(context).edit().clear().putString("subject", subject).putString("session", session)
                .putString("account", account).putString("generation", UUID.randomUUID().toString()).commit()) return@synchronized
        }
        val work = PeriodicWorkRequestBuilder<GuardianMembershipNotificationWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WorkName, ExistingPeriodicWorkPolicy.KEEP, work)
    }

    /** New authoritative UI status fences any older background request and clears stale alerts on renewal. */
    fun observe(context: Context, subject: String, session: String, status: JSONObject) = synchronized(lock) {
        val account = status.optString("account")
        if (!sameSession(subject, session) || !account.matches(Regex("[a-f0-9]{32}"))) return@synchronized
        ensure(context, subject, session, account)
        val old = snapshot(context) ?: return@synchronized
        if (old.subject != subject || old.session != session || old.account != account) return@synchronized
        val p = prefs(context)
        val expiry = status.optJSONObject("membership")?.optLong("expires_at", 0L) ?: 0L
        val state = status.optString("status")
        val previousExpiry = p.getLong("expiry", 0L)
        val edit = p.edit().putString("generation", UUID.randomUUID().toString()).putLong("expiry", expiry)
        if (previousExpiry != expiry) edit.remove("last")
        if (previousExpiry != expiry || state !in setOf("active", "expired")) manager(context).cancel(NoticeId)
        edit.commit()
    }

    fun cancel(context: Context) = synchronized(lock) {
        prefs(context).edit().clear().commit()
        manager(context).cancel(NoticeId)
        WorkManager.getInstance(context).cancelUniqueWork(WorkName)
    }

    fun deliver(context: Context, ticket: Ticket, status: JSONObject) = synchronized(lock) {
        if (!current(context, ticket) || status.optString("account") != ticket.account ||
            OfflineMode.isOn || !permitted(context)) return@synchronized
        val membership = status.optJSONObject("membership")
        val expiry = membership?.optLong("expires_at", 0L)?.takeIf { it in 1..253402300799L }
        val now = status.optLong("server_time", 0L)
        val state = status.optString("status")
        val p = prefs(context)
        val sameExpiry = p.getLong("expiry", 0L) == (expiry ?: 0L)
        if (!sameExpiry || state !in setOf("active", "expired")) manager(context).cancel(NoticeId)
        val previous = if (sameExpiry) p.getInt("last", 0) else 0
        val bit = MembershipNotificationPolicy.milestone(expiry, now, state)
        val message = MembershipNotificationPolicy.message(bit)
        if (message == null || !MembershipNotificationPolicy.pending(previous, bit)) {
            if (!sameExpiry) p.edit().putLong("expiry", expiry ?: 0L).remove("last").commit()
            return@synchronized
        }
        if (Build.VERSION.SDK_INT >= 26) manager(context).createNotificationChannel(
            NotificationChannel(Channel, "Membership reminders", NotificationManager.IMPORTANCE_DEFAULT))
        if (!permitted(context) || !current(context, ticket)) return@synchronized
        val intent = Intent(context, ClerkQaActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val pending = PendingIntent.getActivity(context, NoticeId, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, Channel)
            .setSmallIcon(R.drawable.notification).setContentTitle("VOID Music")
            .setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pending).setAutoCancel(true).setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build()
        // Commit before posting: process death may suppress a reminder, but cannot duplicate it.
        if (p.edit().putLong("expiry", expiry ?: 0L).putInt("last", bit).commit())
            manager(context).notify(NoticeId, notification)
    }
}
