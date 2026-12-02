package com.mochyy.mochymusic.guardian

import java.io.File
import java.nio.file.Files
import org.junit.Test

class ProtectedMediaPathsTest {
    @Test fun preflightPreservesExistingMedia() {
        val root = Files.createTempDirectory("void-media").toFile()
        fun reject(block: () -> Any?) { check(runCatching(block).isFailure) }
        try {
            val privateFiles = File(root, "private").apply { mkdirs() }
            val source = File(privateFiles, "download").apply { mkdirs() }
            val external = File(root, "external").apply { mkdirs() }
            fun dest(r: File = external, f: String = "download") =
                ProtectedMediaPaths.destination(source, r, f, privateFiles)
            // macOS temporary directories may be reached through /var -> /private/var.
            // The destination contract returns a canonical parent plus a fresh leaf.
            check(dest() == File(external.canonicalFile, "download"))
            check(dest(f = "exoplayer") == File(external.canonicalFile, "exoplayer"))
            val alias = File(root, "external-alias")
            Files.createSymbolicLink(alias.toPath(), external.canonicalFile.toPath())
            try {
                check(dest(alias) == File(external.canonicalFile, "download"))
                check(dest(alias, "exoplayer") == File(external.canonicalFile, "exoplayer"))
            } finally { Files.delete(alias.toPath()) }
            reject { dest(privateFiles) }
            reject { dest(source) }
            val occupied = File(external, "download").apply { mkdirs() }
            File(occupied, "keep").writeText("audio")
            reject { dest() }
            check(File(occupied, "keep").readText() == "audio")
            occupied.deleteRecursively()
            val staging = File(external, "download.moving").apply { mkdirs() }
            reject { dest() }
            check(staging.exists())
            staging.deleteRecursively()
            reject { dest(File(privateFiles, "void_accounts/b")) }
            reject { dest(f = "../bad") }
            Files.createSymbolicLink(occupied.toPath(), source.toPath())
            reject { dest() }
            Files.delete(occupied.toPath())
            // Dangling entries are still occupied; do not publish over them.
            Files.createSymbolicLink(occupied.toPath(), File(root, "missing").toPath())
            try { reject { dest() } } finally { Files.delete(occupied.toPath()) }
            Files.createSymbolicLink(staging.toPath(), File(root, "missing").toPath())
            try { reject { dest() } } finally { Files.delete(staging.toPath()) }
            // Validate the directory before visiting any children, including a link cycle.
            val folder = File(source, "nested").apply { mkdirs() }
            val song = File(folder, "song").apply { writeText("audio") }
            check(ProtectedMediaPaths.filesForCopy(source) { true } == listOf(song.canonicalFile))
            reject { ProtectedMediaPaths.filesForCopy(source) { false } }
            val loop = File(folder, "loop")
            Files.createSymbolicLink(loop.toPath(), source.toPath())
            try { reject { ProtectedMediaPaths.filesForCopy(source) { true } } }
            finally { Files.delete(loop.toPath()) }
            val linked = File(folder, "linked")
            Files.createSymbolicLink(linked.toPath(), external.toPath())
            try { reject { ProtectedMediaPaths.filesForCopy(source) { true } } }
            finally { Files.delete(linked.toPath()) }
            check(song.readText() == "audio")
            val inventory = ProtectedMediaPaths.copyInventory(source) { true }
            check(inventory.size == 1 && inventory.single().bytes == 5L)
            ProtectedMediaPaths.requireUnchanged(source, inventory) { true }
            val added = File(folder, "added").apply { writeText("extra") }
            try { reject { ProtectedMediaPaths.requireUnchanged(source, inventory) { true } } }
            finally { check(added.delete()) }
            song.appendText("changed")
            reject { ProtectedMediaPaths.requireUnchanged(source, inventory) { true } }
            check(song.readText() == "audiochanged")
            val updated = ProtectedMediaPaths.copyInventory(source) { true }
            check(song.delete())
            reject { ProtectedMediaPaths.requireUnchanged(source, updated) { true } }
            reject { ProtectedMediaPaths.copyInventory(source) { false } }
            reject { ProtectedMediaPaths.destination(File(privateFiles, "void_accounts/download"), external, "download", privateFiles) }
        } finally { root.deleteRecursively() }
    }
}
