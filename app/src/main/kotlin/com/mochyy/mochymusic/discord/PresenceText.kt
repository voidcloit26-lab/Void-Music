// PresenceText.kt

package com.mochyy.mochymusic.discord

/** The words the user can drop into any status line or button, and Discord's length rules. */
object PresenceText {
    const val AppName = "VOID Music"
    const val DetailsTemplate = "{name}"
    const val StateTemplate = "{artist}"
    const val LargeTextTemplate = "{album}"
    const val SmallTextTemplate = "{quality}"

    internal data class TrackText(val details: String, val state: String, val largeText: String, val smallText: String)

    /** Metadata is literal text, never a user template. Missing metadata has stable fallbacks. */
    internal fun trackText(track: NowPlaying): TrackText {
        val title = normalized(track.title) ?: "Unknown track"
        return TrackText(
            details = title,
            state = normalized(track.artist) ?: "Unknown artist",
            largeText = normalized(track.album.orEmpty()) ?: title,
            smallText = normalized(track.quality.orEmpty()) ?: AppName,
        )
    }

    /** the placeholder, and what it means, in the order the Discord page lists them */
    val Placeholders = listOf(
        "{name}" to "Song name",
        "{artist}" to "Artist name",
        "{album}" to "Album",
        "{app}" to AppName,
        "{quality}" to "Format and bitrate, like OPUS · 160 kbps",
        "{apple}" to "The Apple logo (only Apple devices can show it)",
    )

    fun fill(template: String, track: NowPlaying): String = template
        .replace("{name}", track.title)
        .replace("{artist}", track.artist)
        .replace("{album}", track.album.orEmpty())
        .replace("{app}", AppName)
        .replace("{quality}", track.quality.orEmpty())
        .replace("{apple}", "")

    /**
     * A filled-in line as Discord takes it: null when there's nothing left to show (so the line is
     * left off), padded when it's one letter (Discord turns those down), cut at Discord's limit.
     */
    fun line(template: String, track: NowPlaying, maxLength: Int = 128): String? {
        return normalized(fill(template, track), maxLength)
    }

    private fun normalized(raw: String, maxLength: Int = 128): String? {
        val text = raw.trim().replace(Whitespace, " ")
        return when {
            text.isEmpty() -> null
            text.length == 1 -> text + Blank
            text.length > maxLength -> {
                val prefix = text.take(maxLength - 1).trimEnd()
                (if (prefix.lastOrNull()?.isHighSurrogate() == true) prefix.dropLast(1) else prefix) + "…"
            }
            else -> text
        }
    }

    private val Whitespace = Regex("\\s+")

    /** an empty-looking character that still counts as one, for Discord's two-letter minimum */
    private const val Blank = "⠀"
}
