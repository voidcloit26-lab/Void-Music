package com.mochyy.mochymusic.guardian

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

/** Installation-local account binding. Sign-out never erases this marker.
 * Use only after the server has authenticated the account and signed its lease.
 * This intentionally prevents a second account accessing a shared library. */
internal object GuardianLocalLibraryOwner {
    private val lock = Any()
    // Disk evidence alone cannot establish a verified owner in this process.
    private var verifiedIdentity: LegacyOwnerIdentity? = null
    private fun file(context: Context) = AtomicFile(File(context.applicationContext.noBackupFilesDir,
        "guardian_local_library_owner_v1"))
    private fun read(storage: AtomicFile): String? = try {
        storage.openRead().use { input ->
            require(input.channel.size() == 32L)
            String(input.readBytes(), Charsets.US_ASCII)
        }
    } catch (e: FileNotFoundException) {
        if (storage.baseFile.exists() || File(storage.baseFile.path + ".bak").exists() ||
            File(storage.baseFile.path + ".new").exists()) throw e
        null
    }

    // Keep the old owner marker byte-for-byte compatible with installed 1306.
    private fun identityFile(context: Context) = AtomicFile(File(context.applicationContext.noBackupFilesDir,
        "guardian_legacy_owner_identity_v1"))

    private fun readIdentity(storage: AtomicFile, account: String): LegacyOwnerIdentity? = try {
        storage.openRead().use { input ->
            require(input.channel.size() == LegacyOwnerIdentity.EncodedSize.toLong())
            LegacyOwnerIdentity.decode(String(input.readBytes(), Charsets.US_ASCII), account)
        }
    } catch (e: FileNotFoundException) {
        if (storage.baseFile.exists() || File(storage.baseFile.path + ".bak").exists() ||
            File(storage.baseFile.path + ".new").exists()) throw e
        null
    }

    /** Called only after a signed lease and owner marker have both been verified.
     * Missing identity evidence can be recorded; conflicting or unreadable
     * evidence is never silently replaced. Failure disables future enrollment,
     * not the existing single-owner playback entitlement. */
    fun recordVerifiedSubject(context: Context, account: String, subject: String): Boolean = synchronized(lock) {
        verifiedIdentity = null
        runCatching {
            require(read(file(context)) == account)
            val expected = LegacyOwnerIdentity.fromVerified(account, subject)
            val storage = identityFile(context)
            val existing = readIdentity(storage, account)
            if (existing != null) {
                if (existing.encode() != expected.encode()) return@runCatching false
                verifiedIdentity = expected
                return@runCatching true
            }
            val stream = storage.startWrite()
            try {
                stream.write(expected.encode().toByteArray(Charsets.US_ASCII))
                storage.finishWrite(stream)
            } catch (e: Exception) {
                storage.failWrite(stream)
                throw e
            }
            if (readIdentity(storage, account)?.encode() != expected.encode()) return@runCatching false
            verifiedIdentity = expected
            true
        }.getOrDefault(false)
    }

    /** Routing evidence only. The caller must obtain a verified live Clerk
     * session and use explicit secondary enrollment, never a fallback login. */
    fun secondaryEnrollment(context: Context, subject: String, session: String): SecondaryEnrollmentScope? =
        synchronized(lock) {
            runCatching {
                val account = requireNotNull(read(file(context)))
                val owner = requireNotNull(readIdentity(identityFile(context), account))
                val verified = requireNotNull(verifiedIdentity)
                require(owner.encode() == verified.encode())
                SecondaryEnrollmentScope.forVerifiedSecondary(subject, session, verified)
            }.getOrNull()
        }

    fun status(context: Context, account: String): LocalLibraryBinding.Status = synchronized(lock) {
        runCatching { LocalLibraryBinding.status(read(file(context)), account) }
            .getOrDefault(LocalLibraryBinding.Status.UNAVAILABLE)
    }

    fun claim(context: Context, account: String, confirmed: Boolean): Boolean = synchronized(lock) {
        runCatching {
            val storage = file(context)
            val state = LocalLibraryBinding.status(read(storage), account)
            if (!LocalLibraryBinding.canUse(state, confirmed)) return@runCatching false
            if (state == LocalLibraryBinding.Status.MATCH) return@runCatching true
            val stream = storage.startWrite()
            try {
                stream.write(account.toByteArray(Charsets.US_ASCII))
                storage.finishWrite(stream)
            } catch (e: Exception) {
                storage.failWrite(stream)
                throw e
            }
            read(storage) == account
        }.getOrDefault(false)
    }
}
