package ru.example.ninexfifteen

import android.content.Context
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque

class DigikamLibrary(private val context: Context) {
    fun load(): Library? {
        val tree = AppSettings.rootFolderUri(context)
        val root = AppSettings.rootFolder(tree)
        val databaseFile = findLibraryDatabase(tree) ?: return null

        databaseFile.use { file ->
            return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
                Library(
                    statistics = Statistics(
                        photos = queryCount(database, "Images"),
                        albums = queryCount(database, "Albums"),
                        tags = queryCount(database, "Tags WHERE id != 0 AND name NOT GLOB '_Digikam_*'"),
                    ),
                    photos = queryPhotos(
                        database,
                        AppSettings.selectedTagIds(context),
                        AppSettings.selectedAlbumIds(context),
                    ),
                    thumbnailDatabasePath = findThumbnailDatabase(databaseFile),
                    source = Source(root, databaseFile.key),
                )
            }
        }
    }

    internal fun loadSemanticCatalog(): SemanticCatalog? {
        val tree = AppSettings.rootFolderUri(context)
        val root = AppSettings.rootFolder(tree)
        val databaseFile = findLibraryDatabase(tree) ?: return null
        return databaseFile.use { file ->
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
                SemanticCatalog(Source(root, file.key), queryPhotos(database, emptySet(), emptySet(), imagesOnly = true))
            }
        }
    }

    fun loadPhotos(tagIds: Set<Long>): List<Photo> = openDatabase { database ->
        queryPhotos(database, tagIds, emptySet())
    } ?: emptyList()

    fun loadTags(): List<Tag> = openDatabase(preferDirect = true, block = ::queryTags) ?: emptyList()

    private fun queryTags(database: SQLiteDatabase): List<Tag> = buildList {
        database.rawQuery("SELECT id, pid, name FROM Tags WHERE id != 0 ORDER BY name", null).use { cursor ->
            while (cursor.moveToNext()) {
                add(Tag(cursor.getLong(0), cursor.takeIf { !it.isNull(1) }?.getLong(1), cursor.getString(2)))
            }
        }
    }

    internal fun saveTag(tagId: Long?, parentId: Long, name: String): Tag = withWritableDatabase { database ->
        val tags = queryTags(database)
        val cleanName = TagTree(tags).validateEdit(tagId, parentId, name)
        val original = tags.find { it.id == tagId }
        val values = ContentValues().apply {
            put("name", cleanName)
            if (original == null || (original.parentId ?: 0L) != parentId) put("pid", parentId)
        }
        // digiKam's SQLite triggers maintain the ancestor index (TagsTree).
        val savedId = if (tagId == null) {
            database.insertOrThrow("Tags", null, values)
        } else {
            database.update("Tags", values, "id = ?", arrayOf(tagId.toString()))
            tagId
        }
        Tag(savedId, if (values.containsKey("pid")) parentId else original?.parentId, cleanName)
    }

    fun loadPhotoTags(paths: List<String>): PhotoTagSelection = requireNotNull(openDatabase(preferDirect = true) { database ->
        val tagsByPhoto = paths.distinct().associateWith { path ->
            val imageId = imageIdForPath(database, path)
            buildSet {
                database.rawQuery("SELECT tagid FROM ImageTags WHERE imageid = ?", arrayOf(imageId.toString())).use { cursor ->
                    while (cursor.moveToNext()) add(cursor.getLong(0))
                }
            }
        }
        PhotoTagSelection(queryTags(database), tagsByPhoto)
    }) { "digikam4.db was not found" }

    internal fun updatePhotoTags(paths: List<String>, changes: PhotoTags.Changes) {
        if (paths.isEmpty() || (changes.added.isEmpty() && changes.removed.isEmpty())) return
        withWritableDatabase { database ->
            val imageIds = paths.distinct().map { imageIdForPath(database, it) }
            val hasFaceRegions = changes.removed.isNotEmpty() && DigikamFaceTags.hasRegionsTable(database)
            val tags = TagTree(queryTags(database)).rows.associateBy { it.tag.id }
            check(changes.added.all { it in tags }) { "A selected tag is no longer available." }
            imageIds.forEach { imageId ->
                changes.removed.forEach { tagId ->
                    check(!hasFaceRegions || !DigikamFaceTags.hasConfirmedFace(database, imageId, tagId)) {
                        "Remove the face mark for ${tags[tagId]?.tag?.name ?: "this tag"} before removing its photo tag."
                    }
                    database.delete("ImageTags", "imageid = ? AND tagid = ?", arrayOf(imageId.toString(), tagId.toString()))
                }
                changes.added.forEach { tagId -> assignImageTag(database, imageId, tagId) }
            }
        }
    }

    internal fun loadFaces(path: String): FaceSelection = requireNotNull(openDatabase(preferDirect = true) { database ->
        check(DigikamFaceTags.hasRegionsTable(database)) { "This digiKam database does not support face marks." }
        FaceSelection(
            queryTags(database), DigikamFaceTags.load(database, imageIdForPath(database, path)),
            DigikamFaceTags.specialTagIds(database),
        )
    }) { "digikam4.db was not found" }

    internal fun updateFace(path: String, region: FaceRegion, previous: FaceMark?, tagId: Long?) {
        withWritableDatabase { database ->
            val imageId = imageIdForPath(database, path)
            val tag = tagId?.let { id ->
                val row = TagTree(queryTags(database)).rows.find { it.tag.id == id }
                require(row != null && id !in DigikamFaceTags.specialTagIds(database)) { "Choose a valid face tag." }
                row.tag
            }
            DigikamFaceTags.update(database, imageId, region, previous, tag)
            tag?.let { assignImageTag(database, imageId, it.id) }
        }
    }

    private fun assignImageTag(database: SQLiteDatabase, imageId: Long, tagId: Long) {
        database.execSQL(
            "INSERT INTO ImageTags (imageid, tagid) SELECT ?, ? WHERE NOT EXISTS " +
                "(SELECT 1 FROM ImageTags WHERE imageid = ? AND tagid = ?)",
            arrayOf(imageId, tagId, imageId, tagId),
        )
    }

    private fun imageIdForPath(database: SQLiteDatabase, path: String): Long {
        val relativePath = File(path).relativeToOrNull(AppSettings.rootFolder(context))
            ?.invariantSeparatorsPath?.trim('/')
            ?: error("Photo is outside the library: $path")
        return database.rawQuery(
            "SELECT i.id FROM Images i JOIN Albums a ON a.id = i.album " +
                "WHERE trim(trim(a.relativePath, '/') || '/' || i.name, '/') = ? LIMIT 1",
            arrayOf(relativePath),
        ).use { cursor ->
            check(cursor.moveToFirst()) { "Photo is not in digikam4.db: $relativePath" }
            cursor.getLong(0)
        }
    }

    fun loadAlbums(): List<Album> = openDatabase { database ->
        buildList {
            database.rawQuery(
                "SELECT id, albumRoot, relativePath FROM Albums ORDER BY relativePath",
                null,
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    add(Album(cursor.getLong(0), cursor.getLong(1), cursor.getString(2)))
                }
            }
        }
    } ?: emptyList()

    fun indexSortedPhotos(photos: List<PhotoSorting.SortedPhoto>): Int? {
        if (photos.isEmpty()) return 0
        val databaseFile = findDatabaseInDirectory(AppSettings.rootFolder(context))
            ?: findDatabaseInDirectory(Environment.getExternalStorageDirectory())
            ?: return null

        databaseFile.use { file ->
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { database ->
                database.beginTransaction()
                try {
                    val albumRoot = database.rawQuery("SELECT albumRoot FROM Albums LIMIT 1", null).use { cursor ->
                        if (cursor.moveToFirst()) cursor.getLong(0) else 1L
                    }
                    val albums = mutableMapOf<String, Long>()
                    var added = 0
                    for (photo in photos) {
                        val album = albums.getOrPut(photo.folder) {
                            findOrCreateDigikamAlbum(database, albumRoot, "/${photo.folder}")
                        }
                        // Discovery may have registered the file after Sort Photos moved it.
                        val exists = database.rawQuery(
                            "SELECT 1 FROM Images WHERE album = ? AND name = ? LIMIT 1",
                            arrayOf(album.toString(), photo.file.name),
                        ).use { it.moveToFirst() }
                        if (exists) continue
                        val imageId = nextId(database, "Images")
                        database.insertOrThrow("Images", null, ContentValues().apply {
                            put("id", imageId)
                            put("name", photo.file.name)
                            put("album", album)
                            put("modificationDate", photo.file.lastModified().toDigikamDate())
                            put("fileSize", photo.file.length())
                            put("uniqueHash", "${photo.folder}/${photo.file.name}:${photo.file.lastModified()}:${photo.file.length()}")
                            put("status", 1)
                            put("category", 1)
                        })
                        database.insertOrThrow("ImageInformation", null, ContentValues().apply {
                            put("imageid", imageId)
                            put("format", photo.file.extension.uppercase())
                            put("colorDepth", 8)
                            put("colorModel", "RGB")
                            put("creationDate", photo.file.lastModified().toDigikamDate())
                            put("digitizationDate", photo.file.lastModified().toDigikamDate())
                            put("orientation", 1)
                            put("width", 0)
                            put("height", 0)
                        })
                        added++
                    }
                    database.setTransactionSuccessful()
                    return added
                } finally {
                    database.endTransaction()
                }
            }
        }
    }

    internal fun discoverPhotos(tree: Uri?): DigikamCollectionImporter.Result {
        check(AppSettings.hasLibraryAccess(context)) { "Access to photo files is required." }
        check(tree?.authority == EXTERNAL_STORAGE_AUTHORITY) { "Select a local collection folder first." }
        val root = AppSettings.rootFolder(tree)
        val database = root.resolve(DATABASE_NAME)
        check(Files.isRegularFile(database.toPath(), LinkOption.NOFOLLOW_LINKS) && database.canWrite()) {
            "The selected folder must contain a writable $DATABASE_NAME."
        }
        return DigikamCollectionImporter(root, database).scan {
            check(AppSettings.rootFolderUri(context) == tree) { "The selected collection changed during the scan." }
        }
    }

    private fun <T> openDatabase(preferDirect: Boolean = false, block: (SQLiteDatabase) -> T): T? {
        val databaseFile = (if (preferDirect) findDatabaseInDirectory(AppSettings.rootFolder(context)) else null)
            ?: findLibraryDatabase(AppSettings.rootFolderUri(context))
            ?: return null

        databaseFile.use { file ->
            return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use(block)
        }
    }

    private fun findLibraryDatabase(tree: Uri?): DatabaseFile? = tree?.let(::findDatabaseInTree)
        ?: findDatabaseInDirectory(Environment.getExternalStorageDirectory())

    private fun <T> withWritableDatabase(block: (SQLiteDatabase) -> T): T = synchronized(writeLock) {
        val databaseFile = findDatabaseInDirectory(AppSettings.rootFolder(context))
            ?: AppSettings.rootFolderUri(context)?.let(::findDatabaseInTree)
            ?: findDatabaseInDirectory(Environment.getExternalStorageDirectory())
            ?: error("digikam4.db was not found")
        databaseFile.use { file ->
            val result = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { database ->
                database.beginTransaction()
                try {
                    block(database).also { database.setTransactionSuccessful() }
                } finally {
                    database.endTransaction()
                }
            }
            if (file is CachedDatabaseFile) {
                requireNotNull(context.contentResolver.openOutputStream(file.sourceUri, "wt")) {
                    "Cannot write to the selected database"
                }.use { output -> File(file.path).inputStream().use { it.copyTo(output) } }
            }
            result
        }
    }

    private fun nextId(database: SQLiteDatabase, table: String): Long = database
        .rawQuery("SELECT COALESCE(MAX(id), 0) + 1 FROM $table", null)
        .use { cursor -> cursor.moveToFirst(); cursor.getLong(0) }

    private fun Long.toDigikamDate(): String = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
        Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()),
    )

    private fun queryPhotos(
        database: SQLiteDatabase,
        tagIds: Set<Long>,
        albumIds: Set<Long>,
        imagesOnly: Boolean = false,
    ): List<Photo> = buildList {
        val tagFilter = if (tagIds.isEmpty()) "" else "JOIN ImageTags tags ON tags.imageid = i.id"
        val filters = buildList {
            if (tagIds.isNotEmpty()) add("tags.tagid IN (${tagIds.joinToString { "?" }})")
            if (albumIds.isNotEmpty()) add("i.album IN (${albumIds.joinToString { "?" }})")
            if (imagesOnly) add("i.category = 1")
        }
        val whereClause = filters.takeIf { it.isNotEmpty() }?.joinToString(" AND ", prefix = "WHERE ") ?: ""
        database.rawQuery(
            """
            SELECT DISTINCT trim(a.relativePath, '/') || '/' || i.name,
                   info.creationDate,
                   i.uniqueHash,
                   i.fileSize,
                   i.id
            FROM Images i
            JOIN Albums a ON a.id = i.album
            LEFT JOIN ImageInformation info ON info.imageid = i.id
            $tagFilter
            $whereClause
            ORDER BY info.creationDate DESC, i.id DESC
            """.trimIndent(),
            (tagIds.toList() + albumIds).map(Long::toString).toTypedArray(),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                add(
                    Photo(
                        relativePath = cursor.getString(0).trim('/'),
                        date = cursor.getString(1)?.let(::parseDate),
                        uniqueHash = cursor.getString(2),
                        fileSize = cursor.getLong(3),
                        id = cursor.getLong(4),
                    ),
                )
            }
        }
    }

    private fun findThumbnailDatabase(databaseFile: DatabaseFile): String? {
        val besideCoreDatabase = File(databaseFile.path).parentFile?.resolve(THUMBNAIL_DATABASE_NAME)
        if (besideCoreDatabase?.isFile == true) return cacheThumbnailDatabase(besideCoreDatabase)

        val source = AppSettings.rootFolder(context)
            .walkTopDown()
            .firstOrNull { it.isFile && it.name == THUMBNAIL_DATABASE_NAME }
            ?: return null
        return cacheThumbnailDatabase(source)
    }

    private fun cacheThumbnailDatabase(source: File): String {
        val cached = File(context.cacheDir, THUMBNAIL_DATABASE_NAME)
        if (cached.isFile && cached.length() == source.length() && cached.lastModified() >= source.lastModified()) {
            return cached.path
        }

        source.inputStream().use { input ->
            cached.outputStream().use { output -> input.copyTo(output) }
        }
        cached.setLastModified(source.lastModified())
        return cached.path
    }

    private fun parseDate(value: String): LocalDate? = runCatching {
        OffsetDateTime.parse(value).toLocalDate()
    }.recoverCatching {
        LocalDateTime.parse(value).toLocalDate()
    }.getOrNull()

    private fun queryCount(database: SQLiteDatabase, table: String): Int = database
        .rawQuery("SELECT COUNT(*) FROM $table", null)
        .use { cursor ->
            cursor.moveToFirst()
            cursor.getInt(0)
        }

    private fun findDatabaseInDirectory(root: File): DatabaseFile? {
        val database = root.resolve(DATABASE_NAME).takeIf(File::isFile)
            ?: root.walkTopDown().firstOrNull { it.isFile && it.name == DATABASE_NAME }
        return database?.let(::DirectDatabaseFile)
    }

    private fun findDatabaseInTree(treeUri: Uri): DatabaseFile? {
        val rootId = DocumentsContract.getTreeDocumentId(treeUri)
        val documentIds = ArrayDeque<String>()
        documentIds.add(rootId)

        while (documentIds.isNotEmpty()) {
            val parentId = documentIds.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            context.contentResolver.query(childrenUri, PROJECTION, null, null, null)?.use { cursor ->
                val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeTypeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (cursor.moveToNext()) {
                    val documentId = cursor.getString(idIndex)
                    if (cursor.getString(nameIndex) == DATABASE_NAME) {
                        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
                        if (parentId == rootId && treeUri.authority == EXTERNAL_STORAGE_AUTHORITY &&
                            AppSettings.hasLibraryAccess(context)
                        ) {
                            val direct = AppSettings.rootFolder(treeUri).resolve(DATABASE_NAME)
                            if (direct.isFile && direct.canRead()) return DirectDatabaseFile(direct, documentUri.toString())
                        }
                        return CachedDatabaseFile(copyToCache(documentUri), documentUri)
                    }
                    if (cursor.getString(mimeTypeIndex) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        documentIds.add(documentId)
                    }
                }
            }
        }
        return null
    }

    private fun copyToCache(uri: Uri): File {
        val cacheFile = File.createTempFile("digikam4-", ".db", context.cacheDir)
        context.contentResolver.openInputStream(uri)?.use { input ->
            cacheFile.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Cannot open the selected database")
        return cacheFile
    }

    data class Library(
        val statistics: Statistics,
        val photos: List<Photo>,
        val thumbnailDatabasePath: String?,
        val source: Source,
    )
    data class Source(val root: File, val databaseKey: String) {
        val key: String get() = "${root.absolutePath}\n$databaseKey"
    }
    internal data class SemanticCatalog(val source: Source, val photos: List<Photo>)
    data class Statistics(val photos: Int, val albums: Int, val tags: Int)
    data class Photo(
        val relativePath: String,
        val date: LocalDate?,
        val uniqueHash: String?,
        val fileSize: Long,
        val id: Long,
    )
    data class Tag(val id: Long, val parentId: Long?, val name: String)
    data class PhotoTagSelection(val tags: List<Tag>, val tagsByPhoto: Map<String, Set<Long>>)
    internal data class FaceSelection(val tags: List<Tag>, val marks: List<FaceMark>, val specialTagIds: Set<Long>)
    data class Album(val id: Long, val rootId: Long, val relativePath: String)

    private interface DatabaseFile : AutoCloseable {
        val path: String
        val key: String
    }

    private class DirectDatabaseFile(file: File, override val key: String = file.absolutePath) : DatabaseFile {
        override val path = file.path
        override fun close() = Unit
    }

    private class CachedDatabaseFile(private val file: File, val sourceUri: Uri) : DatabaseFile {
        override val path = file.path
        override val key = sourceUri.toString()
        override fun close() {
            file.delete()
        }
    }

    private companion object {
        const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
        const val DATABASE_NAME = "digikam4.db"
        const val THUMBNAIL_DATABASE_NAME = "thumbnails-digikam.db"
        val writeLock = Any()
        val PROJECTION = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
    }
}
