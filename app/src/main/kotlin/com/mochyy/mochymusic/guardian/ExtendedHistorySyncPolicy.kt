package com.mochyy.mochymusic.guardian

/** Conservative, append-only policy for opt-in automatic listening-history sync. */
internal object ExtendedHistorySyncPolicy {
    const val MAX_EVENTS_PER_RESTORE = 250
    const val MAX_SONGS_PER_RESTORE = 100

    fun mergeForUpload(
        remote: ExtendedLibraryV1.Snapshot,
        local: ExtendedLibraryV1.Snapshot,
    ): ExtendedLibraryV1.Snapshot {
        val cloud = ExtendedLibraryV1.normalize(remote)
        val device = ExtendedLibraryV1.normalize(local)
        requireNotNull(cloud.history) {
            "Cloud history is empty or was cleared; review and enable history backup again"
        }
        val localEvents = requireNotNull(device.history)
        val union = (cloud.history + localEvents).distinct()
        require(union.size <= ExtendedLibraryV1.MAX_HISTORY) {
            "Combined listening history exceeds the cloud limit; review before syncing"
        }
        return ExtendedLibraryV1.normalize(cloud.copy(history = union))
    }

    /** Return a bounded oldest-first batch that adds only events missing locally. */
    fun restoreBatch(
        remote: ExtendedLibraryV1.Snapshot,
        local: ExtendedLibraryV1.Snapshot,
        maxEvents: Int = MAX_EVENTS_PER_RESTORE,
        maxSongs: Int = MAX_SONGS_PER_RESTORE,
    ): ExtendedLibraryV1.Snapshot {
        require(maxEvents in 1..MAX_EVENTS_PER_RESTORE)
        require(maxSongs in 1..MAX_SONGS_PER_RESTORE)
        val cloud = ExtendedLibraryV1.normalize(remote)
        val device = ExtendedLibraryV1.normalize(local)
        val remoteHistory = requireNotNull(cloud.history) {
            "Cloud history is empty or was cleared; review before restoring"
        }
        val localHistory = requireNotNull(device.history)
        val localEvents = localHistory.toHashSet()
        val missing = remoteHistory.filterNot { it in localEvents }
        val selectedSongs = missing.asSequence().map { it.songId }.distinct().take(maxSongs).toSet()
        val selected = missing.asSequence()
            .filter { it.songId in selectedSongs }
            .take(maxEvents)
            .toList()
        return ExtendedLibraryV1.Snapshot(emptyList(), emptyList(), selected)
    }

    fun hasPendingRestore(
        remote: ExtendedLibraryV1.Snapshot,
        local: ExtendedLibraryV1.Snapshot,
    ): Boolean {
        val cloud = requireNotNull(ExtendedLibraryV1.normalize(remote).history)
        val device = requireNotNull(ExtendedLibraryV1.normalize(local).history)
        val localEvents = device.toHashSet()
        return cloud.any { it !in localEvents }
    }
}
