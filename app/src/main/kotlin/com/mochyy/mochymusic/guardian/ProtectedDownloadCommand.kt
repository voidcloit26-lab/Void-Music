package com.mochyy.mochymusic.guardian

/** A locked service must only pause; preserve Media3's foreground-start contract. */
internal object ProtectedDownloadCommand {
    const val RestartAction = "androidx.media3.exoplayer.downloadService.action.RESTART"
    data class Route(val pauseOnly: Boolean, val foreground: Boolean)

    fun route(protected: Boolean, authorized: Boolean, action: String?, foreground: Boolean): Route =
        Route(protected && !authorized, foreground || action == RestartAction)
}
