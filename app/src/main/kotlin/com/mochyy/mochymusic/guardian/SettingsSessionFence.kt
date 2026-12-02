package com.mochyy.mochymusic.guardian

/** Capture the authorization identity before accessing a settings snapshot.
 * Null supplier means an unprotected build; null ticket means locked. */
internal class SettingsSessionFence(private val current: (() -> Any?)?) {
    private val ticket = current?.invoke()
    val canReadSecrets: Boolean get() = current == null || ticket != null
    fun unchanged(): Boolean = current == null || current.invoke() === ticket

    fun <T> read(stored: T, decrypt: (T) -> T, redact: (T) -> T): T {
        if (!canReadSecrets || !unchanged()) return redact(stored)
        val opened = decrypt(stored)
        return if (unchanged()) opened else redact(stored)
    }
}
