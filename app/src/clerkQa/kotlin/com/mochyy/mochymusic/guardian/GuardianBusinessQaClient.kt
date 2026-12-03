package com.mochyy.mochymusic.guardian

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** Owner-only QA client. Uses the same Clerk session, not an embedded password. */
internal class GuardianBusinessQaClient(
    private val expectedSubject: String,
    private val expectedSession: String
) {
    private val lock = Mutex()
    val independentMfa = com.mochyy.mochymusic.BuildConfig.VOID_V2_PRODUCTION_ENABLED
    private val ownerSessionGuard = Any()
    private var ownerGeneration = 0L
    private var ownerSession: String? = null

    fun clearOwnerVerification() = synchronized(ownerSessionGuard) {
        ownerSession = null
        ownerGeneration++
        Unit
    }

    suspend fun unlockOwner(code: String) {
        check(independentMfa)
        require(Regex("[0-9]{6}").matches(code))
        request("mfa/unlock", JSONObject().put("code", code))
    }

    suspend fun lockOwner() {
        if (!independentMfa) return
        try { request("mfa/lock") } finally { clearOwnerVerification() }
    }
    @Volatile var denialHint: OwnerMfaHint = OwnerMfaHint.UNKNOWN
        private set

    @Volatile var reverificationRequired: Boolean = false
        private set

    // Read only a bounded, advisory claim from the token just rejected by the
    // server. Never log the token or treat locally decoded claims as trusted.
    private fun hint(action: String, token: String): OwnerMfaHint = runCatching {
        val parts = token.split('.')
        require(parts.size == 3 && parts[1].length <= 8192)
        val payload = android.util.Base64.decode(parts[1],
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        val ages = JSONObject(String(payload, Charsets.UTF_8)).optJSONArray("fva")
        if (ages == null || ages.length() != 2) OwnerMfaHint.UNKNOWN
        else OwnerMfaHint.forAction(action, ages.opt(0), ages.opt(1))
    }.getOrDefault(OwnerMfaHint.UNKNOWN)
    private val origin = com.mochyy.mochymusic.BuildConfig.VOID_V2_BUSINESS_ORIGIN
    private val allowed = setOf("summary","member","price","state","audit","codes/create","codes/list","codes/cancel","codes/cancel_many","codes/history")
    private suspend fun checked(forceRefresh: Boolean = false) = ClerkQaBridge.currentSession(forceRefresh).also {
        check(it.subject == expectedSubject && it.sessionId == expectedSession)
        require(it.token.length in 1..8192 && Regex("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+").matches(it.token))
    }
    /** Public readiness only: wait for an idle host before acquiring the
     * short-lived owner token. Never send credentials to this endpoint. */
    private suspend fun awaitService() {
        var attempt = 0
        while (true) {
            try {
                checkService(attempt)
                return
            } catch (e: GuardianAccountClient.RequestFailed) {
                val pause = GuardianReadinessPolicy.retryDelayMillis(e.status, attempt) ?: throw e
                attempt++
                delay(pause)
            }
        }
    }

    private fun checkService(attempt: Int) {
        val conn = URL("$origin/healthz").openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15000
            conn.readTimeout = GuardianReadinessPolicy.readTimeoutMillis(attempt)
            conn.requestMethod = "GET"
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/json")
            val status = conn.responseCode
            if (status != 200) throw GuardianAccountClient.RequestFailed(status)
            require(conn.contentType?.substringBefore(';')?.trim()?.lowercase() == "application/json")
            val out = ByteArrayOutputStream()
            conn.inputStream.use { input ->
                val buffer = ByteArray(1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(out.size() + n <= 4096)
                    out.write(buffer, 0, n)
                }
            }
            val health = JSONObject(out.toString("UTF-8"))
            when (health.optString("status")) {
                "ready" -> Unit
                "configuration_required" -> throw GuardianAccountClient.RequestFailed(404)
                else -> throw GuardianAccountClient.RequestFailed(503)
            }
        } finally { conn.disconnect() }
    }

    suspend fun request(action: String, data: JSONObject = JSONObject()): JSONObject = lock.withLock {
        withContext(Dispatchers.IO) {
            denialHint = OwnerMfaHint.UNKNOWN
            reverificationRequired = false
            val unlock = independentMfa && action == "mfa/unlock"
            val lockOwner = independentMfa && action == "mfa/lock"
            require(action in allowed || unlock || lockOwner)
            val (generation, ownerToken) = synchronized(ownerSessionGuard) { ownerGeneration to ownerSession }
            if (independentMfa && !unlock && ownerToken == null) {
                reverificationRequired = true
                throw GuardianAccountClient.RequestFailed(403)
            }
            if (action == "summary" || unlock) awaitService()
            // Obtain a new Clerk token after readiness, not an older cached JWT
            // whose factor verification ages may predate the owner step-up.
            val auth = checked(forceRefresh = true)
            val body = data.toString().toByteArray(Charsets.UTF_8)
            require(body.size in 1..4096)
            val conn = URL("$origin/owner/v2/$action").openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.connectTimeout = 15000
                conn.readTimeout = 25000
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.useCaches = false
                conn.setRequestProperty("Authorization", "Bearer ${auth.token}")
                if (independentMfa && !unlock) {
                    conn.setRequestProperty("X-VOID-Owner-Session", checkNotNull(ownerToken))
                }
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "application/json")
                conn.setFixedLengthStreamingMode(body.size)
                conn.outputStream.use { it.write(body) }
                val status = conn.responseCode
                if (status != 200) {
                    if (status == 401 || status == 403) {
                        if (independentMfa) clearOwnerVerification()
                        denialHint = if (independentMfa) OwnerMfaHint.UNKNOWN else hint(action, auth.token)
                        // Only a bounded response from our configured HTTPS owner API.
                        // Never use this advisory signal to grant access or replay a mutation.
                        reverificationRequired = runCatching {
                            require(conn.contentType?.substringBefore(';')?.trim()?.lowercase() == "application/json")
                            val out = ByteArrayOutputStream()
                            conn.errorStream?.use { input ->
                                val buffer = ByteArray(512)
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    require(out.size() + n <= 4096)
                                    out.write(buffer, 0, n)
                                }
                            }
                            JSONObject(out.toString("UTF-8")).optString("error") == "owner_reverification_required"
                        }.getOrDefault(false)
                    }
                    throw GuardianAccountClient.RequestFailed(status)
                }
                require(conn.contentType?.substringBefore(';')?.trim()?.lowercase() == "application/json")
                val out = ByteArrayOutputStream()
                conn.inputStream.use { input ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        require(out.size() + n <= 512*1024)
                        out.write(buffer,0,n)
                    }
                }
                checked()
                val response = JSONObject(out.toString("UTF-8"))
                if (unlock) {
                    val token = response.getString("owner_session")
                    require(Regex("[A-Za-z0-9_-]{43}").matches(token))
                    synchronized(ownerSessionGuard) {
                        check(generation == ownerGeneration)
                        ownerSession = token
                    }
                    // Do not return an owner credential to the UI.
                    JSONObject().put("verified", true)
                } else {
                    if (lockOwner) clearOwnerVerification()
                    response
                }
            } finally { conn.disconnect() }
        }
    }
}
