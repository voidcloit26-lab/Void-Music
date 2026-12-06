import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import com.android.build.api.dsl.ApplicationExtension
import java.util.Properties
import java.security.KeyStore
import java.security.MessageDigest
import java.net.URL
import java.net.URI
import java.security.KeyFactory
import java.security.AlgorithmParameters
import java.security.interfaces.ECPublicKey
import java.security.spec.X509EncodedKeySpec
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.util.Base64

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localProperties.load(localPropertiesFile.inputStream())
}
// Explicit opt-in for the disconnected Clerk integration candidate.
val clerkQaEnabled = System.getenv("VOID_CLERK_QA_ENABLED") == "true"
val nativeRpcApproved = System.getenv("VOID_NATIVE_RPC_AUTHORIZED_PRIVATE_TEST") == "true"
val nativeRpcAarPath = System.getenv("VOID_NATIVE_RPC_AAR")
val nativeRpcAar = nativeRpcAarPath?.let { file(it) }
require(!nativeRpcApproved || (nativeRpcAar != null && nativeRpcAar.isFile)) {
    "Authorized private native RPC test requires a local SDK AAR"
}
require(nativeRpcApproved || nativeRpcAarPath == null) {
    "SDK file must not be supplied without explicit private-test authorization"
}
if (nativeRpcApproved) {
    val digest = MessageDigest.getInstance("SHA-256")
    requireNotNull(nativeRpcAar).inputStream().use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    val hash = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    require(hash == "ea4c080cc7c5ddeccab58f3bdf5682a3e18a7a84a815bb0f33609bfcafba3f99") {
        "Unexpected Discord SDK; use verified private test release"
    }
}
plugins {
    id("com.android.application")
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.protobufPlugin)
}

extensions.configure<ApplicationExtension> {
    namespace = "com.mochyy.mochymusic"
    compileSdk = 37
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "online.voidbot.music"
        minSdk = 24
        targetSdk = 37
        val stableUpdate = System.getenv("VOID_STABLE_UPDATE_ENABLED") == "true"
        // Native masking or R8 cannot protect a long-lived secret distributed to clients.
        // Fail before generating any secret-bearing BuildConfig or native header.
        if (stableUpdate || System.getenv("VOID_GUARDIAN_V2_ENFORCED") == "true") {
            for (name in listOf("LASTFM_SECRET", "LIBREFM_SECRET", "MODULE_STORE_KEY")) {
                require(localProperties.getProperty(name).isNullOrBlank() &&
                    System.getenv(name).isNullOrBlank()) {
                    "Protected client cannot embed a private integration credential: $name"
                }
            }
        }
        val stableVersionCode = System.getenv("VOID_STABLE_VERSION_CODE")
        val stableVersionName = System.getenv("VOID_STABLE_VERSION_NAME")
        val stableReleaseKey = System.getenv("VOID_RELEASE_POLICY_PUBLIC_KEY") ?: ""
        val stableApkOrigin = System.getenv("VOID_RELEASE_APK_ORIGIN") ?: ""
        require(!stableUpdate || ((stableVersionCode?.toIntOrNull() ?: 0) in 74..2100000000 &&
            stableVersionName?.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")) == true &&
            stableReleaseKey.matches(Regex("[A-Za-z0-9_-]{64,256}")) &&
            stableApkOrigin.matches(Regex("https://[A-Za-z0-9.-]+/?")))) {
            "Stable update builds require a version, HTTPS APK origin and pinned release-policy public key"
        }
        versionCode = if (stableUpdate) requireNotNull(stableVersionCode).toInt() else 81
        versionName = if (stableUpdate) requireNotNull(stableVersionName) else "8.4.14 build#1309"
        buildConfigField("Boolean", "VOID_STABLE_UPDATE_ENABLED", stableUpdate.toString())
        buildConfigField("String", "VOID_RELEASE_POLICY_PUBLIC_KEY", "\"$stableReleaseKey\"")
        buildConfigField("String", "VOID_RELEASE_APK_ORIGIN", "\"$stableApkOrigin\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        // LastFM API keys from local.properties locally, GitHub Secrets on CI. never commit them
        val lastFmKey = localProperties.getProperty("LASTFM_API_KEY") ?: System.getenv("LASTFM_API_KEY") ?: ""
        val lastFmSecret = localProperties.getProperty("LASTFM_SECRET") ?: System.getenv("LASTFM_SECRET") ?: ""

        buildConfigField("String", "LASTFM_API_KEY", "\"$lastFmKey\"")
        buildConfigField("String", "LASTFM_SECRET", "\"$lastFmSecret\"")

        // the module store key stays out of BuildConfig/DEX and goes straight into a generated native C++ header with a per-build mask
        val storeKey = localProperties.getProperty("MODULE_STORE_KEY") ?: System.getenv("MODULE_STORE_KEY") ?: ""
        val hasReleaseKeystore = System.getenv("STORE_PASSWORD") != null &&
            System.getenv("KEY_ALIAS") != null &&
            System.getenv("KEY_PASSWORD") != null &&
            file("keystore/release.keystore").exists()
        require(!stableUpdate || hasReleaseKeystore) { "Stable builds require permanent APK signing" }
        require(stableUpdate || (stableReleaseKey.isEmpty() && stableApkOrigin.isEmpty())) {
            "Do not supply stable release configuration to internal test builds"
        }
        val expectedCertBytes: ByteArray = when {
            hasReleaseKeystore -> runCatching {
                val ks = KeyStore.getInstance(KeyStore.getDefaultType())
                file("keystore/release.keystore").inputStream().use { ks.load(it, System.getenv("STORE_PASSWORD").toCharArray()) }
                val cert = ks.getCertificate(System.getenv("KEY_ALIAS"))
                MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            }.getOrDefault(ByteArray(0))
            else -> (localProperties.getProperty("OFFICIAL_SIGNING_CERT_SHA256") ?: System.getenv("OFFICIAL_SIGNING_CERT_SHA256") ?: "")
                .trim().replace(":", "").lowercase()
                .takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
                ?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray() ?: ByteArray(0)
        }
        if (stableUpdate) {
            val pinned = System.getenv("OFFICIAL_SIGNING_CERT_SHA256") ?: ""
            require(pinned.matches(Regex("[a-f0-9]{64}"))) { "Stable APK certificate pin required" }
            require(expectedCertBytes.size == 32 && expectedCertBytes.joinToString("") { "%02x".format(it.toInt() and 255) } == pinned) {
                "Release keystore does not match the permanent certificate pin"
            }
        }
        val storeKeyBytes = storeKey.toByteArray(Charsets.UTF_8)
        val storeGuardDir = layout.buildDirectory.dir("generated/store_guard").get().asFile
        storeGuardDir.mkdirs()
        fun deriveMask(seed: String, length: Int): ByteArray {
            if (length <= 0) return ByteArray(0)
            val out = ByteArray(length)
            val sha = MessageDigest.getInstance("SHA-256")
            var offset = 0
            var block = 0
            while (offset < length) {
                val digest = sha.digest("$seed#$block".toByteArray(Charsets.UTF_8))
                val take = minOf(digest.size, length - offset)
                System.arraycopy(digest, 0, out, offset, take)
                offset += take
                block++
            }
            return out
        }
        fun toCArray(bytes: ByteArray): String =
            if (bytes.isEmpty()) "0" else bytes.joinToString(", ") { "0x%02xu".format(it.toInt() and 0xff) }
        val keyMask = deriveMask("store-key:${storeKey.length}:${storeKey.hashCode()}", storeKeyBytes.size)
        val maskedKey = ByteArray(storeKeyBytes.size) { i ->
            ((storeKeyBytes[i].toInt() xor keyMask[i].toInt() xor (i * 0x5A + 0xA5)) and 0xff).toByte()
        }
        val certMask = deriveMask("store-cert:${expectedCertBytes.contentHashCode()}", 32)
        val maskedCert = ByteArray(32) { i ->
            val raw = if (i < expectedCertBytes.size) expectedCertBytes[i].toInt() else 0
            ((raw xor certMask[i].toInt() xor (i * 0x3D + 0x71)) and 0xff).toByte()
        }
        val headerContent = buildString {
            appendLine("#pragma once")
            appendLine("#include <cstddef>")
            appendLine("#include <cstdint>")
            appendLine("namespace {")
            appendLine("constexpr size_t kStoreKeyLen = ${storeKeyBytes.size}u;")
            appendLine("constexpr uint8_t kStoreMask[${maxOf(1, keyMask.size)}] = { ${toCArray(keyMask)} };")
            appendLine("constexpr uint8_t kStoreData[${maxOf(1, maskedKey.size)}] = { ${toCArray(maskedKey)} };")
            appendLine("constexpr int kRequireReleasePackage = ${if (hasReleaseKeystore) 1 else 0};")
            appendLine("constexpr int kHasExpectedCert = ${if (expectedCertBytes.size == 32) 1 else 0};")
            appendLine("constexpr uint8_t kExpectedCertMask[32] = { ${toCArray(certMask)} };")
            appendLine("constexpr uint8_t kExpectedCertData[32] = { ${toCArray(maskedCert)} };")
            appendLine("}")
        }
        val headerFile = File(storeGuardDir, "store_guard_data.h")
        if (!headerFile.exists() || headerFile.readText() != headerContent) {
            headerFile.writeText(headerContent)
        }
        externalNativeBuild {
            cmake {
                arguments += "-DSTORE_GUARD_DIR=${storeGuardDir.absolutePath}"
            }
        }

        // Libre.fm the same way. It takes any 32-character key and never checks the secret, so a
        // build without its own (a fork, a CI run with no secrets) gets one made from the app id
        // instead of losing Libre.fm
        fun libreFmStandIn(name: String) = MessageDigest.getInstance("MD5")
            .digest("$applicationId.librefm.$name".toByteArray()).joinToString("") { "%02x".format(it) }
        val libreFmKey = localProperties.getProperty("LIBREFM_API_KEY")
            ?: System.getenv("LIBREFM_API_KEY")?.takeIf { it.isNotEmpty() } ?: libreFmStandIn("key")
        val libreFmSecret = localProperties.getProperty("LIBREFM_SECRET")
            ?: System.getenv("LIBREFM_SECRET")?.takeIf { it.isNotEmpty() } ?: libreFmStandIn("secret")
        buildConfigField("String", "LIBREFM_API_KEY", "\"$libreFmKey\"")
        buildConfigField("String", "LIBREFM_SECRET", "\"$libreFmSecret\"")

        // The Discord app Mochy signs in through (Developer Portal → your app → Application ID).
        // Discord sends the login back to discord-<id>:/authorize/callback, so the manifest needs it too.
        // Without one, the Discord page says so instead of opening a login that can't come back.
        // Public identifier for the supported native Rich Presence integration.
        // Keep the legacy gateway configuration separate until its replacement is verified.
        buildConfigField("String", "VOID_DISCORD_APPLICATION_ID", "\"1553388915300245594\"")
        buildConfigField("Boolean", "VOID_NATIVE_RPC_INCLUDED", nativeRpcApproved.toString())
        externalNativeBuild { cmake { arguments += "-DVOID_NATIVE_RPC=${if (nativeRpcApproved) "ON" else "OFF"}" } }

        // Development opt-in: never point an enforced build at an arbitrary runtime origin.
        val guardianEnforced = (localProperties.getProperty("VOID_GUARDIAN_ENFORCED")
            ?: System.getenv("VOID_GUARDIAN_ENFORCED") ?: "false") == "true"
        val guardianOrigin = localProperties.getProperty("VOID_GUARDIAN_ORIGIN")
            ?: System.getenv("VOID_GUARDIAN_ORIGIN") ?: ""
        val guardianPublicKey = localProperties.getProperty("VOID_GUARDIAN_PUBLIC_KEY")
            ?: System.getenv("VOID_GUARDIAN_PUBLIC_KEY") ?: ""
        require(guardianOrigin.isEmpty() || guardianOrigin.matches(Regex("https://[A-Za-z0-9.-]+/?")))
        require(guardianPublicKey.isEmpty() || guardianPublicKey.matches(Regex("[A-Za-z0-9_-]{1,256}")))
        require(!guardianEnforced || (guardianOrigin.isNotEmpty() && guardianPublicKey.isNotEmpty())) {
            "Guardian enforced builds require an HTTPS origin and pinned public signing key"
        }
        // Production is explicit, never inferred from a release build or signing.
        // Keep staging reproducible; require independent public configuration
        // before a production client can be compiled.
        val productionGuardian = System.getenv("VOID_V2_PRODUCTION_ENABLED") == "true"
        val stageAccountOrigin = "https://void-guardian-v2-stage-sync.onrender.com"
        val stageBusinessOrigin = "https://void-guardian-v2-business-stage.onrender.com"
        val stageLeaseKey = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEQd2EkFTXZBKBZW0S2HRm2kVFUFUjS9KmxUHDa1c8RktpEJ-gcHU33Z5UmiXk5p2pVi-R1tZI4NpuEGBOV3z8Cw"
        val stageClerkKey = "pk_test_bGl2aW5nLXRhZHBvbGUtNTE4Mi5jbGVyay5hY2NvdW50cy5kZXYk"
        val prodVariables = listOf("VOID_V2_PRODUCTION_ORIGIN", "VOID_V2_PRODUCTION_BUSINESS_ORIGIN",
            "VOID_V2_PRODUCTION_LEASE_PUBLIC_KEY", "VOID_V2_PRODUCTION_CLERK_PUBLISHABLE_KEY")
        require(productionGuardian || prodVariables.none { !System.getenv(it).isNullOrEmpty() }) {
            "Production Guardian settings require explicit production mode"
        }
        require(!productionGuardian || (stableUpdate && clerkQaEnabled && System.getenv("VOID_GUARDIAN_V2_ENFORCED") == "true")) {
            "Production Guardian requires stable signing, Clerk and enforced V2"
        }
        val accountOrigin = if (productionGuardian) System.getenv(prodVariables[0]).orEmpty() else stageAccountOrigin
        val businessOrigin = if (productionGuardian) System.getenv(prodVariables[1]).orEmpty() else stageBusinessOrigin
        val leaseKey = if (productionGuardian) System.getenv(prodVariables[2]).orEmpty() else stageLeaseKey
        val clerkQaKey = when {
            productionGuardian -> System.getenv(prodVariables[3]).orEmpty()
            clerkQaEnabled -> System.getenv("VOID_CLERK_QA_PUBLISHABLE_KEY").orEmpty()
            else -> ""
        }
        if (productionGuardian) {
            // Production must be an in-place upgrade of the accepted private 1309 baseline.
            require((stableVersionCode?.toIntOrNull() ?: 0) > 81) {
                "Production version code must exceed private QA build 1309"
            }
            require(System.getenv("OFFICIAL_SIGNING_CERT_SHA256") ==
                "775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84") {
                "Production must retain the established permanent APK signing certificate"
            }
            // Private SDK test permission is not a public redistribution license.
            require(!nativeRpcApproved && nativeRpcAarPath == null) {
                "Private-test Discord SDK must not be included in production"
            }
            fun validateOrigin(origin: String) {
                require(origin.matches(Regex("https://[a-z0-9](?:[a-z0-9.-]{0,251}[a-z0-9])?"))) { "Expected canonical HTTPS production origin" }
                val host = URI(origin).host ?: error("Invalid production host")
                require(host.contains('.') && host.split('.').all { it.isNotEmpty() && it.length <= 63 && !it.startsWith('-') && !it.endsWith('-') })
                require(host !in listOf(URI(stageAccountOrigin).host, URI(stageBusinessOrigin).host)) {
                    "Production must not target the staging service"
                }
            }
            validateOrigin(accountOrigin)
            validateOrigin(businessOrigin)
            require(accountOrigin != businessOrigin && stableApkOrigin == accountOrigin) {
                "Separate production owner service and matching authenticated APK origin required"
            }
            require(clerkQaKey.matches(Regex("pk_live_[A-Za-z0-9+/=_-]{8,512}")) &&
                System.getenv("VOID_CLERK_QA_PUBLISHABLE_KEY").isNullOrEmpty()) { "Production Clerk key required; do not supply QA key" }
            fun p256Key(value: String): ECPublicKey {
                require(value.matches(Regex("[A-Za-z0-9_-]{64,256}")))
                val bytes = Base64.getUrlDecoder().decode(value)
                require(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) == value)
                val key = KeyFactory.getInstance("EC")
                    .generatePublic(X509EncodedKeySpec(bytes)) as ECPublicKey
                val expected = AlgorithmParameters.getInstance("EC").apply {
                    init(ECGenParameterSpec("secp256r1"))
                }.getParameterSpec(ECParameterSpec::class.java)
                require(key.params.curve == expected.curve && key.params.generator == expected.generator &&
                    key.params.order == expected.order && key.params.cofactor == expected.cofactor)
                return key
            }
            val lease = p256Key(leaseKey)
            val release = p256Key(stableReleaseKey)
            val staging = p256Key(stageLeaseKey)
            require(lease.w != staging.w && release.w != staging.w && lease.w != release.w) {
                "Production lease and release keys must be separate from each other and staging"
            }
        } else {
            require((!clerkQaEnabled && clerkQaKey.isEmpty()) || clerkQaKey == stageClerkKey) {
                "Unexpected Clerk development publishable key"
            }
        }
        buildConfigField("Boolean", "VOID_V2_PRODUCTION_ENABLED", productionGuardian.toString())
        buildConfigField("String", "VOID_V2_ACCOUNT_ORIGIN", "\"$accountOrigin\"")
        buildConfigField("String", "VOID_V2_BUSINESS_ORIGIN", "\"$businessOrigin\"")
        buildConfigField("String", "VOID_V2_LEASE_PUBLIC_KEY", "\"$leaseKey\"")
        buildConfigField("String", "VOID_CLERK_QA_PUBLISHABLE_KEY", "\"$clerkQaKey\"")
        buildConfigField("Boolean", "VOID_CLERK_QA_ENABLED", clerkQaEnabled.toString())
        manifestPlaceholders["voidClerkQaEnabled"] = clerkQaEnabled.toString()
        val guardianV2Enforced = System.getenv("VOID_GUARDIAN_V2_ENFORCED") == "true"
        require(!guardianV2Enforced || (clerkQaEnabled && !guardianEnforced)) {
            "V2 staging gate requires Clerk enabled and V1 disabled"
        }
        require(!stableUpdate || guardianV2Enforced) { "Stable updates require Guardian V2 enforcement" }
        // A signed, enforced release may connect to the official service only
        // with the independently pinned permanent distribution certificate.
        if (guardianV2Enforced && hasReleaseKeystore) {
            val permanentPin = "775089dff319005af0bd78aa0e6ffe9bad1b264d55e8eec4f961d2bf94d43f84"
            require(expectedCertBytes.size == 32 &&
                expectedCertBytes.joinToString("") { "%02x".format(it.toInt() and 255) } == permanentPin) {
                "Guardian official release signing identity mismatch"
            }
        }
        buildConfigField("Boolean", "VOID_GUARDIAN_V2_ENFORCED", guardianV2Enforced.toString())
        manifestPlaceholders["voidAllowBackup"] = (!guardianV2Enforced).toString()
        manifestPlaceholders["voidCleartextTraffic"] = (!guardianV2Enforced).toString()
        manifestPlaceholders["voidCarServiceEnabled"] = (!guardianV2Enforced).toString()
        manifestPlaceholders["voidNetworkSecurityConfig"] = if (guardianV2Enforced) "@xml/guardian_network_security_config" else "@xml/network_security_config"
        manifestPlaceholders["voidFullBackupContent"] = if (guardianV2Enforced) "@xml/guardian_no_backup_rules" else "@xml/backup_rules"
        manifestPlaceholders["voidDataExtractionRules"] = if (guardianV2Enforced) "@xml/guardian_no_data_transfer" else "@xml/data_extraction_rules"
        buildConfigField("Boolean", "VOID_GUARDIAN_ENFORCED", guardianEnforced.toString())
        buildConfigField("String", "VOID_GUARDIAN_ORIGIN", "\"$guardianOrigin\"")
        buildConfigField("String", "VOID_GUARDIAN_PUBLIC_KEY", "\"$guardianPublicKey\"")
        // Profile linking uses the same public application identifier as native presence.
        val discordClientId = "1553388915300245594"
        buildConfigField("String", "DISCORD_CLIENT_ID", "\"$discordClientId\"")
        manifestPlaceholders["discordRedirectScheme"] =
            if (discordClientId.isNotBlank()) "discord-$discordClientId" else "mochy-discord-unset"

        // the dropbox and microsoft apps cloud backups sign in through (setup in docs/notes/backup.md), a blank one shows "not set up"
        val dropboxAppKey = localProperties.getProperty("DROPBOX_APP_KEY") ?: System.getenv("DROPBOX_APP_KEY") ?: ""
        val oneDriveClientId = localProperties.getProperty("ONEDRIVE_CLIENT_ID") ?: System.getenv("ONEDRIVE_CLIENT_ID") ?: ""
        buildConfigField("String", "DROPBOX_APP_KEY", "\"$dropboxAppKey\"")
        buildConfigField("String", "ONEDRIVE_CLIENT_ID", "\"$oneDriveClientId\"")

//add nightly build label support
        val isNightly = project.hasProperty("nightly") && project.property("nightly") == "true"
        buildConfigField("Boolean", "IS_NIGHTLY", isNightly.toString())

        // When this build's code was made (its commit, not the wall clock, so it only changes with the
        // code). The Developer space counts issues, commits and releases since then.
        val buildTimeMillis = runCatching {
            providers.exec {
                commandLine("git", "log", "-1", "--format=%ct")
                isIgnoreExitValue = true
            }.standardOutput.asText.get().trim().toLong() * 1000L
        }.getOrDefault(0L)
        buildConfigField("long", "BUILD_TIME_MILLIS", "${buildTimeMillis}L")
    }
    

    flavorDimensions += listOf("abi", "variant")
    productFlavors {
        // FOSS variant (default) - self-updating, no Google Play Services
        create("foss") {
            dimension = "variant"
            isDefault = true
            buildConfigField("Boolean", "CAST_AVAILABLE", "false")
        }

        // F-Droid variant - F-Droid policy compliant (strips package install permissions)
        create("fdroid") {
            dimension = "variant"
            buildConfigField("Boolean", "CAST_AVAILABLE", "false")
        }

        // GMS variant - with Google Cast support (requires Google Play Services)
        create("gms") {
            dimension = "variant"
            buildConfigField("Boolean", "CAST_AVAILABLE", "true")
        }
        
        create("universal") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"universal\"")
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }
        }
        create("arm64") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"arm64\"")
            ndk { abiFilters += "arm64-v8a" }
        }
        create("armeabi") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"armeabi\"")
            ndk { abiFilters += "armeabi-v7a" }
        }
        create("x86") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"x86\"")
            ndk { abiFilters += "x86" }
        }
        create("x86_64") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"x86_64\"")
            ndk { abiFilters += "x86_64" }
        }
    }

    sourceSets {
        getByName("main").kotlin.directories.add(if (clerkQaEnabled) "src/clerkQa/kotlin" else "src/clerkOff/kotlin")
        if (clerkQaEnabled) getByName("test").kotlin.directories.add("src/clerkQaTest/kotlin")
        getByName("fdroid") {
            java.directories.add("src/foss/kotlin")
            res.directories.add("src/foss/res")
        }
    }

    // Release signing only works when the CI secrets are present. Locally they are not, which
    // used to make `assembleRelease` unbuildable and left debug as the only variant anyone ever
    // ran — and a debug Compose build is several times slower per frame than release, so all
    // local performance impressions were being formed against the wrong binary.
    val hasReleaseSigning = System.getenv("STORE_PASSWORD") != null &&
        System.getenv("KEY_ALIAS") != null &&
        System.getenv("KEY_PASSWORD") != null &&
        file("keystore/release.keystore").exists()

    signingConfigs {
        create("persistentDebug") {
            storeFile = file("persistent-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file("keystore/release.keystore")
                storePassword = System.getenv("STORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
        getByName("debug") {
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            storePassword = "android"
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = true
            isDebuggable = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Never silently sign a distribution release with a test/debug key.
            // The separate fast/profileable builds remain available for local testing.
            signingConfig = if (hasReleaseSigning) signingConfigs.getByName("release") else null
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
        }

        // Release-identical performance with the profiler still attachable.
        //
        // `isDebuggable = false` is what makes release fast (ART will not JIT-deopt, R8 output
        // runs as shipped), but it also locks out Studio's profiler and Perfetto's app-level
        // tracks. `isProfileable` re-opens exactly those without turning debuggability back on,
        // so frame timings measured here are the ones users actually get.
        //
        // Installs alongside debug and release under its own applicationId, so all three can sit
        // on the device at once.
        create("profileable") {
            initWith(getByName("release"))
            applicationIdSuffix = ".profileable"
            isProfileable = true
            signingConfig = signingConfigs.getByName("debug")
            // The provider modules only publish debug/release variants; without this, resolving
            // a "profileable" variant of :providers:* fails.
            matchingFallbacks += listOf("release")
            proguardFiles("proguard-profileable.pro")
        }

        // not debuggable so ART uses the baseline profile, but no r8, so it builds about as fast as debug
        create("fast") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".fast"
            isDebuggable = false
            isProfileable = true
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
            // the provider modules only publish debug and release variants
            matchingFallbacks += listOf("debug")
        }
    }

    // audio pass's direct usb driver and aaudio exclusive output (app/src/main/cpp)
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(21)
        compilerOptions {
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        prefab = nativeRpcApproved
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        lintConfig = file("lint.xml")
        warningsAsErrors = false
        abortOnError = false
        checkDependencies = false
    }

    androidResources {
        generateLocaleConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
            keepDebugSymbols += listOf(
                "**/libandroidx.graphics.path.so",
                "**/libdatastore_shared_counter.so"
            )
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/NOTICE.md"
            excludes += "META-INF/CONTRIBUTORS.md"
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/io.netty.versions.properties"
            excludes += "META-INF/*.version"
            excludes += "META-INF/CHANGES"
            excludes += "META-INF/README.md"
            excludes += "META-INF/proguard/**"
            excludes += "META-INF/maven/**"
            excludes += "META-INF/com.android.tools/**"
            excludes += "DebugProbesKt.bin"
            excludes += "google/protobuf/**"
            excludes += "src/google/protobuf/**"
            excludes += "**/*.proto"
        }
    }
}

protobuf {
    protoc {
        artifact = "com.google.protobuf:protoc:${libs.versions.protobuf.get()}"
    }
    generateProtoTasks {
        all().forEach { task ->
            task.builtins {
                create("java") {
                    option("lite")
                }
                create("kotlin") {
                    option("lite")
                }
            }
        }
    }
}

// Compose compiler tuning.
//
// includeSourceInformation is what makes every composable group emit source-position metadata
// and sourceInformationMarkerStart/End calls. That is required for the layout inspector and is
// on by default, but in a shipping build it is pure per-composition overhead. Keeping it on for
// debug preserves tooling; turning it off for release removes the cost where it matters.
//
// The metrics/reports destinations are opt-in via -PcomposeMetrics so normal builds are
// unaffected. Run with:
//   ./gradlew assembleUniversalFossRelease -PcomposeMetrics
// then read build/compose-reports/*-composables.txt to see which composables are non-skippable
// and which parameters are inferred unstable.
composeCompiler {
    // Computed eagerly at configuration time rather than in a provider: reading
    // gradle.startParameter during task execution is a configuration-cache violation, and this
    // project enables the configuration cache. The cache entry is keyed by task names anyway, so
    // an eager read re-evaluates correctly when the requested tasks change.
    //
    // Both release and profileable must strip source info — profileable exists precisely to
    // measure release performance, so it has to be compiled identically.
    val buildingReleaseLike = gradle.startParameter.taskNames.any { name ->
        name.contains("Release", ignoreCase = true) ||
            name.contains("Profileable", ignoreCase = true) ||
            name.contains("Fast", ignoreCase = true)
    }
    includeSourceInformation.set(!buildingReleaseLike)

    if (project.hasProperty("composeMetrics")) {
        metricsDestination.set(layout.buildDirectory.dir("compose-metrics"))
        reportsDestination.set(layout.buildDirectory.dir("compose-reports"))
    }

    // Treat these as @Immutable/@Stable without annotating them at every declaration site.
    // Compose otherwise infers List/ImmutableCollection-typed parameters as unstable, which
    // under strong skipping downgrades those composables to instance-equality comparison and
    // makes them re-run whenever a caller rebuilds the list.
    stabilityConfigurationFiles.add(
        rootProject.layout.projectDirectory.file("compose_compiler_config.conf")
    )
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=kotlin.RequiresOptIn"
        )
        suppressWarnings.set(false)
    }
}

dependencies {
    if (clerkQaEnabled) implementation("com.clerk:clerk-android-ui:1.5.0")
    if (nativeRpcApproved) implementation(files(requireNotNull(nativeRpcAar)))
    implementation(libs.guava)
    implementation(libs.coroutines.guava)
    implementation(libs.concurrent.futures)

    implementation(libs.activity)
    implementation(libs.hilt.navigation)
    implementation(libs.datastore)

    implementation(libs.compose.runtime)
    // the profiling build names every composable in system traces, so a slow frame says what it was
    "profileableImplementation"("androidx.compose.runtime:runtime-tracing:1.10.2")
    "profileableImplementation"("androidx.tracing:tracing-perfetto-binary:1.0.1")
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.util)
    // Tooling must not ship in release: it pulls in ui-tooling-data and the inspector, which
    // keep composition inspection tables reachable. Nothing in main/ imports it and there are
    // no @Preview functions, so debug-only costs us nothing.
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.compose.animation)
    implementation(libs.compose.reorderable)

    implementation(libs.viewmodel)
    implementation(libs.viewmodel.compose)
    implementation(libs.lifecycle.process)

    implementation(libs.material3)
    implementation(libs.palette)
    implementation(libs.materialKolor)

    implementation(libs.appcompat)

    implementation(libs.coil)
    implementation(libs.coil.svg)
    implementation(libs.coil.network.okhttp)

    implementation(libs.shimmer)

    implementation(libs.media3)
    implementation(libs.media3.session)
    implementation(libs.car.app)
    implementation(libs.car.app.projected)
    implementation(libs.androidx.media)
    implementation(libs.media3.hls)
    implementation(libs.media3.dash)
    implementation(libs.media3.ui)
    implementation(libs.media3.okhttp)
    // ffmpeg decodes alac (and flac, opus...) on phones that have no decoder of their own for it
    implementation(libs.media3.ffmpeg)
    // song share videos: decode the background, mix in the song, encode the mp4
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)

    // Google Cast - only included in GMS flavor (not available in F-Droid/FOSS builds)
    "gmsImplementation"(libs.media3.cast)
    "gmsImplementation"(libs.mediarouter)
    "gmsImplementation"(libs.cast.framework)

    implementation(libs.room.runtime)
    implementation(libs.kuromoji.ipadic)
    implementation(libs.tinypinyin)
    ksp(libs.room.compiler)
    implementation(libs.room.ktx)

    implementation(libs.hilt)
    implementation(libs.jsoup)
    ksp(libs.hilt.compiler)

    implementation(project(":providers:innertube"))
    implementation(project(":providers:kugou"))
    implementation(project(":providers:lrclib"))
    implementation(project(":providers:lastfm"))
    implementation(project(":providers:betterlyrics"))
    implementation(project(":providers:simpmusic"))
    implementation(project(":providers:youlyplus"))
    implementation(project(":providers:canvas"))
    implementation(project(":providers:shazamkit"))
    implementation(project(":providers:artistvideo"))
    implementation(project(":providers:applecanvas"))
    implementation(project(":providers:paxsenixlyrics"))
    implementation(project(":providers:directlyrics"))
    implementation(project(":providers:musixmatch"))
    implementation(project(":providers:genius"))
    implementation(project(":providers:wikipedia"))
    implementation(project(":modules:api"))
    implementation(project(":modules:applemusic"))
    implementation(project(":modules:monochrome"))
    implementation(project(":modules:jiosaavn"))
    implementation(project(":modules:bridge"))


    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    // finds song streams first, with mochy's own client walk as the backup (YTPlayerUtils)
    implementation(libs.innertubex)

    // Protobuf for message serialization (lite version for Android)
    implementation(libs.protobuf.javalite)
    implementation(libs.protobuf.kotlin.lite)

    coreLibraryDesugaring(libs.desugaring)
    implementation(libs.timber)
    implementation(libs.smoothCorner)
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation(libs.work.runtime.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.webkit)

    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// A protected stable configuration must never produce a debug-signed .fast or debug APK.
androidComponents {
    beforeVariants(selector().all()) { variant ->
        if (System.getenv("VOID_STABLE_UPDATE_ENABLED") == "true" && variant.buildType != "release") {
            variant.enable = false
        }
    }
}
