package com.mochyy.mochymusic.discord

import org.junit.Assert.*
import org.junit.Test

class NativeImageChoiceTest {
    @Test fun everyLegacyChoiceMapsToAvailableNativeOption() {
        PresenceImage.entries.forEach { source ->
            assertTrue(PresenceImage.nativeChoice(source, true) in PresenceImage.ForLarge)
            assertTrue(PresenceImage.nativeChoice(source, false) in PresenceImage.ForSmall)
        }
    }
    @Test fun nativeImageChoicesPreserveStaticArtAndFallbackSafely() {
        assertEquals(PresenceImage.ARTWORK, PresenceImage.nativeChoice(PresenceImage.SPOTIFY_CANVAS, true))
        assertEquals(PresenceImage.ARTWORK, PresenceImage.nativeChoice(PresenceImage.APPLE_COVER, true))
        assertEquals(PresenceImage.ARTWORK, PresenceImage.nativeChoice(PresenceImage.CUSTOM, true))
        assertEquals(PresenceImage.ARTIST, PresenceImage.nativeChoice(PresenceImage.SPINNING_ARTIST, true))
        assertEquals(PresenceImage.APP_LOGO, PresenceImage.nativeChoice(PresenceImage.PLAYBACK_STATUS, false))
        assertEquals(PresenceImage.OFF, PresenceImage.nativeChoice(PresenceImage.OFF, false))
    }
}
