package com.mochyy.mochymusic.guardian

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.mochyy.mochymusic.BuildConfig
import java.security.MessageDigest

/**
 * Official Guardian service client identity, not a DRM boundary.
 * An independently rebuilt client can use its own service configuration.
 * A patched client can bypass local checks; backend authorization remains mandatory.
 */
internal object GuardianOfficialClient {
    private const val PACKAGE = "online.voidbot.music"
    // Public fingerprint of the permanent VOID distribution certificate.
    private const val CERT_SHA256 = "775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84"
    @Volatile private var verified = false

    internal fun matches(packageName: String, currentSignerDigests: List<String>): Boolean =
        packageName == PACKAGE && currentSignerDigests == listOf(CERT_SHA256)

    @Suppress("DEPRECATION")
    fun allowed(context: Context): Boolean {
        // Leave local/default builds and the isolated fast QA variant unchanged.
        if (!BuildConfig.VOID_GUARDIAN_V2_ENFORCED || BuildConfig.BUILD_TYPE != "release") return true
        if (context.packageName != PACKAGE) return false
        if (verified) return true
        val result = runCatching {
            val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
                else PackageManager.GET_SIGNATURES
            val info = context.packageManager.getPackageInfo(context.packageName, flag)
            val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners
                else info.signatures
            val digests = requireNotNull(signatures).map { signature ->
                MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                    .joinToString("") { "%02x".format(it.toInt() and 255) }
            }
            matches(context.packageName, digests)
        }.getOrDefault(false)
        // A package replacement terminates its process. Cache only successful checks.
        if (result) verified = true
        return result
    }
}
