package com.mochyy.mochymusic.guardian

/** Resolve local storage only for the requested verified owner operation.
 * A remote-only operation must not call this accessor. Suppliers should be
 * side-effect-free until invoked; the returned resource is not a lease. */
internal class OwnerStorageAccess<T : Any>(
    private val ownsLibrary: (String) -> Boolean,
    private val isCurrent: () -> Boolean,
    private val resolve: () -> T,
) {
    fun get(account: String): T {
        require(Regex("[a-f0-9]{32}").matches(account))
        check(isCurrent() && ownsLibrary(account)) { "Local library owner mismatch" }
        val resource = resolve()
        check(isCurrent() && ownsLibrary(account)) { "Local library owner changed" }
        return resource
    }
}
