package com.mochyy.mochymusic.guardian

/** Singleton storage consumers may not be rebound inside a running process.
 * The caller chooses equality appropriate for the resource: identity for a
 * DataStore instance, canonical path equality for a vault directory.
 */
internal class ProcessStorageBinding<T : Any>(private val same: (T, T) -> Boolean) {
    private var selected: T? = null

    @Synchronized
    fun bind(value: T): T {
        val existing = selected
        if (existing != null) {
            check(same(existing, value)) { "Storage cannot be rebound in a running process" }
            return existing
        }
        selected = value
        return value
    }
}
