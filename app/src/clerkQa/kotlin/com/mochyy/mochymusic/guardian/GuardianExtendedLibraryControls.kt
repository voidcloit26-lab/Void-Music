package com.mochyy.mochymusic.guardian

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
    var busy by remember(cloud, account) { mutableStateOf(false) }
    var includeHistory by remember(cloud, account) { mutableStateOf(false) }
    var message by remember(cloud, account) { mutableStateOf("") }
    var save by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.WritePreview?>(null) }
    var restore by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.RestorePreview?>(null) }
    var clear by remember(cloud, account) { mutableStateOf<GuardianExtendedLibraryCloud.ClearPreview?>(null) }
    val idle = !parentBusy && !busy && save == null && restore == null && clear == null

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
                perform { cloud.confirmWrite(approved, confirmed = true); message = "Extended backup saved." }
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
                "Audio is not downloaded, and saved history restores events, not aggregate play counters.") },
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
                perform { cloud.confirmClear(approved, confirmed = true); message = "Selected cloud data cleared." }
            }, enabled = !busy && !parentBusy) { Text("Clear", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { clear = null }) { Text("Cancel") } })
    }
}
