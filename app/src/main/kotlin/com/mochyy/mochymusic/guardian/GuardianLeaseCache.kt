package com.mochyy.mochymusic.guardian

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.PublicKey
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Opt-in V2 lease cache. Not a playback gate yet. The caller may save only a
 * fresh response obtained by a successful authenticated lease request.
 * Requires online refresh after reboot; never uses adjustable wall time.
 */
internal class GuardianLeaseCache(context: Context, private val publicKey: PublicKey,
                                  private val namespace: String = "qa",
                                  private val deviceScope: AccountDeviceScope? = null) {
    private val app = context.applicationContext
    private val isGate = namespace != "qa"
    init {
        if (deviceScope == null) require(namespace in setOf("qa", "gate"))
        else require(namespace == deviceScope.leaseNamespace && isGate)
    }

    private fun requireBinding(account: String, binding: SessionBinding?) {
        require(isGate == (binding != null))
        if (deviceScope != null) {
            deviceScope.requireAccount(account)
            deviceScope.requireSubject(requireNotNull(binding).subject)
        }
    }
    private val storage = AtomicFile(File(app.noBackupFilesDir, "guardian_v2_lease_$namespace"))
    private val alias = "void_guardian_lease_cache_v2_$namespace"
    data class Anchor(val elapsedMs: Long, val boot: Int)
    data class SessionBinding(val account: String, val subject: String, val session: String)
    private data class Memo(val binding: SessionBinding, val installedAt: Long, val window: VerifiedLeaseWindow)
    private var memo: Memo? = null

    @Suppress("DEPRECATION")
    private fun installedAt(): Long = app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime

    fun anchor(): Anchor = Anchor(SystemClock.elapsedRealtime(),
        Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)).also {
        require(it.boot >= 0)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build())
        }.generateKey()
    }

    private fun encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    private fun decode(value: String): ByteArray {
        require(value.length in 1..8192 && value.matches(Regex("[A-Za-z0-9_-]+")))
        return Base64.decode(value, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP).also {
            require(encode(it) == value)
        }
    }

    @Synchronized
    fun saveFresh(payload: ByteArray, signature: ByteArray, account: String,
                  serverEpoch: Long, requestStart: Anchor, binding: SessionBinding? = null): Boolean = runCatching {
        memo = null
        requireBinding(account, binding)
        if (binding != null) {
            require(binding.account == account && Regex("user_[A-Za-z0-9]{1,120}").matches(binding.subject) &&
                Regex("sess_[A-Za-z0-9]{1,120}").matches(binding.session))
        }
        val now = anchor()
        val trustedNow = LeaseClock.now(serverEpoch, requestStart.elapsedMs, requestStart.boot, now.elapsedMs, now.boot)
        val lease = SignedGuardianPolicy.lease(payload, signature, publicKey, account,
            DeviceEntitlement.fingerprint(deviceScope), trustedNow, serverEpoch)
        // The authenticated response's signed issuance time must be the anchor.
        require(lease.issuedAt == serverEpoch)
        val body = JSONObject().put("payload", encode(payload)).put("signature", encode(signature))
            .put("epoch", serverEpoch).put("elapsed", requestStart.elapsedMs).put("boot", requestStart.boot)
        if (binding != null) body.put("account", binding.account).put("subject", binding.subject)
            .put("session", binding.session).put("installed_at", installedAt())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key())
        }
        require(cipher.iv.size == 12)
        val bytes = cipher.iv + cipher.doFinal(body.toString().toByteArray(Charsets.UTF_8))
        val stream = storage.startWrite()
        try {
            stream.write(bytes)
            storage.finishWrite(stream)
        } catch (e: Exception) {
            storage.failWrite(stream)
            throw e
        }
        true
    }.getOrDefault(false)

    private fun readBody(): JSONObject {
        val bytes = storage.openRead().use { input ->
            require(input.channel.size() in 29L..8192L)
            input.readBytes()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0,12)))
        }
        return JSONObject(String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8))
    }

    private fun verify(body: JSONObject, account: String, binding: SessionBinding? = null): Boolean {
        val now = anchor()
        val epoch = body.getLong("epoch")
        val trustedNow = LeaseClock.now(epoch, body.getLong("elapsed"), body.getInt("boot"),
            now.elapsedMs, now.boot)
        val lease = SignedGuardianPolicy.lease(decode(body.getString("payload")), decode(body.getString("signature")),
            publicKey, account, DeviceEntitlement.fingerprint(deviceScope), trustedNow, epoch)
        require(lease.issuedAt == epoch)
        if (binding != null && isGate) {
            memo = Memo(binding, body.getLong("installed_at"), VerifiedLeaseWindow(
                epoch, body.getLong("elapsed"), body.getInt("boot"), lease.expiresAt, now.elapsedMs))
        }
        return true
    }

    @Synchronized
    fun active(account: String, binding: SessionBinding? = null): Boolean = runCatching {
        requireBinding(account, binding)
        if (binding != null) {
            require(binding.account == account)
            val cached = memo
            if (cached != null && cached.binding == binding && cached.installedAt == installedAt()) {
                val now = anchor()
                if (cached.window.usable(now.elapsedMs, now.boot)) return@runCatching true
            }
        }
        memo = null
        val body = readBody()
        if (binding != null) require(matches(body, binding))
        verify(body, account, binding)
    }.getOrDefault(false)

    private fun matches(body: JSONObject, binding: SessionBinding): Boolean =
        body.getString("account") == binding.account && body.getString("subject") == binding.subject &&
            body.getString("session") == binding.session && body.getLong("installed_at") == installedAt()

    @Synchronized
    fun restoreAccount(subject: String, session: String): String? = runCatching {
        require(isGate)
        memo = null
        val body = readBody()
        val account = body.getString("account")
        require(Regex("[a-f0-9]{32}").matches(account))
        val binding = SessionBinding(account, subject, session)
        requireBinding(account, binding)
        require(matches(body, binding) && verify(body, account, binding))
        account
    }.getOrNull()

    @Synchronized
    fun clear() { memo = null; storage.delete() }
}
