package com.mochyy.mochymusic.guardian

import org.junit.Assert.*
import org.junit.Test

class ExtendedHistorySyncPolicyTest {
    private val songA = "a".repeat(11)
    private val songB = "b".repeat(11)
    private val album = "MPREb" + "c".repeat(16)
    private val artist = "UC" + "d".repeat(22)

    private fun play(song: String, timestamp: Long) =
        ExtendedLibraryV1.Play(song, timestamp, 1000L)

    @Test
    fun uploadMergesEventsAndPreservesCloudMetadata() {
        val first = play(songA, 1000)
        val second = play(songB, 2000)
        val remote = ExtendedLibraryV1.Snapshot(listOf(album), listOf(artist), listOf(first))
        val local = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), listOf(second))
        val merged = ExtendedHistorySyncPolicy.mergeForUpload(remote, local)
        assertEquals(listOf(album), merged.albums)
        assertEquals(listOf(artist), merged.artists)
        assertEquals(listOf(first, second), merged.history)
    }

    @Test
    fun repeatedEventsAreDeduplicatedAndExistingRemoteEventsAreRetained() {
        val first = play(songA, 1000)
        val remote = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), listOf(first))
        val local = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), listOf(first))
        assertEquals(listOf(first), ExtendedHistorySyncPolicy.mergeForUpload(remote, local).history)
    }

    @Test
    fun cloudHistoryClearRequiresExplicitReviewInsteadOfAutomaticReupload() {
        val cleared = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), null)
        val local = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), listOf(play(songA, 1000)))
        assertTrue(runCatching { ExtendedHistorySyncPolicy.mergeForUpload(cleared, local) }.isFailure)
        assertTrue(runCatching { ExtendedHistorySyncPolicy.restoreBatch(cleared, local) }.isFailure)
    }

    @Test
    fun restoreBatchIsBoundedAndOldestFirst() {
        val events = (1L..400L).map { play(songA, it) } +
            (401L..800L).map { play(songB, it) }
        val remote = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), events)
        val local = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), emptyList())
        val batch = requireNotNull(ExtendedHistorySyncPolicy.restoreBatch(remote, local).history)
        assertEquals(ExtendedHistorySyncPolicy.MAX_EVENTS_PER_RESTORE, batch.size)
        assertTrue(batch.all { it.songId == songA })
        assertEquals(1L, batch.first().timestampMs)
        assertEquals(250L, batch.last().timestampMs)
        assertTrue(ExtendedHistorySyncPolicy.hasPendingRestore(remote,
            ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), batch)))
    }

    @Test
    fun restoreBatchCapsDistinctSongMetadataResolution() {
        val events = (1..150).map { index ->
            play(index.toString().padStart(11, '0'), index.toLong())
        }
        val remote = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), events)
        val local = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), emptyList())
        val batch = requireNotNull(ExtendedHistorySyncPolicy.restoreBatch(remote, local).history)
        assertEquals(100, batch.map { it.songId }.distinct().size)
        assertEquals(100, batch.size)
    }

    @Test
    fun unionOverflowIsRejectedRatherThanTruncated() {
        val remoteEvents = (1..ExtendedLibraryV1.MAX_HISTORY).map { index ->
            play(index.toString().padStart(11, '0'), index.toLong())
        }
        val remote = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), remoteEvents)
        val local = ExtendedLibraryV1.Snapshot(emptyList(), emptyList(),
            listOf(play("99999999999", 6000L)))
        assertTrue(runCatching { ExtendedHistorySyncPolicy.mergeForUpload(remote, local) }.isFailure)
    }
}
