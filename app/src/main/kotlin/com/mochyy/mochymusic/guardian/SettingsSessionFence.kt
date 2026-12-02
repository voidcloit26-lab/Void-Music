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

    /** A cached snapshot must retain the identity captured before decryption,
     * not acquire a new identity when the collector or UI reads it later. */
    fun <T> snapshot(stored: T, decrypt: (T) -> T, redact: (T) -> T): Snapshot<T> =
        Snapshot(this, read(stored, decrypt, redact), redact)

    class Snapshot<T> internal constructor(
        private val fence: SettingsSessionFence,
        private val value: T,
        private val redact: (T) -> T,
    ) {
        fun visible(): T = if (fence.canReadSecrets && fence.unchanged()) value else redact(value)
        fun authorizedTicket(): Any? = fence.ticket?.takeIf { fence.unchanged() }
    }
}
