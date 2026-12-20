package ru.example.ninexfifteen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class CollectionDiscoveryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun `compares full album paths and includes photos in the collection root`() {
        val root = temporary.newFolder()
        listOf("2025/a.JPG", "2026/a.JPG", "cover.png").forEach { path ->
            root.resolve(path).apply {
                parentFile!!.mkdirs()
                writeText("photo")
            }
        }

        val found = CollectionDiscovery.findNewPhotos(root, setOf("2025/a.JPG"))

        assertEquals(setOf("2026/a.JPG", "cover.png"), found.map { it.relativePath }.toSet())
        assertEquals("/", found.single { it.relativePath == "cover.png" }.albumPath)
    }

    @Test
    fun `ignores hidden entries sync artifacts sidecars empty files and symlinks`() {
        val root = temporary.newFolder()
        val outside = temporary.newFolder()
        outside.resolve("photo.jpg").writeText("photo")
        root.resolve(".hidden").mkdir()
        listOf(".hidden/photo.jpg", ".photo.jpg", "~syncthing~photo.jpg", "photo.sync-conflict-123.jpg", "photo.jpg.xmp")
            .forEach { root.resolve(it).writeText("photo") }
        root.resolve("empty.jpg").createNewFile()
        Files.createSymbolicLink(root.resolve("outside").toPath(), outside.toPath())
        Files.createSymbolicLink(root.resolve("linked.jpg").toPath(), outside.resolve("photo.jpg").toPath())

        assertEquals(emptyList<CollectionDiscovery.Candidate>(), CollectionDiscovery.findNewPhotos(root, emptySet()))
    }

    @Test
    fun `detects a file that changed after being discovered`() {
        val root = temporary.newFolder()
        val file = root.resolve("new.jpg").apply { writeText("photo") }
        val candidate = CollectionDiscovery.findNewPhotos(root, emptySet()).single()

        file.appendText(" still being copied")

        assertFalse(candidate.isUnchanged())
    }
}
