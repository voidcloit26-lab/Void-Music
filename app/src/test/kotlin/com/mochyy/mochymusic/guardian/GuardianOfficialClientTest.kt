package com.mochyy.mochymusic.guardian

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardianOfficialClientTest {
    private val official = "775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84"
    @Test fun acceptsOnlyOfficialCurrentSigner() {
        assertTrue(GuardianOfficialClient.matches("online.voidbot.music", listOf(official)))
        assertFalse(GuardianOfficialClient.matches("online.voidbot.music", listOf("0".repeat(64))))
        assertFalse(GuardianOfficialClient.matches("online.voidbot.music", emptyList()))
    }

    @Test fun rejectsRenamedAndMultipleSignerPackages() {
        assertFalse(GuardianOfficialClient.matches("example.clone", listOf(official)))
        assertFalse(GuardianOfficialClient.matches("online.voidbot.music", listOf(official, "0".repeat(64))))
        assertFalse(GuardianOfficialClient.matches("online.voidbot.music", listOf(official, official)))
    }
}
