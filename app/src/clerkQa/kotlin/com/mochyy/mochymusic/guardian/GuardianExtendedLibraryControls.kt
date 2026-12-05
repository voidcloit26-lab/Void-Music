package com.mochyy.mochymusic.guardian

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Exposed only when authenticated status advertises the extended library capability. */
@Composable
internal fun GuardianExtendedLibraryControls(
    cloud: GuardianExtendedLibraryCloud, account: String, canModifyLocal: Boolean,
    parentBusy: Boolean,
) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    var busy by remember(cloud, account) { mutableStateOf(false) }
    var includeHistory by remember(cloud, account) { mutableStateOf(false) }
    var message by remember(cloud, account) { mutableStateOf("") }
    var save by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.WritePreview?>(null) }
    var restore by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.RestorePreview?>(null) }
    var clear by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.ClearPreview?>(null) }
    var export by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.Remote?>(null) }
    var exporting by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.Remote?>(null) }
    var automatic by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.Remote?>(null) }
    var automaticHistory by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.Remote?>(null) }
    val autoStatus by GuardianExtendedAutoSync.status.collectAsState()
    val historyAutoStatus by GuardianHistoryAutoSync.status.collectAsState()
    var consented by remember(cloud, account) {
        mutableStateOf(GuardianSyncConsent.read(context, account, extended = true) != null)
    }
    var historyConsented by remember(cloud, account) {
        mutableStateOf(GuardianSyncConsent.read(context, account, history = true) != null)
    }
    LaunchedEffect(autoStatus) {
        consented = GuardianSyncConsent.read(context, account, extended = true) != null
    }
    LaunchedEffect(historyAutoStatus) {
        historyConsented = GuardianSyncConsent.read(context, account, history = true) != null
    }
    val idle = !parentBusy && !busy && save == null && restore == null && clear == null &&
        export == null && exporting == null && automatic == null && automaticHistory == null

    fun stopAutomatic() {
        GuardianExtendedAutoSync.disable(context, forget = true, account = account)
        consented = false
    }

    fun stopHistoryAutomatic() {
        GuardianV2Runtime.disableHistorySync(context, account)
        historyConsented = false
    }

    fun perform(action: suspend () -> Unit) {
        if (parentBusy || busy) return
        busy = true
        message = ""
        scope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (e: GuardianAccountClient.RequestFailed) {
                message = if (e.status == 409) "Cloud data changed. Review again."
                else "Extended backup unavailable (G${e.status}). Try again."
            }
            catch (_: Exception) { message = "Could not complete this operation. Review your data and connection before retrying." }
            finally { busy = false }
        }
    }

    val exportDocument = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { destination ->
        val approved = exporting
        exporting = null
        if (destination != null && approved != null && approved.account == account) {
            perform { cloud.writeExport(context, destination, approved); message = "Extended cloud metadata exported." }
        }
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Text("Albums, artists & listening history", style = MaterialTheme.typography.titleSmall)
    Text("Only supported public music metadata is saved. Downloads and private files stay on your device.",
        style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = { perform {
        val remote = cloud.inspect(account)
        val snapshot = remote.snapshot
        message = if (snapshot == null) "No extended backup yet."
        else "${snapshot.albums.size} albums, ${snapshot.artists.size} artists, " +
            (snapshot.history?.let { "${it.size} listening events" } ?: "no saved history")
    } }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Inspect extended backup") }
    OutlinedButton(onClick = { perform {
        val remote = cloud.inspect(account)
        if (remote.snapshot == null) message = "No extended backup to export."
        else export = remote
    } }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Review extended data export") }
    if (canModifyLocal) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeHistory, onCheckedChange = { includeHistory = it }, enabled = idle)
            Text("Include my listening history")
        }
        OutlinedButton(onClick = { perform { save = cloud.previewWrite(account, includeHistory) } },
            enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Review backup additions") }
        OutlinedButton(onClick = { perform {
            restore = cloud.previewRestore(account, includeHistory)
            if (restore == null) message = "No extended backup yet."
        } }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Review extended restore") }
    }
    if (consented) {
        Text("Automatic album and artist backup: " + if (autoStatus == GuardianExtendedAutoSync.Status.SYNCING) "syncing" else "enabled",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            stopAutomatic()
            message = "Automatic extended backup disabled."
        }, enabled = !parentBusy && !busy, modifier = Modifier.fillMaxWidth()) { Text("Disable automatic album and artist backup") }
    } else if (canModifyLocal && GuardianV2Runtime.authorizedAccount(context) == account) {
        OutlinedButton(onClick = { perform {
            val remote = cloud.inspect(account)
            if (remote.snapshot == null) message = "Save and review an extended backup first."
            else automatic = remote
        } }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Review automatic album and artist backup") }
    }
    if (autoStatus == GuardianExtendedAutoSync.Status.REVIEW_REQUIRED)
        Text("Automatic backup paused: review your cloud data before enabling again.", style = MaterialTheme.typography.bodySmall)

    if (historyConsented) {
        Text("Automatic listening-history sync on this device: " +
            if (historyAutoStatus == GuardianHistoryAutoSync.Status.SYNCING) "syncing" else "enabled",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton(onClick = {
            stopHistoryAutomatic()
            message = "Automatic listening-history sync disabled."
        }, enabled = !parentBusy && !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Disable on this device")
        }
    } else if (canModifyLocal && GuardianV2Runtime.authorizedAccount(context) == account) {
        OutlinedButton(onClick = { perform {
            val remote = cloud.inspect(account)
            if (remote.snapshot?.history == null) {
                message = "Save a reviewed listening-history backup first."
            } else {
                automaticHistory = remote
            }
        } }, enabled = idle, modifier = Modifier.fillMaxWidth()) {
            Text("Review automatic listening-history sync")
        }
    }
    if (historyAutoStatus == GuardianHistoryAutoSync.Status.REVIEW_REQUIRED)
        Text("Automatic history sync paused. Cloud history was cleared, changed incompatibly, or exceeded a safety limit. Review and back up history again before re-enabling.",
            style = MaterialTheme.typography.bodySmall)

    OutlinedButton(onClick = { perform {
        clear = cloud.previewClear(account, GuardianExtendedLibraryCloud.ClearScope.HISTORY_ONLY)
        if (clear == null) message = "No saved listening history."
    } }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Review clearing cloud history") }
    OutlinedButton(onClick = { perform {
        clear = cloud.previewClear(account, GuardianExtendedLibraryCloud.ClearScope.ALL_EXTENDED_METADATA)
        if (clear == null) message = "No extended backup to clear."
    } }, enabled = idle, modifier = Modifier.fillMaxWidth()) { Text("Review clearing extended backup") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodySmall)

    automatic?.let { approved ->
        val snapshot = requireNotNull(approved.snapshot)
        AlertDialog(onDismissRequest = { automatic = null },
            title = { Text("Enable automatic backup?") },
            text = { Text("Start from the reviewed cloud backup of ${snapshot.albums.size} albums and ${snapshot.artists.size} artists. New saved albums and artists may be uploaded during successful membership checks. No automatic listening history, downloads, deletion or restore. Cloud changes require a new review.") },
            confirmButton = { TextButton(onClick = {
                automatic = null
                perform {
                    check(GuardianV2Runtime.enableExtendedSync(context, account, approved))
                    consented = true
                    message = "Automatic album and artist backup enabled."
                }
            }, enabled = !busy && !parentBusy && canModifyLocal) { Text("Enable") } },
            dismissButton = { TextButton(onClick = { automatic = null }) { Text("Cancel") } })
    }
    automaticHistory?.let { approved ->
        val snapshot = requireNotNull(approved.snapshot)
        AlertDialog(onDismissRequest = { automaticHistory = null },
            title = { Text("Enable automatic listening-history sync?") },
            text = { Text("VOID Music will append new eligible listening events from this device to your account and restore missing cloud events here in bounded background batches. This consent is stored on this device; every linked device must opt in separately. This includes playback timestamps and durations, but never audio files or local file paths. Existing events are preserved; the 5,000-event cloud limit is not silently truncated. Clearing history only on this device will not delete the cloud copy and may be restored. To remove it across devices, clear cloud history; syncing then pauses. Sync also pauses if a safety limit is reached. Current cloud history: ${snapshot.history?.size ?: 0} events. You can disable this at any time.") },
            confirmButton = { TextButton(onClick = {
                automaticHistory = null
                perform {
                    check(GuardianV2Runtime.enableHistorySync(context, account, approved))
                    historyConsented = true
                    message = "Automatic listening-history sync enabled."
                }
            }, enabled = !busy && !parentBusy && canModifyLocal) { Text("Enable on this device") } },
            dismissButton = { TextButton(onClick = { automaticHistory = null }) { Text("Cancel") } })
    }
    export?.let { approved ->
        val snapshot = requireNotNull(approved.snapshot)
        AlertDialog(onDismissRequest = { export = null },
            title = { Text("Export extended cloud data?") },
            text = { Text("Your selected JSON file will contain ${snapshot.albums.size} albums, ${snapshot.artists.size} artists and ${snapshot.history?.size ?: 0} listening events. Listening history may be private; choose a safe location. No credentials or audio are included.") },
            confirmButton = { TextButton(onClick = {
                export = null
                exporting = approved
                try { exportDocument.launch("void-music-extended-library.json") }
                catch (_: Exception) { exporting = null; message = "Could not open the document picker." }
            }, enabled = !busy && !parentBusy) { Text("Choose export file") } },
            dismissButton = { TextButton(onClick = { export = null }) { Text("Cancel") } })
    }
    save?.let { approved ->
        AlertDialog(onDismissRequest = { save = null },
            title = { Text("Save extended backup?") },
            text = { Text("Cloud backup after additions: ${approved.outgoing.albums.size} albums and " +
                "${approved.outgoing.artists.size} artists. " +
                (approved.outgoing.history?.let { "${it.size} listening events. " }
                    ?: "No new listening history will be uploaded. Existing cloud history is unchanged. ") +
                "Excluded on this device: ${approved.local.excludedAlbums} albums, ${approved.local.excludedArtists} artists, " +
                "${approved.local.excludedHistory} history records. Existing cloud entries are preserved.") },
            confirmButton = { TextButton(onClick = {
                save = null
                perform { stopAutomatic(); cloud.confirmWrite(approved, confirmed = true); message = "Extended backup saved. Review automatic backup again to enable it." }
            }, enabled = !busy && !parentBusy && canModifyLocal) { Text("Save additions") } },
            dismissButton = { TextButton(onClick = { save = null }) { Text("Cancel") } })
    }
    restore?.let { approved ->
        val plan = approved.plan
        val conflicts = plan.conflictingAlbums.size + plan.conflictingArtists.size + plan.conflictingSongs.size
        AlertDialog(onDismissRequest = { restore = null },
            title = { Text("Restore saved music?") },
            text = { Text("${plan.albums.size} albums, ${plan.artists.size} artists, ${plan.history.size} listening events to add. " +
                "${plan.missingAlbums.size + plan.missingArtists.size + plan.missingSongs.size} catalog records need fetching. " +
                "$conflicts private-data conflicts. Existing local items will not be replaced. " +
                "Audio is not downloaded. Restored history adds missing events and updates listening-time totals plus monthly and lifetime play counts.") },
            confirmButton = { TextButton(onClick = {
                restore = null
                perform { cloud.confirmRestore(approved, confirmed = true); message = "Extended library restored." }
            }, enabled = !busy && !parentBusy && canModifyLocal && plan.ready) { Text("Restore additions") } },
            dismissButton = { TextButton(onClick = { restore = null }) { Text("Cancel") } })
    }
    clear?.let { approved ->
        val historyOnly = approved.scope == GuardianExtendedLibraryCloud.ClearScope.HISTORY_ONLY
        AlertDialog(onDismissRequest = { clear = null },
            title = { Text(if (historyOnly) "Clear cloud listening history?" else "Clear extended cloud backup?") },
            text = { Text(if (historyOnly) "This removes saved listening events from the extended cloud backup. Albums, artists and local data stay."
                else "This removes saved albums, artists and listening history from the extended cloud backup. Local files, favorites, playlists and membership stay.") },
            confirmButton = { TextButton(onClick = {
                clear = null
                perform {
                    stopAutomatic()
                    stopHistoryAutomatic()
                    cloud.confirmClear(approved, confirmed = true)
                    message = "Selected cloud data cleared."
                }
            }, enabled = !busy && !parentBusy) { Text("Clear", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { clear = null }) { Text("Cancel") } })
    }
}
