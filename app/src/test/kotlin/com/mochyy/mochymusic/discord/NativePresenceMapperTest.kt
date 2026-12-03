package com.mochyy.mochymusic.discord

import org.junit.Assert.*
import org.junit.Test

class NativePresenceMapperTest {
    private val cover = "https://i.ytimg.com/vi/abc/hqdefault.jpg"
    private val mars = "https://discord.gg/marscm"
    private val track = PresenceActivity(
        kind = PresenceKind.LISTENING, name = "VOID Music",
        details = "Track", detailsUrl = null, state = "Artist",
        largeImage = PresencePicture.Web(cover), largeText = "Album",
        smallImage = PresencePicture.Logo, smallText = "OPUS",
        startMs = 1700000000000L, endMs = 1700000300000L,
        buttons = listOf(PresenceActivity.Link("Listen", "https://music.youtube.com/watch?v=abc"),
            PresenceActivity.Link("Other", "https://discord.gg/other")),
    )

    @Test fun preservesTextTimingAndButtons() {
        val result = NativePresenceMapper.map(track, true)
        assertEquals(track.kind, result.kind)
        assertEquals(track.name, result.name)
        assertEquals(track.details, result.details)
        assertEquals(track.state, result.state)
        assertEquals(track.startMs, result.startMs)
        assertEquals(track.endMs, result.endMs)
        assertEquals(cover, result.largeAsset)
        assertEquals(NativePresenceMapper.Logo, result.smallAsset)
        assertEquals("OPUS", result.smallText)
        assertEquals(listOf(track.buttons.first(), PresenceActivity.Link("Join MARS Community", mars)), result.buttons)
    }

    @Test fun applicationNameCannotBeOverridden() {
        for (name in listOf("", "Other app", "{name}", "VOID Music")) {
            for (kind in PresenceKind.entries) {
                val input = track.copy(name = name, kind = kind)
                val mapped = NativePresenceMapper.map(input, true)
                assertEquals("VOID Music", mapped.name)
                assertEquals(kind, mapped.kind)
                assertEquals(input.details, mapped.details)
                assertEquals(input.state, mapped.state)
            }
        }
    }

    @Test fun trackTextOverridesStoredTemplatesAndActivityText() {
        val song = NowPlaying.sample(1700000000000L).copy(
            title = "Actual {artist}", artist = "Actual Artist", album = "Actual Album", quality = "OPUS · 160 kbps")
        val settings = PresenceSettings(name = "Wrong app", details = "Wrong title", state = "Wrong artist",
            largeText = "Wrong album", smallText = "Wrong format", sharePublicArtwork = true)
        val stale = track.copy(name = "Wrong app", details = "Wrong title", state = "Wrong artist",
            largeText = "Wrong album", smallText = "Wrong format")
        for (kind in PresenceKind.entries) {
            val mapped = NativePresenceMapper.mapTrackActivity(stale.copy(kind = kind), song, settings.copy(kind = kind))
            assertEquals("VOID Music", mapped.name)
            assertEquals(kind, mapped.kind)
            assertEquals("Actual {artist}", mapped.details)
            assertEquals("Actual Artist", mapped.state)
            assertEquals("Actual Album", mapped.largeText)
            assertEquals("OPUS · 160 kbps", mapped.smallText)
        }
        val fixed = settings.withFixedText()
        assertEquals("{name}", fixed.details)
        assertEquals("{artist}", fixed.state)
        assertEquals("{album}", fixed.largeText)
        assertEquals("{quality}", fixed.smallText)
        assertTrue(fixed.sharePublicArtwork)
    }

    @Test fun artworkRequiresConsent() {
        val result = NativePresenceMapper.map(track, false)
        assertEquals(NativePresenceMapper.Logo, result.largeAsset)
        assertNull(result.smallAsset)
        assertNull(result.smallText)
    }

    @Test fun rejectsPrivateOrCredentialBearingArtwork() {
        listOf("file:///sdcard/a.jpg", "content://media/1", "http://i.ytimg.com/a",
            "https://i.ytimg.com.evil.example/a", "https://user@i.ytimg.com/a",
            "https://i.ytimg.com/a?token=secret", "https://i.ytimg.com:443/a",
            "https://i.ytimg.com/a#secret", "https://127.0.0.1/a").forEach {
            assertFalse(it, NativePresenceMapper.publicArtwork(it))
        }
        assertTrue(NativePresenceMapper.publicArtwork("https://is3-ssl.mzstatic.com/a.jpg"))
    }

    @Test fun publicYouTubeArtistAndAlbumCdnHostsAreSupported() {
        listOf("https://yt3.ggpht.com/abc=s512", "https://yt3.googleusercontent.com/abc=s512",
            "https://lh4.googleusercontent.com/abc=w512-h512").forEach {
            assertTrue(it, NativePresenceMapper.publicArtwork(it))
            assertEquals(it, NativePresenceMapper.map(track.copy(largeImage = PresencePicture.Web(it)), true).largeAsset)
            assertEquals(NativePresenceMapper.Logo, NativePresenceMapper.map(track.copy(largeImage = PresencePicture.Web(it)), false).largeAsset)
        }
        assertFalse(NativePresenceMapper.publicArtwork("https://yt3.ggpht.com.evil.example/a"))
        assertFalse(NativePresenceMapper.publicArtwork("https://yt3.ggpht.com/a?token=private"))
    }

    @Test fun animatedAssetsUsePublicStillOnly() {
        val spin = PresencePicture.Spinning(cover, SpinStyle(8, 25))
        assertEquals(cover, NativePresenceMapper.map(track.copy(largeImage = spin), true).largeAsset)
        assertEquals(NativePresenceMapper.Logo, NativePresenceMapper.map(track.copy(largeImage = spin), false).largeAsset)
        assertEquals(NativePresenceMapper.Logo, NativePresenceMapper.map(track.copy(largeImage = PresencePicture.Local("content://media/1")), true).largeAsset)
    }

    @Test fun nativeTrackFallbackUsesOnlySafePublicCovers() {
        val song = NowPlaying.sample(1700000000000L).copy(
            mediaId = "abcdefghijk", isYouTube = true,
            artworkUrl = "https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg?token=private"
        )
        val fallback = "https://i.ytimg.com/vi/abcdefghijk/hqdefault.jpg"
        assertEquals(fallback, NativePresenceMapper.safeTrackCover(song))
        assertNull(NativePresenceMapper.safeTrackCover(song.copy(isYouTube = false)))
        assertNull(NativePresenceMapper.safeTrackCover(song.copy(mediaId = "../bad")))
        assertEquals(cover, NativePresenceMapper.safeTrackCover(song.copy(artworkUrl = cover)))
        val settings = PresenceSettings(sharePublicArtwork = true)
        // Pure mapper tests: the Android Uri/Compose layer is not needed here.
        val rejected = track.copy(largeImage = PresencePicture.Web(requireNotNull(song.artworkUrl)))
        assertEquals(fallback, NativePresenceMapper.mapTrackActivity(rejected, song, settings).largeAsset)
        val canvas = PresencePicture.Canvas(song.title, song.artist, 290, song.artworkUrl,
            PresencePicture.CanvasSource.SPOTIFY, 30, 128)
        assertEquals(fallback, NativePresenceMapper.mapTrackActivity(track.copy(largeImage = canvas), song, settings.copy(largeImage = PresenceImage.SPOTIFY_CANVAS)).largeAsset)
        assertEquals(fallback, NativePresenceMapper.mapTrackActivity(track.copy(largeImage = canvas.copy(source = PresencePicture.CanvasSource.APPLE)), song, settings.copy(largeImage = PresenceImage.APPLE_COVER)).largeAsset)
        assertEquals(NativePresenceMapper.Logo, NativePresenceMapper.mapTrackActivity(rejected, song, settings.copy(sharePublicArtwork = false)).largeAsset)
        assertEquals(NativePresenceMapper.Logo, NativePresenceMapper.mapTrackActivity(track.copy(largeImage = PresencePicture.Local("file:///private/photo.jpg")), song, settings.copy(largeImage = PresenceImage.CUSTOM)).largeAsset)
        assertFalse(NativePresenceMapper.publicArtwork("https://i.ytimg.com/" + "a".repeat(300)))
    }

    @Test fun pausedAndInvalidTimestampsDoNotRun() {
        val paused = NativePresenceMapper.map(track.copy(startMs = null, endMs = null), true)
        assertNull(paused.startMs)
        assertNull(paused.endMs)
        val invalid = NativePresenceMapper.map(track.copy(startMs = 10, endMs = 9), true)
        assertNull(invalid.endMs)
    }

    @Test fun communityLinkCannotBeOverridden() {
        val result = NativePresenceMapper.map(track.copy(buttons = listOf(
            PresenceActivity.Link("Fake", "https://music.youtube.com.evil.example/watch?v=abc"),
            PresenceActivity.Link("Wrong", "https://discord.gg/other"))), true)
        assertEquals(listOf(PresenceActivity.Link("Join MARS Community", mars)), result.buttons)
    }

    @Test fun providersAreRestrictedToKnownMusicPages() {
        listOf("https://music.youtube.com/search?q=abc", "https://open.spotify.com/search/abc",
            "https://music.apple.com/search?term=abc", "https://listen.tidal.com/search?q=abc").forEach {
            assertTrue(it, NativePresenceMapper.providerUrl(it))
        }
        assertFalse(NativePresenceMapper.providerUrl("https://music.youtube.com/redirect?q=abc"))
        assertFalse(NativePresenceMapper.providerUrl("https://music.youtube.com@evil.example/watch?v=abc"))
    }
}
