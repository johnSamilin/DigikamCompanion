package ru.example.ninexfifteen

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import android.system.Os
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class DigikamCollectionImporter(private val root: File, private val databaseFile: File) {
    fun scan(checkSelection: () -> Unit): Result {
        val identity = databaseIdentity()
        val (albumRoot, knownPaths) = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY)
            .use { database ->
                val albumRoot = singleAlbumRoot(database)
                albumRoot to catalogPaths(database, albumRoot)
            }
        val candidates = CollectionDiscovery.findNewPhotos(root, knownPaths)
        val prepared = candidates.mapNotNull(::readPhoto)
        checkSelection()
        check(databaseIdentity() == identity) { "The catalog changed during the scan. Scan again." }
        if (prepared.isEmpty()) return Result(added = 0, skipped = candidates.size)

        val result = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { database ->
            database.beginTransaction()
            try {
                checkSelection()
                check(databaseIdentity() == identity && singleAlbumRoot(database) == albumRoot) {
                    "The catalog changed during the scan. Scan again."
                }
                val currentPaths = catalogPaths(database, albumRoot)
                val albums = mutableMapOf<String, Long>()
                var added = 0
                var skipped = candidates.size - prepared.size
                for (photo in prepared) {
                    val candidate = photo.candidate
                    if (candidate.relativePath in currentPaths) continue
                    if (!candidate.isUnchanged()) {
                        skipped++
                        continue
                    }
                    val album = albums.getOrPut(candidate.albumPath) {
                        findOrCreateDigikamAlbum(database, albumRoot, candidate.albumPath)
                    }
                    insertPhoto(database, album, photo)
                    added++
                }
                checkSelection()
                check(databaseIdentity() == identity) { "The catalog changed during the scan. Scan again." }
                database.setTransactionSuccessful()
                Result(added, skipped)
            } finally {
                database.endTransaction()
            }
        }
        check(databaseIdentity() == identity) { "The catalog was replaced during the scan. Scan again." }
        return result
    }

    private fun databaseIdentity(): Pair<Long, Long> = Os.stat(databaseFile.path).let { it.st_dev to it.st_ino }

    private fun singleAlbumRoot(database: SQLiteDatabase): Long =
        database.rawQuery("SELECT id FROM AlbumRoots LIMIT 2", null).use { cursor ->
            check(cursor.moveToFirst()) { "The catalog has no digiKam collection." }
            val id = cursor.getLong(0)
            check(!cursor.moveToNext()) { "Scanning requires a catalog with one digiKam collection." }
            id
        }

    private fun catalogPaths(database: SQLiteDatabase, albumRoot: Long): Set<String> = buildSet {
        database.rawQuery(
            "SELECT a.relativePath, i.name FROM Images i JOIN Albums a ON a.id = i.album WHERE a.albumRoot = ?",
            arrayOf(albumRoot.toString()),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                add((cursor.getString(0).trim('/') + "/" + cursor.getString(1)).trimStart('/'))
            }
        }
    }

    private fun readPhoto(candidate: CollectionDiscovery.Candidate): PreparedPhoto? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(candidate.file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val exif = try {
            ExifInterface(candidate.file)
        } catch (_: IOException) {
            null
        }
        val created = exif?.dateTimeOriginal?.takeIf { it > 0 } ?: candidate.stamp.modified
        val date = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(Instant.ofEpochMilli(created).atZone(ZoneId.systemDefault()))
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        return PreparedPhoto(candidate, bounds.outWidth, bounds.outHeight, date, orientation)
    }

    private fun insertPhoto(database: SQLiteDatabase, album: Long, photo: PreparedPhoto) {
        val candidate = photo.candidate
        val imageId = database.insertOrThrow("Images", null, ContentValues().apply {
            put("album", album)
            put("name", candidate.file.name)
            put("status", 1)
            put("category", 1)
            put("fileSize", candidate.stamp.bytes)
            // A null modificationDate asks desktop digiKam to rescan and populate its own hash and metadata.
        })
        database.insertOrThrow("ImageInformation", null, ContentValues().apply {
            put("imageid", imageId)
            put("creationDate", photo.date)
            put("width", photo.width)
            put("height", photo.height)
            put("format", candidate.file.extension.uppercase())
            photo.orientation?.let { put("orientation", it) }
        })
    }

    data class Result(val added: Int, val skipped: Int)

    private data class PreparedPhoto(
        val candidate: CollectionDiscovery.Candidate,
        val width: Int,
        val height: Int,
        val date: String,
        val orientation: Int?,
    )
}

internal fun findOrCreateDigikamAlbum(database: SQLiteDatabase, rootId: Long, relativePath: String): Long =
    database.rawQuery(
        "SELECT id FROM Albums WHERE albumRoot = ? AND relativePath = ? LIMIT 1",
        arrayOf(rootId.toString(), relativePath),
    ).use { cursor ->
        if (cursor.moveToFirst()) cursor.getLong(0)
        else database.insertOrThrow("Albums", null, ContentValues().apply {
            put("albumRoot", rootId)
            put("relativePath", relativePath)
        })
    }
