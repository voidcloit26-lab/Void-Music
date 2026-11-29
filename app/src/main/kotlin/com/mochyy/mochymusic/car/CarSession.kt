// CarSession.kt

package com.mochyy.mochymusic.car

import android.content.Intent
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.media.MediaConstants
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import com.mochyy.mochymusic.car.screens.CarTabsScreen
import com.mochyy.mochymusic.db.MusicDatabase
import com.mochyy.mochymusic.link.phone.PhoneLinkHost
import com.mochyy.mochymusic.link.phone.PhonePairing
import com.mochyy.mochymusic.lyrics.LyricsHelper
import kotlinx.coroutines.launch

// one run of mochy on the car screen: binds the music service while it lasts and starts on the tabs
@UnstableApi
class CarSession(
    private val database: MusicDatabase,
    private val lyricsHelper: LyricsHelper,
    private val pairing: PhonePairing,
    private val link: PhoneLinkHost,
) : Session() {
    private var app: CarApp? = null

    override fun onCreateScreen(intent: Intent): Screen {
        val context = carContext
        // The legacy custom car screens read Room directly, independently of
        // MusicService's entitlement checks. Do not expose that library surface
        // in a protected phone release until car-session isolation is audited.
        if (com.mochyy.mochymusic.guardian.GuardianGate.v2Enforced) {
            return object : Screen(context) {
                override fun onGetTemplate(): androidx.car.app.model.Template =
                    androidx.car.app.model.MessageTemplate.Builder("Open VOID Music on your phone. Custom car screens are not available in this protected build.")
                        .setTitle("VOID Music")
                        .setHeaderAction(androidx.car.app.model.Action.APP_ICON)
                        .build()
            }
        }
        val playback = CarPlayback(context.applicationContext, database, lifecycleScope)
        val car = CarApp(
            carContext = context,
            scope = lifecycleScope,
            playback = playback,
            catalog = CarCatalog(context.applicationContext, database),
            images = CarImages(context.applicationContext),
            lyrics = CarLyricsSource(database, lyricsHelper),
            pairing = pairing,
            link = link,
        )
        app = car
        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onCreate(owner: LifecycleOwner) = playback.bind()

                override fun onDestroy(owner: LifecycleOwner) {
                    playback.unbind()
                    app = null
                }
            },
        )
        lifecycleScope.launch { playback.service.collect { if (it != null) car.registerSession() } }
        if (wantsPlayer(intent)) car.showNowPlaying()
        return CarTabsScreen(car)
    }

    // android auto asks for the player, from its own now playing card or the mini control bar
    override fun onNewIntent(intent: Intent) {
        if (wantsPlayer(intent)) app?.showNowPlaying()
    }

    private fun wantsPlayer(intent: Intent) = intent.action == MediaConstants.ACTION_SHOW_MEDIA_PLAYBACK
}
