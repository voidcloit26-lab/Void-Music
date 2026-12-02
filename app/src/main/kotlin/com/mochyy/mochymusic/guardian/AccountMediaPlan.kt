package com.mochyy.mochymusic.guardian

/** Media namespace contract; secondary plans are not opened by existing singletons. */
internal class AccountMediaPlan private constructor(
    val relativeRoot: String?,
    val indexName: String,
    val allowExternal: Boolean,
) {
    val downloads: String get() = path("download")
    val streamingCache: String get() = path("exoplayer")
    val artwork: String get() = path("local_artwork")
    val queue: String get() = path("persistent_queue.data")
    val automix: String get() = path("persistent_automix.data")
    val manualQueue: String get() = path("persistent_manual_queue.data")
    val playerState: String get() = path("persistent_player_state.data")

    private fun path(name: String): String = relativeRoot?.let { "$it/$name" } ?: name

    companion object {
        const val LegacyIndexName = "exoplayer_internal.db"
        fun verified(layout: AccountStorageNamespace.Layout, account: String, owner: String?): AccountMediaPlan {
            require(AccountStorageNamespace.matchesAuthenticatedSelection(layout, account, owner))
            return AccountMediaPlan(layout.filesRoot,
                if (layout.legacy) LegacyIndexName else "void_${account}_media.db", layout.externalStorageAllowed)
        }
    }
}
