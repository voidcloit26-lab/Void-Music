package com.mochyy.mochymusic.guardian

import org.junit.Test

class AccountMediaPlanTest {
    @Test fun namespaceAndSessionTickets() {
        val a = "a".repeat(32); val b = "b".repeat(32); val c = "c".repeat(32)
        val first = AccountStorageNamespace.select(a,a)
        val second = AccountStorageNamespace.select(b,a)
        val legacy = AccountMediaPlan.verified(first,a,a)
        val secondary = AccountMediaPlan.verified(second,b,a)
        check(legacy.downloads == "download" && legacy.streamingCache == "exoplayer" && legacy.indexName == "exoplayer_internal.db" && legacy.allowExternal)
        check(legacy.queue == "persistent_queue.data" && legacy.manualQueue == "persistent_manual_queue.data" && legacy.automix == "persistent_automix.data" && legacy.playerState == "persistent_player_state.data")
        check(listOf(secondary.downloads,secondary.streamingCache,secondary.artwork,secondary.queue,secondary.automix,secondary.manualQueue,secondary.playerState).all { it.startsWith("void_accounts/$b/") } && !secondary.allowExternal)
        check(secondary.indexName == "void_${b}_media.db" && secondary.indexName != AccountMediaPlan.verified(AccountStorageNamespace.select(c,a),c,a).indexName)
        check(runCatching { AccountMediaPlan.verified(second,b,b) }.isFailure)
        check(runCatching { AccountMediaPlan.verified(second,b,null) }.isFailure)
        check(runCatching { AccountMediaPlan.verified(second.copy(legacy=true),b,a) }.isFailure)
        val e = AuthorizedWorkEpoch<String>()
        check(e.current()==null)
        e.publish("a/session1"); val ticket = e.current()
        e.publish("a/session1"); check(ticket != null && e.current() === ticket)
        e.publish("a/session2"); check(e.current() !== ticket)
        val next = e.current()
        e.revoke(); check(e.current() == null)
        e.publish("a/session2"); check(e.current() !== next)
        val prev=e.current(); e.publish("b/session3"); check(e.current() !== prev)
        val commands = ProtectedDownloadCommand
        for (action in listOf(null, "ADD_DOWNLOAD", "REMOVE_DOWNLOAD", "REMOVE_ALL_DOWNLOADS",
            "RESUME_DOWNLOADS", "REMOVE_ALL_PENDING_DOWNLOADS", commands.RestartAction)) {
            check(commands.route(true, false, action, false).pauseOnly)
            check(!commands.route(true, true, action, false).pauseOnly)
            check(!commands.route(false, false, action, false).pauseOnly)
            check(commands.route(true, false, action, false).foreground == (action == commands.RestartAction))
            check(commands.route(true, false, action, true).foreground)
        }
        var currentOwner = "a".repeat(32)
        var sessionCurrent = true
        var opened = 0
        var revokeOnOpen = false
        val resource = Any()
        val access = OwnerStorageAccess({ it == currentOwner }, { sessionCurrent }) {
            opened++
            if (revokeOnOpen) sessionCurrent = false
            resource
        }
        check(opened == 0)
        check(runCatching { access.get("../bad") }.isFailure && opened == 0)
        check(runCatching { access.get("b".repeat(32)) }.isFailure && opened == 0)
        sessionCurrent = false
        check(runCatching { access.get(currentOwner) }.isFailure && opened == 0)
        sessionCurrent = true
        check(access.get(currentOwner) === resource && opened == 1)
        revokeOnOpen = true
        check(runCatching { access.get(currentOwner) }.isFailure && opened == 2)
        var settingsTicket: Any? = null
        var decryptions = 0
        val read: (String) -> String = { decryptions++; "secret" }
        val redact: (String) -> String = { "hidden" }
        val locked = SettingsSessionFence { settingsTicket }
        check(locked.read("sealed", read, redact) == "hidden" && decryptions == 0)
        settingsTicket = Any()
        check(!locked.unchanged())
        val unlocked = SettingsSessionFence { settingsTicket }
        check(unlocked.read("sealed", read, redact) == "secret" && decryptions == 1)
        settingsTicket = Any()
        check(unlocked.read("sealed", read, redact) == "hidden" && decryptions == 1)
        val nextSettings = SettingsSessionFence { settingsTicket }
        check(nextSettings.read("sealed", { settingsTicket = null; "secret" }, redact) == "hidden")
        check(SettingsSessionFence(null).read("sealed", read, redact) == "secret")
    }
}
