package com.mochyy.mochymusic.guardian

import android.content.Context
import android.util.AtomicFile
import java.io.File

/** Private, owner-bound consent and last acknowledged metadata revision.
 * Keep the legacy owner's files in place. Secondary-account storage is not yet enabled.
 * Never store Clerk tokens, recovery credentials or audio here. */
internal object GuardianSyncConsent {
    private val lock = Any()

    fun owns(context: Context, account: String): Boolean =
        GuardianLocalLibraryOwner.status(context, account) == LocalLibraryBinding.Status.MATCH

    private fun storage(context: Context, account: String, extended: Boolean, history: Boolean = false): AtomicFile {
        val verifiedOwner = account.takeIf { owns(context, it) }
        val name = SyncConsentRecord.fileName(account, verifiedOwner, extended, history)
        return AtomicFile(File(context.applicationContext.noBackupFilesDir, name))
    }

    fun read(context: Context, account: String, extended: Boolean = false, history: Boolean = false): CloudSyncPolicy.Baseline? = synchronized(lock) {
        runCatching {
            val raw = storage(context, account, extended, history).openRead().use { input ->
                require(input.channel.size() <= 128)
                String(input.readBytes(), Charsets.US_ASCII)
            }
            val record = SyncConsentRecord.decode(raw, account)
            CloudSyncPolicy.Baseline(record.account, record.revision, record.digest)
        }.getOrNull()
    }

    fun write(context: Context, value: CloudSyncPolicy.Baseline, extended: Boolean = false, history: Boolean = false) = synchronized(lock) {
        val record = SyncConsentRecord.Record(value.account, value.revision, value.digest)
        val file = storage(context, value.account, extended, history)
        val stream = file.startWrite()
        try {
            stream.write(record.encode().toByteArray(Charsets.US_ASCII))
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    /** Only the selected local owner can clear its consent; a different account
     * may clear its own remote backup without touching this installation's files. */
    fun clear(context: Context, account: String, extended: Boolean = false, history: Boolean = false) = synchronized(lock) {
        if (!owns(context, account)) return@synchronized
        storage(context, account, extended, history).delete()
    }
}
