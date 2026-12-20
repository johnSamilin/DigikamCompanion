package ru.example.ninexfifteen

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

internal object CollectionDiscovery {
    private val photoExtensions = setOf("jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "heif", "dng")

    fun findNewPhotos(root: File, knownPaths: Set<String>): List<Candidate> = buildList {
        val directory = root.toPath()
        check(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) { "The collection folder is unavailable." }
        Files.walkFileTree(directory, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult =
                if (dir != directory && ignored(dir.fileName.toString())) FileVisitResult.SKIP_SUBTREE
                else FileVisitResult.CONTINUE

            override fun visitFile(path: Path, attrs: BasicFileAttributes): FileVisitResult {
                val file = path.toFile()
                if (attrs.isRegularFile && attrs.size() > 0 && !ignored(file.name) &&
                    file.extension.lowercase() in photoExtensions
                ) {
                    val relativePath = file.relativeTo(root).invariantSeparatorsPath
                    if (relativePath !in knownPaths) add(Candidate(file, relativePath, Stamp.from(attrs)))
                }
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun ignored(name: String): Boolean = name.startsWith('.') ||
        name.startsWith("~syncthing~", ignoreCase = true) || name.contains(".sync-conflict-", ignoreCase = true)

    data class Candidate(val file: File, val relativePath: String, val stamp: Stamp) {
        val albumPath: String get() = "/${relativePath.substringBeforeLast('/', "")}"

        fun isUnchanged(): Boolean = try {
            val attributes = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            attributes.isRegularFile && Stamp.from(attributes) == stamp
        } catch (_: IOException) {
            false
        }
    }

    data class Stamp(val bytes: Long, val modified: Long, val fileKey: Any?) {
        companion object {
            fun from(attrs: BasicFileAttributes) = Stamp(attrs.size(), attrs.lastModifiedTime().toMillis(), attrs.fileKey())
        }
    }
}
