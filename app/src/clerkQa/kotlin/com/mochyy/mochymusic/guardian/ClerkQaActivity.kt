package com.mochyy.mochymusic.guardian

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.mochyy.mochymusic.ui.theme.MochyTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.mochyy.mochymusic.BuildConfig

/** Non-exported, explicitly opt-in staging account screen. Never grants V1 playback. */
class ClerkQaActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!BuildConfig.VOID_CLERK_QA_ENABLED || (GuardianGate.enforced && !GuardianGate.v2Enforced)) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val initialized = runCatching { ClerkQaBridge.initialize(applicationContext) }.isSuccess
        setContent {
            MochyTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (!GuardianOfficialClient.allowed(applicationContext)) {
                        Text("This installation is not an official VOID Music release. Obtain the signed APK from VOID support.")
                    } else if (initialized) {
                        ClerkGuardianQaHost(BuildConfig.VOID_V2_ACCOUNT_ORIGIN, intent.getBooleanExtra("VOID_GATE_ENTRY", false))
                    } else {
                        Text("Authentication is temporarily unavailable. Reopen VOID Music to retry.")
                    }
                }
            }
        }
    }
}
