package com.mochyy.mochymusic.guardian

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.UUID

/** Unmounted enrollment candidate. Never replaces an existing device identity. */
internal object GuardianAttestationCandidate {
    private const val Prefix = "void_attestation_pending_v1_"
    private val aliasPattern = Regex("void_attestation_pending_v1_[a-f0-9]{32}")

    internal class PendingKey internal constructor(
        val alias: String,
        val certificateChain: List<String>,
        val publicKeySha256: String
    )

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** Call only with a fresh, authenticated, server-issued 32-byte challenge. */
    @Synchronized
    fun create(challenge: ByteArray): PendingKey {
        require(challenge.size == 32)
        val alias = Prefix + UUID.randomUUID().toString().replace("-", "")
        val ks = store()
        check(!ks.containsAlias(alias))
        try {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setAttestationChallenge(challenge.copyOf())
                    .build()
            )
            val keyPair = generator.generateKeyPair()
            val chain = requireNotNull(store().getCertificateChain(alias))
            require(chain.size in 2..8)
            val der = chain.map { it.encoded.also { bytes -> require(bytes.size in 1..16384) } }
            require(der.sumOf { it.size } <= 65536)
            require(chain.first().publicKey.encoded.contentEquals(keyPair.public.encoded))
            val fingerprint = MessageDigest.getInstance("SHA-256").digest(keyPair.public.encoded)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            return PendingKey(alias, der.map { Base64.encodeToString(it, Base64.NO_WRAP) }, fingerprint)
        } catch (e: Exception) {
            // Only the brand-new candidate may be removed. The active key is untouched.
            runCatching { store().deleteEntry(alias) }
            throw IllegalStateException("Attestation candidate unavailable", e)
        }
    }

    /** Explicit abandonment only, before any future promotion of a candidate. */
    @Synchronized
    fun abandon(pending: PendingKey) {
        require(aliasPattern.matches(pending.alias))
        store().deleteEntry(pending.alias)
    }
}
