package com.mochyy.mochymusic.guardian

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.mochyy.mochymusic.constants.InnerTubeCookieKey
import com.mochyy.mochymusic.utils.SecretPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Test

class SecretPreferencesSessionTest {
    private class MemoryStore(initial: Preferences) : DataStore<Preferences> {
        val state = MutableStateFlow(initial)
        private val lock = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            lock.withLock { transform(state.value).also { state.value = it } }
    }

    @Test fun staleSnapshotsAndWritesCannotCrossSession() = runBlocking {
        val ordinary = stringPreferencesKey("qa_ordinary")
        val original = "synthetic-legacy-cookie"
        val raw = MemoryStore(mutablePreferencesOf(InnerTubeCookieKey to original, ordinary to "one"))
        var ticket: Any? = null
        val changes = MutableStateFlow(0L)
        val store = SecretPreferences(raw, { ticket }, changes)
        val locked = store.sessionData.first()
        check(locked.visible()[InnerTubeCookieKey] == null && locked.visible()[ordinary] == "one")
        store.updateData { it.toMutablePreferences().apply { this[ordinary] = "two" } }
        check(raw.state.value[InnerTubeCookieKey] == original && raw.state.value[ordinary] == "two")
        check(runCatching {
            store.updateData { it.toMutablePreferences().apply { this[InnerTubeCookieKey] = "replacement" } }
        }.exceptionOrNull() is CancellationException)
        check(raw.state.value[InnerTubeCookieKey] == original)
        val first = Any()
        ticket = first
        changes.value++
        val old = store.sessionData.first()
        check(old.visible()[InnerTubeCookieKey] == original && old.authorizedTicket() === first)
        check(locked.visible()[InnerTubeCookieKey] == null)
        ticket = null
        changes.value++
        check(old.visible()[InnerTubeCookieKey] == null && old.authorizedTicket() == null)
        ticket = Any()
        changes.value++
        check(old.visible()[InnerTubeCookieKey] == null)
        check(store.sessionData.first().visible()[InnerTubeCookieKey] == original)
        check(runCatching {
            store.updateData {
                ticket = Any()
                it.toMutablePreferences().apply { this[InnerTubeCookieKey] = "wrong-session" }
            }
        }.exceptionOrNull() is CancellationException)
        check(raw.state.value[InnerTubeCookieKey] == original)
    }
}
