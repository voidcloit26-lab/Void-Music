package com.mochyy.mochymusic.guardian

import java.security.MessageDigest

/** Automatic backup is additive, never includes local listening history,
 * and stops for review after any external revision change (including clear).
 * A lost acknowledgement also requires review rather than guessing. */
internal object ExtendedAutomaticSyncPolicy {
    fun digest(snapshot: ExtendedLibraryV1.Snapshot): String {
        val bytes = AccountProofV2.canonicalBody("extended_write",
            mapOf("revision" to 0L, "library" to ExtendedLibraryV1.body(snapshot)))
            .toByteArray(Charsets.US_ASCII)
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    data class Decision(val outgoing: ExtendedLibraryV1.Snapshot, val expected: ExtendedLibraryV1.Snapshot)
    fun additions(account: String, baseline: CloudSyncPolicy.Baseline, revision: Long,
                  remote: ExtendedLibraryV1.Snapshot, local: ExtendedLibraryV1.Snapshot): Decision? {
        require(account.matches(Regex("[a-f0-9]{32}")) && baseline.account == account)
        require(revision in 1 until Long.MAX_VALUE && revision == baseline.revision &&
            digest(remote) == baseline.digest) { "Cloud changed; review required" }
        require(local.history == null) { "Automatic backup never captures history" }
        val outgoing = ExtendedLibraryV1.merge(remote, local)
        val expected = outgoing.copy(history = remote.history)
        if (expected == ExtendedLibraryV1.normalize(remote)) return null
        // Server retains existing history when request history is null. Validate
        // combined stored size conservatively, including the canonical envelope.
        require(AccountProofV2.canonicalBody("extended_write", mapOf("revision" to revision,
            "library" to ExtendedLibraryV1.body(expected))).length <= 512 * 1024)
        return Decision(outgoing, expected)
    }
}
