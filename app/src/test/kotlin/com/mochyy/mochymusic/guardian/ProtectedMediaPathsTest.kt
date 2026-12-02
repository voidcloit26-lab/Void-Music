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
        } finally { root.deleteRecursively() }
    }
}
