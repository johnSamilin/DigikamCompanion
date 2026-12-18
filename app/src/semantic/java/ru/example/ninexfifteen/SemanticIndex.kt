package ru.example.ninexfifteen

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.IOException

internal class SemanticIndex(context: Context, source: DigikamLibrary.Source) {
    private val db = database(context)
    private val root = source.root.canonicalFile
    private val modelHash = SemanticEncoder.modelHash(context)
    private val scope = arrayOf(source.key, modelHash)
    val revision = "$SCHEMA_VERSION:$modelHash"

    data class FileStamp(val lastModified: Long, val size: Long) {
        companion object {
            fun read(file: File): FileStamp? = file.takeIf { it.isFile }?.let {
                FileStamp(it.lastModified(), it.length())
            }
        }
    }

    data class IndexEntry(val relativePath: String, val uniqueHash: String?, val stamp: FileStamp, val embedded: Boolean) {
        fun matches(photo: DigikamLibrary.Photo) = relativePath == photo.relativePath && uniqueHash == photo.uniqueHash
    }

    data class Update(val photo: DigikamLibrary.Photo, val stamp: FileStamp?, val vector: FloatArray?)

    fun resolve(relativePath: String): File? = try {
        File(root, relativePath).canonicalFile.takeIf { it.path.startsWith(root.path.trimEnd('/') + "/") }
    } catch (_: IOException) {
        null
    }

    fun snapshot(): Map<Long, IndexEntry> = buildMap {
        db.rawQuery(
            "SELECT image_id, path, catalog_hash, modified_at, size, vector IS NOT NULL FROM embeddings WHERE $SCOPE",
            scope,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                put(cursor.getLong(0), IndexEntry(cursor.getString(1), cursor.getString(2),
                    FileStamp(cursor.getLong(3), cursor.getLong(4)), cursor.getInt(5) != 0))
            }
        }
    }

    fun hasEmbeddings(): Boolean = db.rawQuery(
        "SELECT 1 FROM embeddings WHERE $SCOPE AND vector IS NOT NULL LIMIT 1", scope,
    ).use { it.moveToFirst() }

    fun prune(removedIds: Set<Long>) = db.transaction {
        db.delete("embeddings", "library = ? AND model_hash != ?", scope)
        db.compileStatement("DELETE FROM embeddings WHERE $SCOPE AND image_id = ?").use { delete ->
            delete.bindString(1, scope[0])
            delete.bindString(2, scope[1])
            removedIds.forEach { id ->
                delete.bindLong(3, id)
                delete.executeUpdateDelete()
            }
        }
    }

    fun write(updates: List<Update>) = db.transaction {
        for ((photo, stamp, vector) in updates) {
            if (stamp == null) {
                db.delete("embeddings", "$SCOPE AND image_id = ?", scope + photo.id.toString())
            } else {
                db.replaceOrThrow("embeddings", null, ContentValues().apply {
                    put("library", scope[0])
                    put("model_hash", scope[1])
                    put("image_id", photo.id)
                    put("path", photo.relativePath)
                    put("catalog_hash", photo.uniqueHash)
                    put("modified_at", stamp.lastModified)
                    put("size", stamp.size)
                    put("vector", vector?.let(::encodeEmbedding))
                })
            }
        }
    }

    fun search(
        candidates: List<DigikamLibrary.Photo>,
        query: FloatArray,
        excludedPath: String?,
        checkCancellation: () -> Unit,
    ): List<SemanticMatch> {
        val byId = candidates.associateBy(DigikamLibrary.Photo::id)
        val ranking = SemanticRanking(query, limit = 100)
        // Keep all cursor windows on the same snapshot while WorkManager commits new batches.
        db.transaction {
            db.rawQuery(
                "SELECT image_id, path, catalog_hash, modified_at, size, vector FROM embeddings WHERE $SCOPE AND vector IS NOT NULL",
                scope,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    checkCancellation()
                    val photo = byId[cursor.getLong(0)] ?: continue
                    if (photo.relativePath == excludedPath || photo.relativePath != cursor.getString(1) ||
                        photo.uniqueHash != cursor.getString(2)
                    ) continue
                    val vector = decodeEmbedding(cursor.getBlob(5), query.size) ?: continue
                    ranking.offer(photo.id, vector) {
                        val stamp = resolve(photo.relativePath)?.let(FileStamp::read)
                        stamp == FileStamp(cursor.getLong(3), cursor.getLong(4))
                    }
                }
            }
        }
        return ranking.results()
    }

    private inline fun SQLiteDatabase.transaction(block: () -> Unit) {
        beginTransactionNonExclusive()
        try {
            block()
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    companion object {
        // Bump for schema or preprocessing changes; model artifact changes have their own hash.
        private const val SCHEMA_VERSION = 1
        private const val SCOPE = "library = ? AND model_hash = ?"
        private var helper: SQLiteOpenHelper? = null

        fun revision(context: Context): String = "$SCHEMA_VERSION:${SemanticEncoder.modelHash(context)}"

        @Synchronized
        private fun database(context: Context): SQLiteDatabase {
            val app = context.applicationContext
            return (helper ?: IndexDatabase(app).also { helper = it }).writableDatabase
        }
    }

    private class IndexDatabase(context: Context) : SQLiteOpenHelper(
        context, File(context.noBackupFilesDir, "semantic.db").path, null, SCHEMA_VERSION,
    ) {
        init { setWriteAheadLoggingEnabled(true) }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("""
                CREATE TABLE embeddings (
                    library TEXT NOT NULL,
                    model_hash TEXT NOT NULL,
                    image_id INTEGER NOT NULL,
                    path TEXT NOT NULL,
                    catalog_hash TEXT,
                    modified_at INTEGER NOT NULL,
                    size INTEGER NOT NULL,
                    vector BLOB,
                    PRIMARY KEY (library, model_hash, image_id)
                ) WITHOUT ROWID
            """.trimIndent())
        }

        // The index is derived data and can be rebuilt after an upgrade.
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            db.execSQL("DROP TABLE embeddings")
            onCreate(db)
        }

        override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) =
            onUpgrade(db, oldVersion, newVersion)
    }
}
