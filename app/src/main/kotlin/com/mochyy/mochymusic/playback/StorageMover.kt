// StorageMover.kt

package com.mochyy.mochymusic.playback

import android.content.Context
import android.util.Log
import com.mochyy.mochymusic.R
import com.mochyy.mochymusic.guardian.GuardianGate
import com.mochyy.mochymusic.guardian.ProtectedMediaPaths
import com.mochyy.mochymusic.importer.transfer.TransferRestore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

// how a move is going, for the storage page and the place sheet
sealed interface MoveStep {
    data object Idle : MoveStep
    data class Working(val kind: StoredKind, val progress: Float) : MoveStep
    data class Failed(val kind: StoredKind, val message: String) : MoveStep
}

// moves downloads (copied, every song kept) or the song cache (started fresh) to another drive, then restarts so the player opens the new folder
@Singleton
class StorageMover @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadUtil: DownloadUtil,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _step = MutableStateFlow<MoveStep>(MoveStep.Idle)
    val step: StateFlow<MoveStep> = _step.asStateFlow()

    // what moving [kind] there would need, so the sheet can say it won't fit before anyone taps
    fun bytesToMove(kind: StoredKind): Long {
        if (kind != StoredKind.Downloads) return 0L
        val protectedBuild = GuardianGate.v2Enforced
        val ticket = GuardianGate.authorizedWorkTicket(context)
        val current = { !protectedBuild || (ticket != null && GuardianGate.authorizedWorkTicket(context) === ticket) }
        if (!current()) return 0L
        return runCatching {
            val source = StoragePlaces.dir(context, kind)
            if (protectedBuild) ProtectedMediaPaths.copyInventory(source, current).sumOf { it.bytes }
            else sizeOf(source)
        }.getOrDefault(0L)
    }

    fun move(kind: StoredKind, to: StoragePlace) {
        val previous = _step.value
        if (previous is MoveStep.Working) return
        val protectedBuild = GuardianGate.v2Enforced
        val ticket = GuardianGate.authorizedWorkTicket(context)
        val stillCurrent = { !protectedBuild || (ticket != null && GuardianGate.authorizedWorkTicket(context) === ticket) }
        if (!stillCurrent()) return
        if (!_step.compareAndSet(previous, MoveStep.Working(kind, 0f))) return
        scope.launch {
            runCatching {
                check(stillCurrent())
                val from = StoragePlaces.dir(context, kind)
                val targetPlace = if (protectedBuild) {
                    val target = ProtectedMediaPaths.destination(from, to.root, kind.folder, context.filesDir)
                    val root = requireNotNull(target.parentFile)
                    check(root.isDirectory || root.mkdirs())
                    check(root.canWrite())
                    to.copy(root = root)
                } else {
                    if (!to.isPhone) checkWritable(to.root)
                    to
                }
                if (kind == StoredKind.Downloads) {
                    copyDownloads(from, targetPlace, protectedBuild, stillCurrent)
                } else if (protectedBuild) {
                    check(stillCurrent())
                    val target = ProtectedMediaPaths.destination(from, targetPlace.root, kind.folder, context.filesDir)
                    check(target.mkdir())
                } else File(targetPlace.root, kind.folder).mkdirs()
                check(stillCurrent())
                StoragePlaces.choose(context, kind, targetPlace, oldDir = from)
                _step.value = MoveStep.Working(kind, 1f)
                // a beat on the full bar, so the restart doesn't look like a crash
                delay(600)
                withContext(Dispatchers.Main) {
                    check(stillCurrent())
                    TransferRestore.restartToFinish(context)
                }
            }.onFailure {
                Log.e("StorageMover", "Couldn't move ${kind.folder}", it)
                // A protected failure may have encountered a pre-existing staging
                // directory or produced a recoverable copy. Never erase either.
                if (!protectedBuild) File(to.root, "${kind.folder}.moving").deleteRecursively()
                _step.value = MoveStep.Failed(kind, context.getString(R.string.storage_move_failed))
            }
        }
    }

    fun clearFailure() {
        val previous = _step.value
        if (previous is MoveStep.Failed) _step.compareAndSet(previous, MoveStep.Idle)
    }

    // copied next to where it goes and renamed in one step, so a move cut short never leaves a half folder in use
    private suspend fun copyDownloads(from: File, to: StoragePlace, protectedBuild: Boolean,
                                      stillCurrent: () -> Boolean) {
        val manager = downloadUtil.downloadManager
        val wasPaused = withContext(Dispatchers.Main) { manager.downloadsPaused.also { manager.pauseDownloads() } }
        var moved = false
        suspend fun quiescent(): Boolean = withContext(Dispatchers.Main) {
            manager.isInitialized && manager.downloadsPaused && manager.isIdle
        }
        try {
            if (protectedBuild) {
                // A fixed delay cannot establish that Media3's active tasks have stopped.
                val idle = withTimeoutOrNull(10_000L) {
                    while (!quiescent()) {
                        check(stillCurrent())
                        delay(100L)
                    }
                    true
                }
                check(idle == true && stillCurrent()) { "Downloads did not become idle" }
            } else if (!wasPaused) delay(400)
            val staging = File(to.root, "${StoredKind.Downloads.folder}.moving")
            val target = File(to.root, StoredKind.Downloads.folder)
            if (protectedBuild) {
                check(stillCurrent())
                ProtectedMediaPaths.destination(from, to.root, StoredKind.Downloads.folder, context.filesDir)
                check(staging.mkdir())
            } else staging.deleteRecursively()
            val copyFrom = if (protectedBuild) from.canonicalFile else from
            val inventory = if (protectedBuild) ProtectedMediaPaths.copyInventory(from, stillCurrent) else null
            val files = inventory?.map { it.file } ?: from.walkTopDown().filter { it.isFile }.toList()
            val total = (inventory?.sumOf { it.bytes } ?: files.sumOf { it.length() }).coerceAtLeast(1L)
            if (total > to.free) throw IOException("not enough room")
            var copied = 0L
            var shown = 0f
            // reuse one copy buffer across every file chunk to avoid allocating 256 KB per file
            val buffer = ByteArray(256 * 1024)
            for (file in files) {
                check(stillCurrent())
                if (protectedBuild) {
                    check(quiescent() && stillCurrent())
                    check(file == file.canonicalFile && file.isFile &&
                        file.path.startsWith(copyFrom.path + File.separator))
                }
                val out = File(staging, file.relativeTo(copyFrom).path)
                if (protectedBuild) check(staging == staging.canonicalFile &&
                    out == out.canonicalFile && out.path.startsWith(staging.path + File.separator))
                out.parentFile?.mkdirs()
                file.inputStream().use { input ->
                    out.outputStream().use { output ->
                        while (true) {
                            check(stillCurrent())
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            copied += read
                            val progress = (copied.toFloat() / total).coerceAtMost(0.99f)
                            // a step every half percent is plenty for a bar, and spares the page thousands of updates
                            if (progress - shown >= 0.005f) {
                                shown = progress
                                _step.value = MoveStep.Working(StoredKind.Downloads, progress)
                            }
                        }
                    }
                }
                if (out.length() != file.length()) throw IOException("${file.name} came out a different size")
            }
            if (protectedBuild) {
                check(quiescent() && stillCurrent())
                ProtectedMediaPaths.requireUnchanged(from, requireNotNull(inventory), stillCurrent)
                check(quiescent() && stillCurrent())
                ProtectedMediaPaths.requireFreshLeaf(target)
                check(staging == staging.canonicalFile && staging.isDirectory)
                // No destructive fallback or overwrite on a protected library.
                // If the filesystem cannot rename, retain the original and copy.
                check(staging.renameTo(target)) { "Could not publish protected media copy" }
            } else {
                target.deleteRecursively()
                if (!staging.renameTo(target)) {
                    // some exFAT/FUSE SD cards refuse directory rename right after delete; fall back to copying in place
                    if (!staging.copyRecursively(target, overwrite = true)) {
                        throw IOException("couldn't put the copied folder in place")
                    }
                    staging.deleteRecursively()
                }
            }
            moved = true
        } finally {
            // after a move they stay paused until the restart, or they'd write into the folder that's about to go
            if (!moved && !wasPaused) withContext(Dispatchers.Main) {
                if (stillCurrent() && !com.mochyy.mochymusic.utils.OfflineMode.isOn) manager.resumeDownloads()
            }
        }
    }

    // writes and removes a small file first, so a folder android won't let mochy write in fails here instead of after the restart
    private fun checkWritable(root: File) {
        if (!root.exists() && !root.mkdirs()) throw IOException("couldn't make ${root.path}")
        val probe = File(root, ".mochy-write-check")
        probe.writeText("")
        if (!probe.delete()) throw IOException("couldn't tidy up in ${root.path}")
    }

    private fun sizeOf(dir: File): Long =
        runCatching { dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } }.getOrDefault(0L)
}
