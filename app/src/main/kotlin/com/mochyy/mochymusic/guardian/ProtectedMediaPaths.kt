package com.mochyy.mochymusic.guardian

import java.io.File

/** Non-destructive preflight for the protected installation's media mover. */
internal object ProtectedMediaPaths {
    fun destination(source: File, root: File, folder: String, privateFiles: File): File {
        require(folder == "download" || folder == "exoplayer")
        val sourcePath = source.canonicalFile
        val canonicalRoot = root.canonicalFile
        val target = File(canonicalRoot, folder)
        require(target == target.canonicalFile) { "Media destination resolves elsewhere" }
        val reserved = File(privateFiles.canonicalFile, "void_accounts")
        require(!overlap(target, reserved) && !overlap(sourcePath, reserved)) { "Account storage is reserved" }
        require(sourcePath == File(requireNotNull(source.parentFile).canonicalFile, source.name)) { "Media source resolves elsewhere" }
        require(!overlap(sourcePath, target)) { "Media source and destination overlap" }
        requireFreshLeaf(target)
        requireFreshLeaf(File(canonicalRoot, "$folder.moving"))
        return target
    }

    /** Reject even a dangling symlink: File.exists() alone follows it. */
    fun requireFreshLeaf(file: File) {
        val parent = requireNotNull(file.parentFile)
        require(parent == parent.canonicalFile && file == file.canonicalFile)
        require(!file.exists())
        if (parent.exists()) require(file.name !in requireNotNull(parent.list())) {
            "Media destination already exists"
        }
    }

    /** Do not follow directory links or silently treat unreadable folders as empty.
     * Return canonical lexical paths, checked before descending each directory. */
    fun filesForCopy(source: File, stillCurrent: () -> Boolean): List<File> {
        val root = File(requireNotNull(source.parentFile).canonicalFile, source.name)
        require(root == source.canonicalFile && root.isDirectory)
        val pending = java.util.ArrayDeque<File>()
        val files = mutableListOf<File>()
        pending.add(root)
        while (pending.isNotEmpty()) {
            check(stillCurrent())
            val entry = pending.removeLast()
            require(entry == entry.canonicalFile) { "Linked media entry" }
            require(entry == root || entry.path.startsWith(root.path + File.separator))
            when {
                entry.isDirectory -> requireNotNull(entry.listFiles()) { "Unreadable media directory" }
                    .forEach { pending.add(it) }
                entry.isFile -> files.add(entry)
                else -> error("Unsupported media entry")
            }
        }
        return files
    }

    data class CopyEntry(val file: File, val bytes: Long, val modified: Long)

    /** Capture source metadata in stable order. Recheck before publishing a
     * protected copy; any observed addition, removal or modification aborts. */
    fun copyInventory(source: File, stillCurrent: () -> Boolean): List<CopyEntry> =
        filesForCopy(source, stillCurrent).sortedBy { it.path }.map { file ->
            check(stillCurrent())
            require(file == file.canonicalFile && file.isFile)
            CopyEntry(file, file.length(), file.lastModified())
        }

    fun requireUnchanged(source: File, expected: List<CopyEntry>, stillCurrent: () -> Boolean) {
        check(copyInventory(source, stillCurrent) == expected) { "Media source changed during copy" }
    }

    private fun overlap(a: File, b: File): Boolean =
        a == b || a.path.startsWith(b.path.trimEnd(File.separatorChar) + File.separator) ||
            b.path.startsWith(a.path.trimEnd(File.separatorChar) + File.separator)
}
