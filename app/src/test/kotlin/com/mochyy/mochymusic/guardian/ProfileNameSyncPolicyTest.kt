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
    fun ordinarySaveUsesItsBaseRevisionAndCannotSilentlyOverwriteAnotherDevice() {
        check(
            ProfileNameSyncPolicy.decide("Chosen name", true, 1L, 5L, "Other device name", true) ==
                ProfileNameSyncPolicy.Decision.Upload(1L)
        )
    }

    @Test
    fun explicitSaveWithoutPendingEditUsesCurrentCloudRevision() {
        check(
            ProfileNameSyncPolicy.decide("Chosen name", false, 1L, 5L, "Other device name", true) ==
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
    @Test
    fun localProfileNameIsNotReusedAcrossDifferentAccounts() {
        val accountA = "a".repeat(32)
        val accountB = "b".repeat(32)
        check(ProfileNameSyncPolicy.localNameBelongsToAccount(null, accountA))
        check(ProfileNameSyncPolicy.localNameBelongsToAccount(accountA, accountA))
        check(!ProfileNameSyncPolicy.localNameBelongsToAccount(accountA, accountB))
        check(runCatching {
            ProfileNameSyncPolicy.localNameBelongsToAccount("invalid", accountB)
        }.isFailure)
    }

    @Test
    fun inputLimitCountsUnicodeCodePointsAndNeverSplitsSurrogatePairs() {
        val limited = ProfileNameSyncPolicy.limitNameInput("😀".repeat(40))
        check(limited == "😀".repeat(32))
        check(limited.codePointCount(0, limited.length) == 32)
    }

    @Test
    fun normalizesNamesAndRejectsUnsafeCharacters() {
        check(ProfileNameSyncPolicy.normalizeName("  VOID Listener  ") == "VOID Listener")
        val decomposed = "A" + Char(0x030A)
        check(ProfileNameSyncPolicy.normalizeName(decomposed) == "Å")
        check(runCatching { ProfileNameSyncPolicy.normalizeName("bad" + Char(10) + "name") }.isFailure)
        val bidi = "bad" + String(Character.toChars(0x202e)) + "name"
        check(runCatching { ProfileNameSyncPolicy.normalizeName(bidi) }.isFailure)
        check(runCatching { ProfileNameSyncPolicy.normalizeName("A".repeat(33)) }.isFailure)
    }

}
