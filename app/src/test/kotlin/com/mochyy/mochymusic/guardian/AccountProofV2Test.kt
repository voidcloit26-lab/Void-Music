package com.mochyy.mochymusic.guardian

import org.junit.Test

class AccountProofV2Test {
    @Test
    fun addDeviceUsesTheCanonicalEmptyBody() {
        check(AccountProofV2.canonicalBody("add_device", emptyMap()) == "{}")
    }

    @Test
    fun reviewedCloudReplacementUsesTheCanonicalRevisionBody() {
        val body = mapOf<String, Any?>(
            "revision" to 7L,
            "library" to mapOf(
                "favorites" to emptyList<String>(),
                "playlists" to emptyList<Map<String, Any?>>(),
                "preferences" to mapOf("theme" to "system")
            )
        )
        check(
            AccountProofV2.canonicalBody("cloud_replace_reviewed", body) ==
                """{"library":{"favorites":[],"playlists":[],"preferences":{"theme":"system"}},"revision":7}"""
        )
    }
    @Test
    fun profileNameUsesCanonicalRevisionBody() {
        val body = mapOf<String, Any?>("revision" to 0L, "display_name" to "VOID Listener")
        check(AccountProofV2.canonicalBody("profile_name_write", body) ==
            """{"display_name":"VOID Listener","revision":0}""")
    }

    @Test
    fun profileNameRejectsUntrimmedOrOversizedValues() {
        check(runCatching {
            AccountProofV2.canonicalBody("profile_name_write",
                mapOf("revision" to 0L, "display_name" to " VOID "))
        }.isFailure)
        check(runCatching {
            AccountProofV2.canonicalBody("profile_name_write",
                mapOf("revision" to 0L, "display_name" to "A".repeat(33)))
        }.isFailure)
    }
}
