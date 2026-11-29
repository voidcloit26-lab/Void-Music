package com.mochyy.mochymusic.guardian

/** In-memory credentials may be attached only while the local owner is authorized. */
internal object ProviderSessionPolicy {
    data class Snapshot(
        val visitorData: String?,
        val dataSyncId: String?,
        val cookie: String?,
        val premium: Boolean?
    )
    fun select(authorized: Boolean, visitor: String?, sync: String?, cookie: String?, premium: Boolean?): Snapshot? {
        if (!authorized) return null
        return Snapshot(
            visitor?.takeIf { it != "null" && it.isNotBlank() },
            sync?.let {
                it.takeIf { !it.contains("||") }
                    ?: it.takeIf { it.endsWith("||") }?.substringBefore("||")
                    ?: it.substringAfter("||")
            },
            cookie?.takeIf { it.isNotBlank() },
            premium
        )
    }
}
