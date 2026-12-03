package com.mochyy.mochymusic.discord

import java.net.URI

/**
 * SDK-independent contract for the native RPC transport. The existing preview remains
 * the source of fixed track metadata, kind, song timing and provider button. Nothing here
 * opens a connection, uploads artwork or uses a Discord account token.
 */
internal data class NativePresencePayload(
    val kind: PresenceKind,
    val name: String,
    val details: String?,
    val state: String?,
    val startMs: Long?,
    val endMs: Long?,
    val largeAsset: String,
    val largeText: String?,
    val smallAsset: String?,
    val smallText: String?,
    val buttons: List<PresenceActivity.Link>,
)

internal object NativePresenceMapper {
    internal const val Logo = "https://raw.githubusercontent.com/voidcloit26-lab/Void-Music/2dae2d55e47ec04dab73ceca06e7ae7471106846/assets/discord/void_music.png"
    private const val Community = "https://discord.gg/marscm"
    private val ArtHosts = setOf("i.ytimg.com", "lh3.googleusercontent.com", "lh4.googleusercontent.com",
        "lh5.googleusercontent.com", "lh6.googleusercontent.com", "yt3.ggpht.com",
        "yt3.googleusercontent.com", "i.scdn.co")
    private val AppleHost = Regex("is[1-5]-ssl\\.mzstatic\\.com")

    /**
     * Explicit artwork consent is independent of the presence switch. A missing or
     * unsupported large image uses the fixed public VOID logo. Animated/local assets are
     * never uploaded by this transport; their safe public still is used if available.
     */
    fun map(activity: PresenceActivity, sharePublicArtwork: Boolean): NativePresencePayload {
        val large = asset(activity.largeImage, sharePublicArtwork) ?: Logo
        val small = asset(activity.smallImage, sharePublicArtwork)?.takeUnless { it == large }
        val provider = activity.buttons.firstOrNull { providerUrl(it.url) }
        val start = activity.startMs?.takeIf { it > 0 }
        val end = activity.endMs?.takeIf { start != null && it > start }
        return NativePresencePayload(
            kind = activity.kind,
            name = PresenceText.AppName,
            details = activity.details,
            state = activity.state,
            startMs = start,
            endMs = end,
            largeAsset = large,
            largeText = activity.largeText,
            smallAsset = small,
            smallText = activity.smallText.takeIf { small != null },
            buttons = listOfNotNull(provider, PresenceActivity.Link("Join MARS Community", Community)),
        )
    }

    /** Use exactly the same native selection for publishing and the in-app preview. */
    fun mapTrack(track: NowPlaying, settings: PresenceSettings, nowMs: Long): NativePresencePayload =
        mapTrackActivity(PresenceActivity.build(track, settings, nowMs), track, settings)

    internal fun mapTrackActivity(activity: PresenceActivity, track: NowPlaying, settings: PresenceSettings): NativePresencePayload {
        fun select(source: PresenceImage, picture: PresencePicture?): PresencePicture? {
            if (!settings.sharePublicArtwork) return picture
            if (source !in setOf(PresenceImage.ARTWORK, PresenceImage.ARTIST,
                    PresenceImage.SPINNING_ARTWORK, PresenceImage.SPINNING_ARTIST,
                    PresenceImage.SPOTIFY_CANVAS, PresenceImage.APPLE_COVER, PresenceImage.CANVAS_OR_APPLE)) return picture
            // A missing artist image or an unsupported resized/credential-bearing URL
            // must not hide a usable public track cover. Never forward private URLs.
            if (picture != PresencePicture.Logo && asset(picture, true) != null) return picture
            return safeTrackCover(track)?.let { PresencePicture.Web(it) } ?: picture
        }
        val text = PresenceText.trackText(track)
        return map(activity.copy(
            details = text.details,
            state = text.state,
            largeText = text.largeText,
            smallText = text.smallText,
            largeImage = select(settings.largeImage, activity.largeImage),
            smallImage = select(settings.smallImage, activity.smallImage),
        ), settings.sharePublicArtwork)
    }

    internal fun safeTrackCover(track: NowPlaying): String? {
        track.artworkUrl?.takeIf(::publicArtwork)?.let { return it }
        // Construct only a standard public thumbnail from an exact YouTube video ID;
        // do not strip query credentials from an arbitrary supplied URL.
        if (track.isYouTube && Regex("[A-Za-z0-9_-]{11}").matches(track.mediaId)) {
            return "https://i.ytimg.com/vi/${track.mediaId}/hqdefault.jpg"
        }
        return null
    }

    private fun asset(picture: PresencePicture?, consent: Boolean): String? = when (picture) {
        PresencePicture.Logo -> Logo
        is PresencePicture.Web -> picture.url.takeIf { consent && publicArtwork(it) }
        is PresencePicture.Spinning -> picture.sourceUrl.takeIf { consent && publicArtwork(it) }
        is PresencePicture.Canvas -> picture.fallback?.takeIf { consent && publicArtwork(it) }
        // No automatic private-file uploads or legacy gateway asset registration.
        is PresencePicture.Local, is PresencePicture.Status, null -> null
    }

    private fun https(raw: String): URI? {
        if (raw.length > 512) return null
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        return uri.takeIf {
            it.scheme == "https" && it.host != null && it.rawUserInfo == null &&
                it.port == -1 && it.rawFragment == null
        }
    }

    internal fun publicArtwork(raw: String): Boolean {
        if (raw.length > 300 || raw.any { it.code > 127 }) return false
        val uri = https(raw) ?: return false
        return uri.rawQuery == null && uri.path.isNotBlank() &&
            (uri.host in ArtHosts || AppleHost.matches(uri.host))
    }

    internal fun providerUrl(raw: String): Boolean {
        val uri = https(raw) ?: return false
        return when (uri.host) {
            "music.youtube.com" -> uri.path == "/watch" || uri.path == "/search"
            "open.spotify.com" -> uri.path.startsWith("/search/")
            "music.apple.com" -> uri.path == "/search"
            "listen.tidal.com" -> uri.path == "/search"
            else -> false
        }
    }
}
