package com.mochyy.mochymusic.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRecoveryPolicyTest {
    @Test fun retryOnlyCurrentAuthorizedRequestedTrack() {
        assertTrue(NetworkRecoveryPolicy.sameRequestedTrack("song", "song", true, true))
        assertFalse(NetworkRecoveryPolicy.sameRequestedTrack(null, null, true, true))
        assertFalse(NetworkRecoveryPolicy.sameRequestedTrack("song", "other", true, true))
        assertFalse(NetworkRecoveryPolicy.sameRequestedTrack("song", "song", false, true))
        assertFalse(NetworkRecoveryPolicy.sameRequestedTrack("song", "song", true, false))
    }

    @Test fun localMediaNeverWaitsForInternet() {
        for (error in listOf(false, true))
            for (connected in listOf(false, true))
                assertFalse(NetworkRecoveryPolicy.waitForNetwork(true, error, connected))
    }

    @Test fun onlineMediaWaitsOnlyForConnectivityFailure() {
        assertTrue(NetworkRecoveryPolicy.waitForNetwork(false, true, true))
        assertTrue(NetworkRecoveryPolicy.waitForNetwork(false, false, false))
        assertTrue(NetworkRecoveryPolicy.waitForNetwork(false, true, false))
        assertFalse(NetworkRecoveryPolicy.waitForNetwork(false, false, true))
    }
}
