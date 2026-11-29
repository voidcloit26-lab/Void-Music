package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test

class ExtendedAutomaticSyncPolicyTest {
    private val account = "a".repeat(32)
    private val artist = "UC" + "x".repeat(22)
    private val history = listOf(ExtendedLibraryV1.Play("x".repeat(11), 1000, 200))
    private val remote = ExtendedLibraryV1.Snapshot(listOf("MPREbfirst"), listOf(artist), history)
    private val local = ExtendedLibraryV1.Snapshot(listOf("MPREbsecond"), emptyList(), null)
    private val baseline = CloudSyncPolicy.Baseline(account, 3, ExtendedAutomaticSyncPolicy.digest(remote))

    @Test fun additiveBackupNeverSendsHistoryOrDeletesRemoteRecords() {
        val decision = requireNotNull(ExtendedAutomaticSyncPolicy.additions(account, baseline, 3, remote, local))
        assertEquals(listOf("MPREbfirst", "MPREbsecond"), decision.outgoing.albums)
        assertEquals(listOf(artist), decision.outgoing.artists)
        assertNull(decision.outgoing.history)
        assertEquals(history, decision.expected.history)
        assertNull(ExtendedAutomaticSyncPolicy.additions(account, baseline, 3, remote,
            ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), null)))
    }

    @Test fun staleOrDifferentAccountBaselinesRequireReview() {
        assertTrue(runCatching { ExtendedAutomaticSyncPolicy.additions(account, baseline, 4, remote, local) }.isFailure)
        assertTrue(runCatching { ExtendedAutomaticSyncPolicy.additions("b".repeat(32), baseline, 3, remote, local) }.isFailure)
        assertTrue(runCatching { ExtendedAutomaticSyncPolicy.additions(account, baseline, 3, remote.copy(history = null), local) }.isFailure)
    }

    @Test fun historyPrivateIdentifiersAndOverflowAreRejected() {
        for (invalid in listOf(local.copy(history = history), local.copy(history = emptyList()),
            local.copy(albums = listOf("file:///private")),
            local.copy(albums = (1..1000).map { "MPREbnew$it" }))) {
            assertTrue(runCatching { ExtendedAutomaticSyncPolicy.additions(account, baseline, 3, remote, invalid) }.isFailure)
        }
    }
}
