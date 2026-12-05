package com.mochyy.mochymusic.guardian

/** Strict account binding for persisted backup consent; no credentials or media. */
internal object SyncConsentRecord {
    private val accountId = Regex("[a-f0-9]{32}")
    private val digestId = Regex("[a-f0-9]{64}")

    data class Record(val account: String, val revision: Long, val digest: String) {
        init {
            require(accountId.matches(account) && revision in 1 until Long.MAX_VALUE && digestId.matches(digest))
        }
        fun encode(): String = "$account\n$revision\n$digest"
    }

    fun fileName(account: String, persistedOwner: String?, extended: Boolean,
                  history: Boolean = false): String {
        require(accountId.matches(account) && persistedOwner == account)
        require(!(extended && history))
        return when {
            history -> "guardian_history_sync_baseline_v1"
            extended -> "guardian_extended_sync_baseline_v4"
            else -> "guardian_sync_baseline_v3"
        }
    }

    fun decode(raw: String, expectedAccount: String): Record {
        require(accountId.matches(expectedAccount) && raw.length <= 128)
        val fields = raw.split('\n')
        require(fields.size == 3 && fields[0] == expectedAccount)
        val record = Record(fields[0], fields[1].toLong(), fields[2])
        require(record.encode() == raw)
        return record
    }
}
