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
        require(!overlap(target, reserved)) { "Account storage is reserved" }
        require(!overlap(sourcePath, target)) { "Media source and destination overlap" }
        require(!target.exists()) { "Media destination already exists" }
        require(!File(canonicalRoot, "$folder.moving").exists()) { "A prior media move needs review" }
        return target
    }

    private fun overlap(a: File, b: File): Boolean =
        a == b || a.path.startsWith(b.path.trimEnd(File.separatorChar) + File.separator) ||
            b.path.startsWith(a.path.trimEnd(File.separatorChar) + File.separator)
}
