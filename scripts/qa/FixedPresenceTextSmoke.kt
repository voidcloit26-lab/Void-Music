package com.mochyy.mochymusic.discord

fun main() {
    val base = NowPlaying.sample(1700000000000L)
    val text = PresenceText.trackText(base)
    check(text.details == base.title)
    check(text.state == base.artist)
    check(text.largeText == base.album)
    check(text.smallText == base.quality)
    val blank = PresenceText.trackText(base.copy(title = " ", artist = "", album = null, quality = " "))
    check(blank.details == "Unknown track")
    check(blank.state == "Unknown artist")
    check(blank.largeText == blank.details)
    check(blank.smallText == "VOID Music")
    val fallback = PresenceText.trackText(base.copy(title = "  Actual {artist}  ", album = "\t", quality = null))
    check(fallback.details == "Actual {artist}")
    check(fallback.largeText == fallback.details)
    check(fallback.smallText == "VOID Music")
    check(PresenceText.trackText(base.copy(artist = "A")).state.length == 2)
    val long = PresenceText.trackText(base.copy(title = "a".repeat(126) + "😀tail")).details
    check(long.length <= 128 && long.endsWith("…") && !long[long.length - 2].isHighSurrogate())
    check(PresenceText.trackText(base.copy(title = "New song")).details == "New song")
    println("PASS: 14 fixed presence text checks")
}
