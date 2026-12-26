package ru.example.ninexfifteen

import java.nio.file.Files
import java.sql.DriverManager
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DesktopLibraryTest {
    @Test
    fun `viewer changes only one assignment and repeating a write is harmless`() = runBlocking {
        val root = Files.createTempDirectory("ninexfifteen-catalog").toFile()
        try {
            val database = root.resolve("digikam4.db")
            DriverManager.getConnection("jdbc:sqlite:${database.absolutePath}").use { connection ->
                connection.createStatement().use { stmt ->
                    listOf(
                        "CREATE TABLE Albums (id INTEGER PRIMARY KEY, albumRoot INTEGER, relativePath TEXT)",
                        "CREATE TABLE Images (id INTEGER PRIMARY KEY, album INTEGER, name TEXT, status INTEGER, uniqueHash TEXT, fileSize INTEGER)",
                        "CREATE TABLE ImageInformation (imageid INTEGER, creationDate TEXT)",
                        "CREATE TABLE Tags (id INTEGER PRIMARY KEY, pid INTEGER, name TEXT)",
                        "CREATE TABLE ImageTags (imageid INTEGER, tagid INTEGER, UNIQUE(imageid, tagid))",
                        "INSERT INTO Albums VALUES (7, 1, '/2026')",
                        "INSERT INTO Images VALUES (41, 7, 'one.jpg', 1, NULL, 12), (42, 7, 'two.jpg', 1, NULL, 13)",
                        "INSERT INTO Tags VALUES (1, 0, 'Parent'), (2, 1, 'Child'), (3, 0, '_Digikam_Internal')",
                        "INSERT INTO ImageTags VALUES (42, 2)",
                    ).forEach(stmt::execute)
                }
            }
            val library = DesktopLibrary.open(root)
            val gallery = library.load()
            val one = gallery.photos.single { it.id == 41L }
            val two = gallery.photos.single { it.id == 42L }
            assertEquals(listOf(2L, 1L), gallery.tags.map { it.id })
            library.setPhotoTag(one, 1, true)
            library.setPhotoTag(one, 1, true)
            assertEquals(setOf(1L), library.loadPhotoTags(one).assignedIds)
            assertEquals(setOf(2L), library.loadPhotoTags(two).assignedIds)
            assertFailsWith<IllegalStateException> { library.setPhotoTag(one.copy(relativePath = "2026/two.jpg"), 1, false) }
            assertFailsWith<IllegalStateException> { library.setPhotoTag(one.copy(catalogKey = "another catalog"), 1, false) }
            assertFailsWith<IllegalStateException> { library.setPhotoTag(one, 3, true) }
            assertEquals(setOf(1L), library.loadPhotoTags(one).assignedIds)
            library.setPhotoTag(one, 1, false)
            library.setPhotoTag(one, 1, false)
            assertEquals(emptySet(), library.loadPhotoTags(one).assignedIds)
            assertEquals(setOf(2L), library.loadPhotoTags(two).assignedIds)
        } finally {
            root.deleteRecursively()
        }
    }
}
