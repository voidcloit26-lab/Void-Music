package com.mochyy.mochymusic.guardian

import org.junit.Test

class ProfileNameSyncPolicyTest {
    @Test
    fun existingCloudNameWinsOnANewDevice() {
        check(
            ProfileNameSyncPolicy.decide("Local setup name", false, 0L, 4L, "Cloud name", false) ==
                ProfileNameSyncPolicy.Decision.ApplyCloud("Cloud name", 4L)
        )
    }

    @Test
    fun firstLinkedDeviceUploadsItsExistingLocalName() {
        check(
            ProfileNameSyncPolicy.decide("VOID Listener", false, 0L, 0L, null, false) ==
                ProfileNameSyncPolicy.Decision.Upload(0L)
        )
    }

    @Test
    fun offlineEditUploadsOnlyWhenItsBaseRevisionIsStillCurrent() {
        check(
            ProfileNameSyncPolicy.decide("Offline edit", true, 2L, 2L, "Old name", false) ==
                ProfileNameSyncPolicy.Decision.Upload(2L)
        )
        check(
            ProfileNameSyncPolicy.decide("Offline edit", true, 2L, 3L, "New cloud name", false) ==
                ProfileNameSyncPolicy.Decision.Conflict("New cloud name")
        )
    }

    @Test
    fun explicitSaveUsesTheLatestObservedRevision() {
        check(
            ProfileNameSyncPolicy.decide("Chosen name", true, 1L, 5L, "Other device name", true) ==
                ProfileNameSyncPolicy.Decision.Upload(5L)
        )
    }

    @Test
    fun emptyProfileDoesNotCreateAnEmptyCloudName() {
        check(
            ProfileNameSyncPolicy.decide("", false, 0L, 0L, null, false) ==
                ProfileNameSyncPolicy.Decision.MarkSynced(0L)
        )
    }

    @Test
    fun inconsistentRemoteProfileIsRejected() {
        check(runCatching {
            ProfileNameSyncPolicy.decide("", false, 0L, 1L, null, false)
        }.isFailure)
    }
}
