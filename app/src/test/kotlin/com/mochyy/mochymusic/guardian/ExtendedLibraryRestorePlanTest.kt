package com.mochyy.mochymusic.guardian

import com.mochyy.mochymusic.guardian.ExtendedLibraryRestorePlan.Local
import org.junit.Assert.*
import org.junit.Test

class ExtendedLibraryRestorePlanTest {
    private val a = "MPREbabc"
    private val b = "MPREbdef"
    private val artist = "UC" + "x".repeat(22)
    private val song = "a".repeat(11)
    private val p = ExtendedLibraryV1.Play(song, 1000, 200)
    private val q = p.copy(timestampMs = 2000)
    private val remote = ExtendedLibraryV1.Snapshot(listOf(a), listOf(artist), listOf(p))
    private val local = ExtendedLibraryV1.Snapshot(listOf(b), emptyList(), listOf(q))
    private val merged = ExtendedLibraryV1.merge(remote, local)

    @Test fun additiveMergePreservesRemoteAndConsent() {
        assertEquals(listOf(a, b), merged.albums)
        assertEquals(listOf(artist), merged.artists)
        assertEquals(listOf(p, q), merged.history)
        assertNull(ExtendedLibraryV1.merge(remote, local.copy(history = null)).history)
        assertEquals(merged, ExtendedLibraryV1.parse(ExtendedLibraryV1.body(merged)))
    }

    @Test fun missingMetadataRequiresExactResolution() {
        val plan = ExtendedLibraryRestorePlan.build(merged, true, emptyMap(), emptyMap(), emptyMap(), emptySet())
        assertTrue(plan.ready)
        assertEquals(listOf(a, b), plan.missingAlbums)
        assertEquals(listOf(artist), plan.missingArtists)
        assertEquals(listOf(song), plan.missingSongs)
        assertEquals(listOf(p, q), plan.history)
    }

    @Test fun restoreDoesNotDuplicateBookmarksOrHistory() {
        val plan = ExtendedLibraryRestorePlan.build(merged, true, mapOf(a to Local.BOOKMARKED, b to Local.PUBLIC),
            mapOf(artist to Local.BOOKMARKED), mapOf(song to Local.PUBLIC), setOf(p))
        assertEquals(listOf(b), plan.albums)
        assertTrue(plan.artists.isEmpty())
        assertEquals(listOf(q), plan.history)
        assertTrue(plan.missingSongs.isEmpty())
    }

    @Test fun privateCollisionsBlockRestoreAndHistoryRequiresConsent() {
        val plan = ExtendedLibraryRestorePlan.build(merged, true, mapOf(a to Local.CONFLICT),
            mapOf(artist to Local.CONFLICT), mapOf(song to Local.CONFLICT), emptySet())
        assertFalse(plan.ready)
        assertEquals(listOf(a), plan.conflictingAlbums)
        assertEquals(listOf(artist), plan.conflictingArtists)
        assertEquals(listOf(song), plan.conflictingSongs)
        assertTrue(plan.history.isEmpty())
        val withoutHistory = ExtendedLibraryRestorePlan.build(merged, false, emptyMap(), emptyMap(),
            mapOf(song to Local.CONFLICT), emptySet())
        assertTrue(withoutHistory.ready)
        assertTrue(withoutHistory.history.isEmpty())
        assertTrue(withoutHistory.missingSongs.isEmpty())
    }

    @Test fun invalidMetadataAndCapacityOverflowAreRejected() {
        assertTrue(runCatching {
            ExtendedLibraryV1.merge(remote, local.copy(albums = listOf("file:///private")))
        }.isFailure)
        assertTrue(runCatching {
            ExtendedLibraryV1.merge(remote, local.copy(albums = (0..999).map { "MPREbtest$it" }))
        }.isFailure)
    }
}
