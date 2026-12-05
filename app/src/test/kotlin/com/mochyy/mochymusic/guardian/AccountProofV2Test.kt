package com.mochyy.mochymusic.guardian

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
