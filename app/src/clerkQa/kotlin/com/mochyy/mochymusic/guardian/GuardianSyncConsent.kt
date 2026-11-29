package com.mochyy.mochymusic.guardian

import android.content.Context
import android.util.AtomicFile
import java.io.File

/** Private, account-scoped consent and last acknowledged metadata revision.
 * Never store Clerk tokens, recovery credentials or audio here. */
internal object GuardianSyncConsent {
    private val lock = Any()
    private fun storage(context: Context, extended: Boolean) = AtomicFile(File(context.applicationContext.noBackupFilesDir,
        if (extended) "guardian_extended_sync_baseline_v4" else "guardian_sync_baseline_v3"))
    fun read(context: Context, account: String, extended: Boolean = false): CloudSyncPolicy.Baseline? = synchronized(lock) {
        runCatching {
            val values = storage(context, extended).openRead().use { input ->
                require(input.channel.size() <= 128)
                String(input.readBytes(), Charsets.US_ASCII).split("\n")
            }
            require(values.size == 3 && values[0] == account && account.matches(Regex("[a-f0-9]{32}")))
            val revision = values[1].toLong()
            require(revision in 1 until Long.MAX_VALUE && values[2].matches(Regex("[a-f0-9]{64}")))
            CloudSyncPolicy.Baseline(account, revision, values[2])
        }.getOrNull()
    }
    fun write(context: Context, value: CloudSyncPolicy.Baseline, extended: Boolean = false) = synchronized(lock) {
        require(value.account.matches(Regex("[a-f0-9]{32}")) &&
            value.revision in 1 until Long.MAX_VALUE && value.digest.matches(Regex("[a-f0-9]{64}")))
        val file = storage(context, extended)
        val stream = file.startWrite()
        try {
            stream.write("${value.account}\n${value.revision}\n${value.digest}".toByteArray(Charsets.US_ASCII))
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
    fun clear(context: Context, extended: Boolean = false) = synchronized(lock) { storage(context, extended).delete() }
}
