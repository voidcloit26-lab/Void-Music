package com.mochyy.mochymusic.guardian

import org.junit.Test

class SyncConsentRecordTest {
    private val a = "a".repeat(32)
    private val b = "b".repeat(32)
    private val digest = "c".repeat(64)
    private fun rejects(block: () -> Any?) { check(runCatching(block).isFailure) }

    @Test fun legacyPathsStayUnchanged() {
        check(SyncConsentRecord.fileName(a, a, false) == "guardian_sync_baseline_v3")
        check(SyncConsentRecord.fileName(a, a, true) == "guardian_extended_sync_baseline_v4")
        check(SyncConsentRecord.fileName(a, a, false, history = true) == "guardian_history_sync_baseline_v1")
        rejects { SyncConsentRecord.fileName(a, a, true, history = true) }
    }

    @Test fun foreignOrUnknownOwnerCannotSelectConsentFile() {
        rejects { SyncConsentRecord.fileName(b, a, true) }
        rejects { SyncConsentRecord.fileName(a, null, false) }
        rejects { SyncConsentRecord.fileName("../escape", "../escape", false) }
    }

    @Test fun legacyRecordRoundTripsAndRejectsWrongAccount() {
        val record = SyncConsentRecord.Record(a, 1, digest)
        check(SyncConsentRecord.decode(record.encode(), a) == record)
        rejects { SyncConsentRecord.decode(record.encode(), b) }
    }

    @Test fun malformedAndNoncanonicalRecordsFailClosed() {
        for (revision in listOf(0L, -1L, Long.MAX_VALUE)) rejects { SyncConsentRecord.Record(a, revision, digest) }
        rejects { SyncConsentRecord.Record(a, 1, "x".repeat(64)) }
        for (revision in listOf("01", "+1", " 1")) rejects { SyncConsentRecord.decode("$a\n$revision\n$digest", a) }
        rejects { SyncConsentRecord.decode(SyncConsentRecord.Record(a, 1, digest).encode() + "\n", a) }
    }
}
