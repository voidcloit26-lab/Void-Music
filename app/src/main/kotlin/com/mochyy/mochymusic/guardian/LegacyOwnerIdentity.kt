package com.mochyy.mochymusic.guardian

import java.security.MessageDigest

/** Local routing evidence recorded only after verified owner authorization.
 * Contains a domain-separated subject digest, never a token or recovery code.
 * This record is not an entitlement and cannot authorize storage or enrollment. */
internal class LegacyOwnerIdentity private constructor(
    val account: String,
    private val subjectDigest: String,
) {
    fun matchesSubject(subject: String): Boolean = subjectDigest == digest(subject)
    fun encode(): String = "v1\n$account\n$subjectDigest"

    companion object {
        private val accountPattern = Regex("[a-f0-9]{32}")
        private val digestPattern = Regex("[a-f0-9]{64}")
        private val subjectPattern = Regex("user_[A-Za-z0-9]{1,120}")
        const val EncodedSize = 100

        private fun digest(subject: String): String {
            require(subjectPattern.matches(subject))
            return MessageDigest.getInstance("SHA-256")
                .digest("VOID-legacy-owner-subject-v1:$subject".toByteArray(Charsets.US_ASCII))
                .joinToString("") { "%02x".format(it.toInt() and 255) }
        }

        fun fromVerified(account: String, subject: String): LegacyOwnerIdentity {
            require(accountPattern.matches(account))
            return LegacyOwnerIdentity(account, digest(subject))
        }

        fun decode(raw: String, persistedOwner: String): LegacyOwnerIdentity {
            require(accountPattern.matches(persistedOwner) && raw.length == EncodedSize)
            val fields = raw.split('\n')
            require(fields.size == 3 && fields[0] == "v1" && fields[1] == persistedOwner &&
                digestPattern.matches(fields[2]))
            return LegacyOwnerIdentity(fields[1], fields[2])
        }
    }
}
