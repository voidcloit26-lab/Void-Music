package com.mochyy.mochymusic.guardian

import androidx.sqlite.db.SupportSQLiteDatabase
import com.music.innertube.YouTube
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.db.entities.AlbumEntity
import com.mochyy.mochymusic.db.entities.ArtistEntity
import com.mochyy.mochymusic.db.entities.Event
import com.mochyy.mochymusic.models.toMediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

/** Restore reviewed metadata only. Resolve missing public catalog records before
 * writing anything; never call provider like/subscribe or download audio. */
internal object GuardianExtendedLibraryRestore {
    private fun plan(db: SupportSQLiteDatabase, snapshot: ExtendedLibraryV1.Snapshot,
                     history: Boolean, stillCurrent: () -> Boolean): ExtendedLibraryRestorePlan.Plan {
        val cloud = ExtendedLibraryV1.normalize(snapshot)
        val albums = mutableMapOf<String, ExtendedLibraryRestorePlan.Local>()
        val artists = mutableMapOf<String, ExtendedLibraryRestorePlan.Local>()
        val songs = mutableMapOf<String, ExtendedLibraryRestorePlan.Local>()
        val existing = mutableSetOf<ExtendedLibraryV1.Play>()
        for (id in cloud.albums) {
            check(stillCurrent())
            db.query("SELECT isLocal,isUploaded,bookmarkedAt FROM album WHERE id=?", arrayOf<Any?>(id)).use { row ->
                if (row.moveToFirst()) albums[id] = when {
                    row.getInt(0) != 0 || row.getInt(1) != 0 -> ExtendedLibraryRestorePlan.Local.CONFLICT
                    !row.isNull(2) -> ExtendedLibraryRestorePlan.Local.BOOKMARKED
                    else -> ExtendedLibraryRestorePlan.Local.PUBLIC
                }
            }
        }
        for (id in cloud.artists) {
            check(stillCurrent())
            db.query("SELECT isLocal,bookmarkedAt FROM artist WHERE id=?", arrayOf<Any?>(id)).use { row ->
                if (row.moveToFirst()) artists[id] = when {
                    row.getInt(0) != 0 -> ExtendedLibraryRestorePlan.Local.CONFLICT
                    !row.isNull(1) -> ExtendedLibraryRestorePlan.Local.BOOKMARKED
                    else -> ExtendedLibraryRestorePlan.Local.PUBLIC
                }
            }
        }
        if (history) {
            for (id in cloud.history.orEmpty().map { it.songId }.distinct()) {
                check(stillCurrent())
                db.query("SELECT isLocal,isUploaded,localUri FROM song WHERE id=?", arrayOf<Any?>(id)).use { row ->
                    if (row.moveToFirst()) songs[id] = if (row.getInt(0) != 0 || row.getInt(1) != 0 || !row.isNull(2))
                        ExtendedLibraryRestorePlan.Local.CONFLICT else ExtendedLibraryRestorePlan.Local.PUBLIC
                }
            }
            for (play in cloud.history.orEmpty()) {
                check(stillCurrent())
                if (songs[play.songId] != ExtendedLibraryRestorePlan.Local.PUBLIC) continue
                db.query("SELECT 1 FROM event WHERE songId=? AND timestamp=? AND playTime=? LIMIT 1",
                    arrayOf<Any?>(play.songId, play.timestampMs, play.playedMs)).use { row ->
                    if (row.moveToFirst()) existing.add(play)
                }
            }
        }
        check(stillCurrent())
        return ExtendedLibraryRestorePlan.build(cloud, history, albums, artists, songs, existing)
    }

    suspend fun preview(database: MusicDatabase, snapshot: ExtendedLibraryV1.Snapshot, history: Boolean,
                        stillCurrent: () -> Boolean): ExtendedLibraryRestorePlan.Plan = withContext(Dispatchers.IO) {
        check(stillCurrent())
        val db = database.openHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            plan(db, snapshot, history, stillCurrent).also { db.setTransactionSuccessful() }
        } finally { db.endTransaction() }
    }

    suspend fun apply(database: MusicDatabase, snapshot: ExtendedLibraryV1.Snapshot, history: Boolean,
                      approved: ExtendedLibraryRestorePlan.Plan, stillCurrent: () -> Boolean,
                      stillRemote: suspend () -> Boolean) = withContext(Dispatchers.IO) {
        require(approved.ready && stillCurrent())
        // Fetch metadata in memory before a transaction; require exact IDs, never
        // substitute a search result or partially restore unavailable items.
        val albums = approved.missingAlbums.map { id ->
            check(stillCurrent())
            YouTube.album(id).getOrThrow().also { check(it.album.browseId == id) }
        }
        val artists = approved.missingArtists.map { id ->
            check(stillCurrent())
            YouTube.artist(id).getOrThrow().also { check(it.artist.id == id) }
        }
        val tracks = approved.missingSongs.chunked(25).flatMap { batch ->
            check(stillCurrent())
            val resolved = YouTube.queue(batch).getOrThrow().filter { it.id in batch }.distinctBy { it.id }
            check(resolved.map { it.id }.toSet() == batch.toSet()) { "Some listening history songs are unavailable" }
            resolved
        }
        check(stillCurrent() && stillRemote())
        database.withTransaction {
            check(stillCurrent())
            val db = openHelper.writableDatabase
            check(plan(db, snapshot, history, stillCurrent) == approved) { "Local library changed; review again" }
            val now = LocalDateTime.now()
            // Insert catalog album metadata without the legacy insert(albumPage)
            // path, which also updates existing song metadata. Album details and
            // tracks are fetched by the normal album screen when opened.
            for (page in albums) {
                check(stillCurrent())
                insert(AlbumEntity(id = page.album.browseId, playlistId = page.album.playlistId,
                    title = page.album.title, year = page.album.year, thumbnailUrl = page.album.thumbnail,
                    songCount = page.songs.size, duration = page.songs.sumOf { it.duration ?: 0 },
                    explicit = page.album.explicit || page.songs.any { it.explicit },
                    description = page.description, bookmarkedAt = now))
            }
            for (page in artists) {
                check(stillCurrent())
                insert(ArtistEntity(id = page.artist.id, name = page.artist.title,
                    channelId = page.artist.channelId, thumbnailUrl = page.artist.thumbnail, bookmarkedAt = now))
            }
            for (song in tracks) {
                check(stillCurrent())
                if (getSongByIdBlocking(song.id) == null) insert(song.toMediaMetadata())
            }
            val epoch = now.toInstant(ZoneOffset.UTC).toEpochMilli()
            for (id in approved.albums) {
                check(stillCurrent())
                db.execSQL("UPDATE album SET bookmarkedAt=? WHERE id=? AND bookmarkedAt IS NULL AND isLocal=0 AND isUploaded=0",
                    arrayOf<Any?>(epoch, id))
            }
            for (id in approved.artists) {
                check(stillCurrent())
                db.execSQL("UPDATE artist SET bookmarkedAt=? WHERE id=? AND bookmarkedAt IS NULL AND isLocal=0",
                    arrayOf<Any?>(epoch, id))
            }
            for (play in approved.history) {
                check(stillCurrent())
                val eligible = db.query("SELECT 1 FROM song WHERE id=? AND isLocal=0 AND isUploaded=0 AND localUri IS NULL",
                    arrayOf<Any?>(play.songId)).use { it.moveToFirst() }
                check(eligible)
                recordRestoredPlay(Event(songId = play.songId,
                    timestamp = LocalDateTime.ofInstant(Instant.ofEpochMilli(play.timestampMs), ZoneOffset.UTC),
                    playTime = play.playedMs))
            }
            check(stillCurrent())
        }
    }
}
