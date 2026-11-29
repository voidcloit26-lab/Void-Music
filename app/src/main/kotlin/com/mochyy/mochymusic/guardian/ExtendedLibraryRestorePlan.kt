package com.mochyy.mochymusic.guardian

/** Pure additive restore decisions. Missing metadata needs provider resolution;
 * a private/local collision can never be overwritten by a cloud identifier. */
internal object ExtendedLibraryRestorePlan {
    enum class Local { MISSING, PUBLIC, BOOKMARKED, CONFLICT }
    data class Plan(
        val albums: List<String>,
        val artists: List<String>,
        val history: List<ExtendedLibraryV1.Play>,
        val missingAlbums: List<String>,
        val missingArtists: List<String>,
        val missingSongs: List<String>,
        val conflictingAlbums: List<String>,
        val conflictingArtists: List<String>,
        val conflictingSongs: List<String>,
    ) {
        val ready: Boolean get() = conflictingAlbums.isEmpty() &&
            conflictingArtists.isEmpty() && conflictingSongs.isEmpty()
    }
    fun build(snapshot: ExtendedLibraryV1.Snapshot, includeHistory: Boolean,
              albums: Map<String, Local>, artists: Map<String, Local>,
              songs: Map<String, Local>, existingHistory: Set<ExtendedLibraryV1.Play>): Plan {
        val cloud = ExtendedLibraryV1.normalize(snapshot)
        val plays = if (includeHistory) cloud.history.orEmpty().filterNot { it in existingHistory } else emptyList()
        val songIds = plays.map { it.songId }.distinct().sorted()
        fun state(items: Map<String, Local>, id: String) = items[id] ?: Local.MISSING
        fun missing(ids: List<String>, items: Map<String, Local>) = ids.filter { state(items, it) == Local.MISSING }
        fun conflicts(ids: List<String>, items: Map<String, Local>) = ids.filter { state(items, it) == Local.CONFLICT }
        return Plan(
            cloud.albums.filter { state(albums, it) in setOf(Local.PUBLIC, Local.MISSING) },
            cloud.artists.filter { state(artists, it) in setOf(Local.PUBLIC, Local.MISSING) },
            plays.filter { state(songs, it.songId) != Local.CONFLICT },
            missing(cloud.albums, albums), missing(cloud.artists, artists), missing(songIds, songs),
            conflicts(cloud.albums, albums), conflicts(cloud.artists, artists),
            conflicts(if (includeHistory) cloud.history.orEmpty().map { it.songId }.distinct().sorted()
                else emptyList(), songs),
        )
    }
}
