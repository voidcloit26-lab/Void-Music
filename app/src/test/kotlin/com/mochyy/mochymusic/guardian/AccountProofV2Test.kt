package com.mochyy.mochymusic.guardian

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AccountProofV2Test {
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
        assertEquals(
            """{"library":{"favorites":[],"playlists":[],"preferences":{"theme":"system"}},"revision":7}""",
            AccountProofV2.canonicalBody("cloud_replace_reviewed", body)
        )
    }
    @Test
    fun profileNameUsesCanonicalRevisionBody() {
        val body = mapOf<String, Any?>("revision" to 0L, "display_name" to "VOID Listener")
        assertEquals(
            """{"display_name":"VOID Listener","revision":0}""",
            AccountProofV2.canonicalBody("profile_name_write", body)
        )
    }

    @Test
    fun profileNameRejectsUntrimmedOrOversizedValues() {
        assertFailsWith<IllegalArgumentException> {
            AccountProofV2.canonicalBody("profile_name_write",
                mapOf("revision" to 0L, "display_name" to " VOID "))
        }
        assertFailsWith<IllegalArgumentException> {
            AccountProofV2.canonicalBody("profile_name_write",
                mapOf("revision" to 0L, "display_name" to "A".repeat(33)))
        }
    }

}
