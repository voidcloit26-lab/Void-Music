// DataStore.kt

package com.mochyy.mochymusic.utils

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import com.mochyy.mochymusic.extensions.toEnum
import com.mochyy.mochymusic.guardian.AccountSettingsPlan
import com.mochyy.mochymusic.guardian.GuardianGate
import com.mochyy.mochymusic.guardian.ProcessStorageBinding
import com.mochyy.mochymusic.guardian.SettingsSessionFence
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.properties.ReadOnlyProperty

private val Context.settingsFile: DataStore<Preferences> by preferencesDataStore(name = AccountSettingsPlan.LegacySettingsName)

@Volatile private var sealedSettings: SecretPreferences? = null

// the settings store everyone reads and writes, with the secrets in it sealed on disk by the vault
val Context.dataStore: DataStore<Preferences>
    get() = sealedSettings ?: synchronized(SecretPreferences) {
        sealedSettings ?: run {
            val app = applicationContext
            if (GuardianGate.v2Enforced) SecretPreferences(app.settingsFile,
                accessTicket = { GuardianGate.authorizedWorkTicket(app) }, authorizationChanges = GuardianGate.changes)
            else SecretPreferences(app.settingsFile)
        }.also { sealedSettings = it }
    }

object PreferencesCache {

    // A protected process must never reuse the cached credentials of one
    // DataStore instance for another. Account switching requires a fresh process.
    private val binding = ProcessStorageBinding<DataStore<Preferences>> { a, b -> a === b }
    private fun requireStore(store: DataStore<Preferences>) {
        if (com.mochyy.mochymusic.BuildConfig.VOID_GUARDIAN_V2_ENFORCED) {
            require(store is SecretPreferences)
            binding.bind(store)
        }
    }

    private val snapshotState = mutableStateOf(emptyPreferences())

    @Volatile
    private var plain: Preferences = emptyPreferences()

    @Volatile
    private var warm: Boolean = false

    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val protectedState = mutableStateOf<SettingsSessionFence.Snapshot<Preferences>?>(null)
    @Volatile private var protectedPlain: SettingsSessionFence.Snapshot<Preferences>? = null

    private fun publishProtected(view: SettingsSessionFence.Snapshot<Preferences>) {
        protectedPlain = view
        protectedState.value = view
    }

    private val protectedSnapshot = object : State<Preferences> {
        override val value: Preferences
            get() = protectedState.value?.visible() ?: emptyPreferences()
    }
    val snapshot: State<Preferences> get() = if (GuardianGate.v2Enforced) protectedSnapshot else snapshotState

    fun start(context: Context, scope: CoroutineScope) {
        val store = context.applicationContext.dataStore
        requireStore(store)
        scope.launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            if (GuardianGate.v2Enforced) {
                (store as SecretPreferences).sessionData.collect(::publishProtected)
            } else {
                store.data.collect { prefs ->
                    plain = prefs
                    warm = true
                    snapshotState.value = prefs
                }
            }
        }
    }

    fun current(store: DataStore<Preferences>): Preferences {
        requireStore(store)
        if (GuardianGate.v2Enforced) {
            protectedPlain?.let { return it.visible() }
            val view = runBlocking(Dispatchers.IO) { (store as SecretPreferences).sessionData.first() }
            publishProtected(view)
            return view.visible()
        }
        if (warm) return plain
        val prefs = runBlocking(Dispatchers.IO) { store.data.first() }
        plain = prefs
        warm = true
        snapshotState.value = prefs
        return prefs
    }

    fun <T> set(store: DataStore<Preferences>, key: Preferences.Key<T>, value: T) {
        requireStore(store)
        val fence = (store as? SecretPreferences)?.captureSession()
        writeScope.launch {
            if (fence?.unchanged() == false) return@launch
            store.edit { if (fence?.unchanged() != false) it[key] = value }
        }
    }
}

operator fun <T> DataStore<Preferences>.get(key: Preferences.Key<T>): T? =
    PreferencesCache.current(this)[key]

fun <T> DataStore<Preferences>.get(
    key: Preferences.Key<T>,
    defaultValue: T,
): T = PreferencesCache.current(this)[key] ?: defaultValue

fun <T> preference(
    context: Context,
    key: Preferences.Key<T>,
    defaultValue: T,
) = ReadOnlyProperty<Any?, T> { _, _ -> context.dataStore[key] ?: defaultValue }

inline fun <reified T : Enum<T>> enumPreference(
    context: Context,
    key: Preferences.Key<String>,
    defaultValue: T,
) = ReadOnlyProperty<Any?, T> { _, _ -> context.dataStore[key].toEnum(defaultValue) }

@Composable
fun <T> rememberPreference(
    key: Preferences.Key<T>,
    defaultValue: T,
): MutableState<T> {
    val store = LocalContext.current.applicationContext.dataStore

    PreferencesCache.current(store)

    val valueState = remember(key, defaultValue) {
        derivedStateOf { PreferencesCache.snapshot.value[key] ?: defaultValue }
    }

    return remember(key, store) {
        object : MutableState<T> {
            override var value: T
                get() = valueState.value
                set(value) = PreferencesCache.set(store, key, value)

            override fun component1() = value

            override fun component2(): (T) -> Unit = { value = it }
        }
    }
}

@Composable
inline fun <reified T : Enum<T>> rememberEnumPreference(
    key: Preferences.Key<String>,
    defaultValue: T,
): MutableState<T> {
    val store = LocalContext.current.applicationContext.dataStore
    PreferencesCache.current(store)

    val valueState = remember(key, defaultValue) {
        derivedStateOf { PreferencesCache.snapshot.value[key].toEnum(defaultValue) }
    }

    return remember(key, store) {
        object : MutableState<T> {
            override var value: T
                get() = valueState.value
                set(value) = PreferencesCache.set(store, key, value.name)

            override fun component1() = value

            override fun component2(): (T) -> Unit = { value = it }
        }
    }
}
