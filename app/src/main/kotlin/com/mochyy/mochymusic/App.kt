// App.kt

package com.mochyy.mochymusic

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.datastore.preferences.core.edit
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.svg.SvgDecoder
import coil3.request.CachePolicy
import coil3.request.allowHardware
import coil3.request.crossfade
import com.music.innertube.YouTube
import com.music.innertube.models.IpVersion
import com.music.innertube.models.YouTubeLocale
import com.music.kugou.KuGou
import com.mochyy.mochymusic.constants.*
import com.mochyy.mochymusic.di.ApplicationScope
import com.mochyy.mochymusic.i18n.AppLanguage
import com.mochyy.mochymusic.extensions.toEnum
import com.mochyy.mochymusic.utils.CrashHandler
import com.mochyy.mochymusic.utils.PreferencesCache
import com.mochyy.mochymusic.utils.cipher.CipherDeobfuscator
import com.mochyy.mochymusic.utils.dataStore
import com.mochyy.mochymusic.utils.AppProxy
import com.mochyy.mochymusic.utils.BotDetectionMitigator
import com.mochyy.mochymusic.utils.reportException
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectIndexed
import kotlinx.coroutines.flow.collectLatest
import com.mochyy.mochymusic.guardian.GuardianGate
import com.mochyy.mochymusic.guardian.GuardianStartupWork
import com.mochyy.mochymusic.guardian.GuardianWorkFence
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import com.mochyy.mochymusic.link.isTelevision

// one character from each system fallback font titles commonly reach for: japanese, chinese, korean, emoji
private const val FallbackFontWarmup = "あ漢한😀"

@HiltAndroidApp
class App : Application(), SingletonImageLoader.Factory {

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    @Inject
    lateinit var libraryDatabase: dagger.Lazy<com.mochyy.mochymusic.db.MusicDatabase>

    val musicDatabase: com.mochyy.mochymusic.db.MusicDatabase
        get() = libraryDatabase.get()

    // only built once a tv is paired, it pulls in the downloads
    @Inject
    lateinit var phoneLink: dagger.Lazy<com.mochyy.mochymusic.link.phone.PhoneLinkHost>

    override fun onCreate() {
        // init random-key vault first so transfer restore and settings can use it right away
        com.mochyy.mochymusic.utils.SecretVault.init(this)
        com.mochyy.mochymusic.importer.transfer.TransferRestore.applyPending(this)
        // the folders a move to another drive left behind, cleared once nothing has them open
        com.mochyy.mochymusic.playback.StoragePlaces.cleanUpLeftovers(this)
        super.onCreate()
        // The protected account screen must not eagerly resolve the shared
        // Room singleton just to check a remote membership.
        if (!GuardianGate.v2Enforced) libraryDatabase.get()

        AppLanguage.initialize(this)
        CrashHandler.install(this)

        // share one okhttp connection pool and dispatcher between innertube, coil, and the rest of the app
        YouTube.configureSharedPool(AppProxy.connectionPool, AppProxy.dispatcher)
        CipherDeobfuscator.initialize(this)

        if (BuildConfig.DEBUG || BuildConfig.BUILD_TYPE == "fast") {
            Timber.plant(Timber.DebugTree())
        }

        PreferencesCache.start(this, applicationScope)
        // Preserve existing credentials while the protected library is locked.
        launchLibraryStartupWork { stillCurrent ->
            if (stillCurrent()) (dataStore as? com.mochyy.mochymusic.utils.SecretPreferences)?.sealLeftovers()
        }
        com.mochyy.mochymusic.utils.NotRecommended.init(this)

        launchLibraryStartupWork { stillCurrent ->
            try {
                // The executor may start after the authorization check above.
                musicDatabase.query {
                    if (stillCurrent()) purgeTimestampArtists()
                }
            } catch (e: Exception) {
                reportException(e)
            }
        }

        launchLibraryStartupWork { stillCurrent ->
            // the plain 5 s crossfade used to be the default and onboarding's pick, and it never mixed a thing: anyone left on it moves to crossmix once
            try {
                if (stillCurrent() && dataStore.data.first()[CrossmixDefaultMovedKey] != true) {
                    dataStore.edit { prefs ->
                        if (stillCurrent()) {
                            if (prefs[CrossmixModeKey] == CrossmixMode.AUTO_CROSSFADE.name) prefs[CrossmixModeKey] = CrossmixMode.CROSSMIX.name
                            prefs[CrossmixDefaultMovedKey] = true
                        }
                    }
                }
            } catch (e: Exception) {
                reportException(e)
            }
        }

        launchLibraryStartupWork { stillCurrent ->
            // lyrics saved by older versions are cleared once, the first time 7.1.0 runs, so every
            // song fetches them fresh. only the lyrics table is touched (songs, playlists, the
            // library and the profile stay), and lyrics someone typed in or edited by hand are kept.
            try {
                if (stillCurrent() && (dataStore.data.first()[LyricsCacheWipeKey] ?: 0) < LyricsCacheWipeGeneration &&
                    stillCurrent()) {
                    musicDatabase.clearFetchedLyrics(
                        keepProviders = listOf(
                            com.mochyy.mochymusic.viewmodels.LyricsMenuViewModel.USER_EDITED,
                            "Manual",
                        ),
                    )
                    dataStore.edit { if (stillCurrent()) it[LyricsCacheWipeKey] = LyricsCacheWipeGeneration }
                }
            } catch (e: Exception) {
                reportException(e)
            }
        }

        applicationScope.launch {
            initializeSettings()
            observeSettingsChanges()
        }

        // potoken webview and innertubex both boot on demand when a song actually needs them, keeping ~80 mb of chromium and quackjs out of startup and background ram

        applicationScope.launch(Dispatchers.IO) {
            // a paired device can reach this phone again as soon as mochy is up, after the intro has had the main thread
            val fence = GuardianWorkFence.capture(GuardianGate.v2Enforced) { GuardianGate.authorizedWorkTicket(this@App) }
            if (!fence.isCurrent() || !GuardianGate.isAllowed(this@App)) return@launch
            if (isTelevision() || !com.mochyy.mochymusic.link.phone.PhoneLinkHost.hasPairedDevices(this@App)) return@launch
            com.mochyy.mochymusic.ui.launch.LaunchGate.awaitIntro()
            if (!fence.isCurrent() || !GuardianGate.isAllowed(this@App)) return@launch
            phoneLink.get().refresh()
            if (fence.isCurrent() && GuardianGate.isAllowed(this@App)) {
                com.mochyy.mochymusic.link.phone.PhoneLinkService.start(this@App)
            }
        }

        launchLibraryStartupWork { stillCurrent ->
            // Local songs whose cover file was cleared away get it back from the song's own file.
            // Protected builds already waited for the intro after authorization.
            if (!GuardianGate.v2Enforced) com.mochyy.mochymusic.ui.launch.LaunchGate.awaitIntro()
            if (!stillCurrent()) return@launchLibraryStartupWork
            runCatching { com.mochyy.mochymusic.importer.LocalArtwork.repair(this@App, musicDatabase, stillCurrent = stillCurrent) }
                .onFailure { Timber.w(it, "Repairing local covers failed") }
            // once: the cover every song of an album saved for itself becomes one shared file, and huge ones shrink
            if (!stillCurrent()) return@launchLibraryStartupWork
            runCatching { com.mochyy.mochymusic.importer.LocalArtwork.compact(this@App, stillCurrent = stillCurrent) }
                .onFailure { Timber.w(it, "Sharing out local covers failed") }
        }

        applicationScope.launch(Dispatchers.Default) {
            // the first japanese, korean or emoji title loaded its system font inside a scroll frame (6 ms on the avd); here it loads once, off the main thread
            com.mochyy.mochymusic.ui.launch.LaunchGate.awaitIntro()
            runCatching { android.graphics.Paint().measureText(FallbackFontWarmup) }
        }
    }

    /** Optional owner-library maintenance must not compete with protected login
     * or run while the installation's library is locked. Existing unprotected
     * variants retain their previous startup scheduling. */
    private fun launchLibraryStartupWork(block: suspend (() -> Boolean) -> Unit) {
        applicationScope.launch(Dispatchers.IO) {
            val stillCurrent: () -> Boolean
            if (GuardianGate.v2Enforced) {
                val ticket = GuardianStartupWork.awaitTicket(
                    GuardianGate.changes,
                    { GuardianGate.authorizedWorkTicket(this@App) },
                    { com.mochyy.mochymusic.ui.launch.LaunchGate.awaitIntro() }
                )
                stillCurrent = { GuardianGate.authorizedWorkTicket(this@App) === ticket }
            } else {
                stillCurrent = { true }
            }
            if (stillCurrent()) block(stillCurrent)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLanguage.refreshApplicationResources(this)
    }

    private suspend fun initializeSettings() {
        val settings = dataStore.data.first()
        com.mochyy.mochymusic.utils.OfflineMode.set(settings[OfflineModeKey] ?: false)
        com.mochyy.mochymusic.utils.DataSaver.attach(this)
        val locale = AppLanguage.systemLocale(this)
        val languageTag = locale.language

        YouTube.locale = YouTubeLocale(
            gl = settings[ContentCountryKey]?.takeIf { it != SYSTEM_DEFAULT }
                ?: locale.country.takeIf { it in CountryCodeToName }
                ?: "US",
            hl = settings[ContentLanguageKey]?.takeIf { it != SYSTEM_DEFAULT }
                ?: locale.language.takeIf { it in LanguageCodeToName }
                ?: languageTag.takeIf { it in LanguageCodeToName }
                ?: "en"
        )

        if (languageTag == "zh-TW") {
            KuGou.useTraditionalChinese = true
        }

        // before anything asks youtube, so the first requests already go through the proxy
        AppProxy.apply(if (!GuardianGate.v2Enforced || GuardianGate.isAllowed(this)) AppProxy.configFrom(settings) else null)

        YouTube.useLoginForBrowse = settings[UseLoginForBrowse] ?: true
        YouTube.ipVersion = settings[IpVersionKey]?.toEnum(defaultValue = IpVersion.AUTO) ?: IpVersion.AUTO
        com.mochyy.mochymusic.utils.YTPlayerUtils.backend =
            settings[StreamBackendKey]?.toEnum(defaultValue = StreamBackend.INNERTUBEX) ?: StreamBackend.INNERTUBEX
        com.mochyy.mochymusic.utils.YTPlayerUtils.accountIsPremium =
            if (!GuardianGate.v2Enforced || GuardianGate.isAllowed(this)) settings[YtAccountIsPremiumKey] else null
        com.mochyy.mochymusic.utils.YTPlayerUtils.onPremiumDetected = { isPremium ->
            val fence = GuardianWorkFence.capture(GuardianGate.v2Enforced) { GuardianGate.authorizedWorkTicket(this@App) }
            applicationScope.launch(Dispatchers.IO) {
                runCatching {
                    dataStore.edit {
                        if (fence.isCurrent()) it[YtAccountIsPremiumKey] = isPremium
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                "updates",
                getString(R.string.update_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.update_channel_desc)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun observeSettingsChanges() {
        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[OfflineModeKey] ?: false }
                .distinctUntilChanged()
                .collect { com.mochyy.mochymusic.utils.OfflineMode.set(it) }
        }

        if (GuardianGate.v2Enforced) {
            // Do not attach the existing library owner's provider credentials to
            // an unauthenticated or different Guardian session. Preserve disk
            // values so the legitimate owner can resume after signing in.
            applicationScope.launch(Dispatchers.IO) {
                (dataStore as com.mochyy.mochymusic.utils.SecretPreferences).sessionData.map { view ->
                    val ticket = view.authorizedTicket()
                    val settings = view.visible()
                    ticket to com.mochyy.mochymusic.guardian.ProviderSessionPolicy.select(
                        ticket != null, settings[VisitorDataKey],
                        settings[DataSyncIdKey], settings[InnerTubeCookieKey],
                        settings[YtAccountIsPremiumKey]
                    )
                }.distinctUntilChanged().collectLatest { (ticket, values) ->
                    val stillCurrent = { ticket != null && GuardianGate.authorizedWorkTicket(this@App) === ticket }
                    if (values == null || !stillCurrent()) {
                        YouTube.cookie = null
                        YouTube.dataSyncId = null
                        YouTube.visitorData = null
                        com.mochyy.mochymusic.utils.YTPlayerUtils.accountIsPremium = null
                        return@collectLatest
                    }
                    YouTube.dataSyncId = values.dataSyncId
                    YouTube.visitorData = values.visitorData
                    runCatching { YouTube.cookie = values.cookie }
                        .onFailure { YouTube.cookie = null }
                    com.mochyy.mochymusic.utils.YTPlayerUtils.accountIsPremium = values.premium
                    // An in-flight lookup must not write to the old owner's
                    // settings after a session change or sign-out.
                    if (YouTube.visitorData == null && stillCurrent()) {
                        val newVisitorData = YouTube.visitorData().getOrNull()
                        if (newVisitorData != null && stillCurrent()) {
                            dataStore.edit { settings ->
                                if (stillCurrent()) settings[VisitorDataKey] = newVisitorData
                            }
                        }
                    }
                }
            }
        } else {
            applicationScope.launch(Dispatchers.IO) {
                dataStore.data
                    .map { it[VisitorDataKey] }
                    .distinctUntilChanged()
                    .collect { visitorData ->
                        YouTube.visitorData = visitorData?.takeIf { it != "null" }
                            ?: YouTube.visitorData().getOrNull()?.also { newVisitorData ->
                                dataStore.edit { settings ->
                                    settings[VisitorDataKey] = newVisitorData
                                }
                            }
                    }
            }

            applicationScope.launch(Dispatchers.IO) {
                dataStore.data
                    .map { it[DataSyncIdKey] }
                    .distinctUntilChanged()
                    .collect { dataSyncId ->
                        YouTube.dataSyncId = dataSyncId?.let {
                            it.takeIf { !it.contains("||") }
                                ?: it.takeIf { it.endsWith("||") }?.substringBefore("||")
                                ?: it.substringAfter("||")
                        }
                    }
            }

            applicationScope.launch(Dispatchers.IO) {
                dataStore.data
                    .map { it[InnerTubeCookieKey] }
                    .distinctUntilChanged()
                    .collect { cookie ->
                        try {
                            YouTube.cookie = cookie?.takeIf { it.isNotBlank() }
                        } catch (e: Exception) {
                            Timber.e(e, "Could not parse cookie. Clearing existing cookie.")
                            forgetAccount(this@App)
                        }
                    }
            }

            applicationScope.launch(Dispatchers.IO) {
                dataStore.data
                    .map { it[YtAccountIsPremiumKey] }
                    .distinctUntilChanged()
                    .collect { isPremium ->
                        com.mochyy.mochymusic.utils.YTPlayerUtils.accountIsPremium = isPremium
                    }
            }

        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[ContentCountryKey] to it[ContentLanguageKey] }
                .distinctUntilChanged()
                .collect { (contentCountry, contentLanguage) ->
                    // UI language must not silently change content preferences.
                    val systemLocale = AppLanguage.systemLocale(this@App)
                    YouTube.locale = YouTubeLocale(
                        gl = contentCountry?.takeIf { it != SYSTEM_DEFAULT }
                            ?: systemLocale.country.takeIf { it in CountryCodeToName }
                            ?: "US",
                        hl = contentLanguage?.takeIf { it != SYSTEM_DEFAULT }
                            ?: systemLocale.toLanguageTag().takeIf { it in LanguageCodeToName }
                            ?: systemLocale.language.takeIf { it in LanguageCodeToName }
                            ?: "en"
                    )
                }
        }

        applicationScope.launch(Dispatchers.IO) {
            if (GuardianGate.v2Enforced) {
                (dataStore as com.mochyy.mochymusic.utils.SecretPreferences).sessionData.map { view ->
                    val ticket = view.authorizedTicket()
                    ticket to if (ticket != null) AppProxy.configFrom(view.visible()) else null
                }.distinctUntilChanged().collect { (ticket, config) ->
                    val active = ticket != null && GuardianGate.authorizedWorkTicket(this@App) === ticket
                    if (AppProxy.apply(if (active) config else null) && active && YouTube.cookie == null &&
                        GuardianGate.authorizedWorkTicket(this@App) === ticket) BotDetectionMitigator.rotateGuestSession()
                }
            } else {
                dataStore.data
                    .map { AppProxy.configFrom(it) }
                    .distinctUntilChanged()
                    .collect { config ->
                        // a new way out gets a fresh guest session too, the old one may be what youtube flagged
                        if (AppProxy.apply(config) && YouTube.cookie == null) BotDetectionMitigator.rotateGuestSession()
                    }
            }
        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[IpVersionKey] }
                .distinctUntilChanged()
                .collect { ipVersion ->
                    YouTube.ipVersion = ipVersion?.toEnum(defaultValue = IpVersion.AUTO) ?: IpVersion.AUTO
                }
        }

        applicationScope.launch(Dispatchers.IO) {
            dataStore.data
                .map { it[StreamBackendKey]?.toEnum(defaultValue = StreamBackend.INNERTUBEX) ?: StreamBackend.INNERTUBEX }
                .distinctUntilChanged()
                .collectIndexed { _, backend ->
                    com.mochyy.mochymusic.utils.YTPlayerUtils.backend = backend
                }
        }
    }

    // frees ui-only caches, webviews, kuromoji and sqlite pages when hidden or short on ram while leaving playback and dac untouched
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        com.mochyy.mochymusic.utils.AppMemory.onTrimMemory(this, level, applicationScope)
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader {
        // read from the already-warmed preferences cache so the first image never blocks the main thread
        val cacheSize = com.mochyy.mochymusic.utils.PreferencesCache.current(dataStore)[MaxImageCacheSizeKey] ?: 512
        return ImageLoader.Builder(this).apply {
            components {
                add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { AppProxy.sharedClient }))
                add(SvgDecoder.Factory())
                add(com.mochyy.mochymusic.utils.ImageRetry)
            }
            // covers ease in as they arrive; coil skips the fade for ones already in memory, so scrolling back never flickers
            crossfade(300)
            allowHardware(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)

            memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.15)
                    .build()
            }
            if (cacheSize == 0) {
                diskCachePolicy(CachePolicy.DISABLED)
            } else {
                diskCache(
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("coil"))
                        .maxSizeBytes(cacheSize * 1024 * 1024L)
                        .build()
                )
            }
        }.build()
    }

    companion object {
        suspend fun forgetAccount(context: Context) {
            Timber.d("forgetAccount: Starting logout process")

            Timber.d("forgetAccount: Clearing DataStore preferences")
            context.dataStore.edit { settings ->
                settings.remove(InnerTubeCookieKey)
                settings.remove(VisitorDataKey)
                settings.remove(DataSyncIdKey)
                settings.remove(AccountNameKey)
                settings.remove(AccountEmailKey)
                settings.remove(AccountChannelHandleKey)
                settings.remove(YtAccountIsPremiumKey)
                settings.remove(LastFullSyncKey)
                settings.remove(YtSyncHoldKey)
                settings.remove(SelectedYtmPlaylistsKey)
                settings.remove(YtSyncSourcesTaggedKey)
            }
            Timber.d("forgetAccount: DataStore preferences cleared")

            Timber.d("forgetAccount: Clearing YouTube object auth state")
            YouTube.cookie = null
            YouTube.visitorData = null
            YouTube.dataSyncId = null
            com.mochyy.mochymusic.utils.YTPlayerUtils.accountIsPremium = null
            com.mochyy.mochymusic.importer.YouTubeLikesMemory.clear(context)
            com.mochyy.mochymusic.importer.PendingYouTubeLikes.clear(context)
            com.mochyy.mochymusic.importer.PlaylistAddedHere.clearAll(context)

            Timber.d("forgetAccount: Clearing WebView CookieManager")
            withContext(Dispatchers.Main) {
                android.webkit.CookieManager.getInstance().apply {
                    removeAllCookies { removed ->
                        Timber.d("forgetAccount: CookieManager.removeAllCookies callback: removed=$removed")
                    }
                    flush()
                }
            }
            Timber.d("forgetAccount: Logout process complete")
        }
    }
}
