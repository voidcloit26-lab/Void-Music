package com.mochyy.mochymusic.guardian

import org.junit.Test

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
        check(
            AccountProofV2.canonicalBody("cloud_replace_reviewed", body) ==
                """{"library":{"favorites":[],"playlists":[],"preferences":{"theme":"system"}},"revision":7}"""
        )
    }
}
