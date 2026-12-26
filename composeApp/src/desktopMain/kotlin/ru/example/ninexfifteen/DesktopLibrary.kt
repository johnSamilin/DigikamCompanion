package ru.example.ninexfifteen

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import org.sqlite.SQLiteConfig
import java.awt.Desktop
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.sql.Connection
import java.sql.DriverManager
import javax.imageio.ImageIO

internal class DesktopLibrary private constructor(private val root: File, private val catalog: File) : LibraryRepository {
    override val location: String get() = root.path
    private val catalogIdentity = identity()
    private val galleryThumbnails = GalleryThumbnails()
    private val thumbnails = catalog.parentFile.resolve("thumbnails-digikam.db").takeIf(File::isFile)
        ?: runCatching { findFile(root, "thumbnails-digikam.db") }.getOrNull()

    override suspend fun load(): Library = withContext(Dispatchers.IO) {
        openCatalog().use { db ->
            db.autoCommit = false
            val albums = db.select("SELECT id, albumRoot, relativePath FROM Albums ORDER BY relativePath") {
                Album(getLong(1), getLong(2), getString(3))
            }
            check(albums.map(Album::rootId).distinct().size <= 1) { "This version supports one collection per catalog." }
            val tags = db.select("SELECT id, pid, name FROM Tags WHERE $USER_TAG ORDER BY name") {
                Tag(getLong(1), getLong(2).let { if (wasNull()) null else it }, getString(3))
            }
            val photos = db.select(
                "SELECT i.id, i.album, $RELATIVE_PATH, info.creationDate, i.uniqueHash, i.fileSize " +
                    "FROM Images i JOIN Albums a ON a.id = i.album LEFT JOIN ImageInformation info ON info.imageid = i.id " +
                    "WHERE i.status = 1 ORDER BY info.creationDate DESC, i.id DESC",
            ) { Photo(catalog.path, getLong(1), getLong(2), getString(3), getString(4)?.take(10), getString(5), getLong(6)) }
            val assignments = db.select("SELECT imageid, tagid FROM ImageTags") { getLong(1) to getLong(2) }
                .groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
            db.commit()
            Library(photos, tags, albums, assignments)
        }
    }

    override suspend fun loadPhotoTags(photo: Photo): PhotoTagSelection = withContext(Dispatchers.IO) {
        openCatalog().use { db ->
            db.autoCommit = false
            checkPhoto(db, photo)
            val tags = db.select("SELECT tagid FROM ImageTags WHERE imageid = ?", photo.id) { getLong(1) }.toSet()
            db.commit()
            PhotoTagSelection(tags, catalog.canWrite() && catalog.parentFile.canWrite())
        }
    }

    override suspend fun setPhotoTag(photo: Photo, tagId: Long, assigned: Boolean) = withContext(Dispatchers.IO) {
        openCatalog(write = true).use { db ->
            db.autoCommit = false
            try {
                checkPhoto(db, photo)
                check(db.select("SELECT id FROM Tags WHERE id = ? AND $USER_TAG", tagId) { getLong(1) }.isNotEmpty()) {
                    "This tag is no longer available."
                }
                val statement = if (assigned) "INSERT OR IGNORE INTO ImageTags(imageid, tagid) VALUES (?, ?)"
                    else "DELETE FROM ImageTags WHERE imageid = ? AND tagid = ?"
                db.prepareStatement(statement).use {
                    it.setLong(1, photo.id)
                    it.setLong(2, tagId)
                    it.executeUpdate()
                }
                checkCatalog()
                db.commit()
            } catch (failure: Exception) {
                try {
                    db.rollback()
                } catch (rollbackFailure: Exception) {
                    failure.addSuppressed(rollbackFailure)
                }
                throw failure
            }
        }
        checkCatalog()
    }

    override suspend fun image(photo: Photo, large: Boolean, thumbnailSize: Int): ImageBitmap? {
        if (!large) return galleryThumbnails.load(photo, thumbnailSize) { loadThumbnail(photo, thumbnailSize) }
        return withContext(Dispatchers.IO) {
            resolve(photo)?.let { file -> runCatching { sampledImage(file, 2200) }.getOrNull() }
        }
    }

    private fun loadThumbnail(photo: Photo, maxSide: Int): ImageBitmap? {
        val file = resolve(photo) ?: return null
        val database = thumbnails
        if (database != null) {
            val decoded = runCatching {
                openDatabase(database).use { db -> readThumbnail(db, file, photo) }
                    ?.takeUnless(::isPgf)
                    ?.let { Image.makeFromEncoded(it).use { image -> image.toComposeImageBitmap() } }
            }.getOrNull()
            if (decoded != null) return decoded
        }
        return runCatching { sampledImage(file, maxSide) }.getOrNull()
    }

    override suspend fun copy(photos: List<Photo>, destination: String): CopyResult = withContext(Dispatchers.IO) {
        val folder = File(destination).canonicalFile
        require(folder.isDirectory) { "The copy destination is unavailable." }
        val copied = photos.count { photo ->
            val file = resolve(photo) ?: return@count false
            val relative = root.toPath().relativize(file.toPath())
            val parent = folder.toPath().resolve(relative).parent.toFile().canonicalFile.toPath()
            if (!parent.startsWith(folder.toPath())) return@count false
            val target = parent.resolve(relative.fileName)
            try {
                Files.createDirectories(parent)
                val output = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
                try {
                    output.use { stream -> Files.copy(file.toPath(), stream) }
                } catch (failure: IOException) {
                    runCatching { Files.deleteIfExists(target) }
                    throw failure
                }
                true
            } catch (_: IOException) {
                false
            }
        }
        CopyResult(copied, photos.size - copied)
    }

    override suspend fun showContainingFolders(photos: List<Photo>) = withContext(Dispatchers.IO) {
        check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            "Opening folders is not supported on this system."
        }
        val folders = photos.mapNotNull { resolve(it)?.parentFile }.distinct()
        check(folders.isNotEmpty()) { "The selected files are unavailable." }
        folders.forEach(Desktop.getDesktop()::open)
    }

    private fun resolve(photo: Photo): File? = root.resolve(photo.relativePath).canonicalFile
        .takeIf { it.toPath().startsWith(root.toPath()) && it.isFile }

    private fun openCatalog(write: Boolean = false): Connection {
        checkCatalog()
        return openDatabase(catalog, write)
    }

    private fun checkCatalog() {
        check(identity() == catalogIdentity) { "The catalog was replaced. Reopen the library." }
    }

    private fun identity(): Any? = Files.readAttributes(catalog.toPath(), BasicFileAttributes::class.java).fileKey()

    private fun checkPhoto(db: Connection, photo: Photo) {
        check(photo.catalogKey == catalog.path) { "This photo belongs to another catalog." }
        val path = db.select(
            "SELECT $RELATIVE_PATH FROM Images i JOIN Albums a ON a.id = i.album " +
                "WHERE i.id = ? AND i.album = ? AND i.status = 1", photo.id, photo.albumId,
        ) { getString(1) }.singleOrNull()
        check(path == photo.relativePath) { "This photo is no longer at its catalog location. Reopen the library." }
    }

    companion object {
        private const val USER_TAG = "id != 0 AND name NOT GLOB '_Digikam_*'"
        private const val RELATIVE_PATH = "ltrim(trim(a.relativePath, '/') || '/' || i.name, '/')"

        fun open(root: File): DesktopLibrary {
            val canonicalRoot = root.canonicalFile
            require(canonicalRoot.isDirectory) { "The collection folder is unavailable." }
            val catalog = findFile(canonicalRoot, "digikam4.db")
                ?: error("digikam4.db was not found in this folder.")
            return DesktopLibrary(canonicalRoot, catalog)
        }

        private fun findFile(root: File, name: String): File? {
            val direct = root.resolve(name)
            if (direct.isFile && direct.canonicalFile.toPath().startsWith(root.toPath())) return direct.canonicalFile
            return Files.find(root.toPath(), Int.MAX_VALUE, { path, attrs -> attrs.isRegularFile && path.fileName.toString() == name })
                .use { files ->
                    val matches = files.limit(2).toList()
                    check(matches.size <= 1) { "Several $name files were found. Select the exact collection folder." }
                    matches.firstOrNull()?.toFile()
                }
        }

        private fun openDatabase(file: File, write: Boolean = false): Connection {
            val config = SQLiteConfig().apply {
                setReadOnly(!write)
                setBusyTimeout(3000)
                if (write) {
                    setOpenMode(org.sqlite.SQLiteOpenMode.READWRITE)
                    resetOpenMode(org.sqlite.SQLiteOpenMode.CREATE)
                    setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE)
                }
            }
            return DriverManager.getConnection("jdbc:sqlite:${file.path}", config.toProperties())
        }

        private fun readThumbnail(db: Connection, file: File, photo: Photo): ByteArray? = db.select(
            "SELECT t.data FROM Thumbnails t JOIN FilePaths p ON p.thumbId = t.id WHERE p.path IN (?, ?) LIMIT 1",
            file.path, file.toURI().toString(),
        ) { getBytes(1) }.firstOrNull() ?: photo.uniqueHash?.let { hash ->
            db.select(
                "SELECT t.data FROM Thumbnails t JOIN UniqueHashes h ON h.thumbId = t.id " +
                    "WHERE h.uniqueHash = ? AND h.fileSize = ? LIMIT 1", hash, photo.fileSize,
            ) { getBytes(1) }.firstOrNull()
        }

        private fun sampledImage(file: File, maxSide: Int): ImageBitmap? = ImageIO.createImageInputStream(file)?.use { input ->
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return@use null
            try {
                reader.setInput(input, true, true)
                val longSide = maxOf(reader.getWidth(0), reader.getHeight(0))
                val sample = ((longSide - 1) / maxSide + 1).coerceAtLeast(1)
                val options = reader.defaultReadParam.apply { setSourceSubsampling(sample, sample, 0, 0) }
                reader.read(0, options).toComposeImageBitmap()
            } finally {
                reader.dispose()
            }
        }
    }
}

private fun <T> Connection.select(sql: String, vararg args: Any, read: java.sql.ResultSet.() -> T): List<T> =
    prepareStatement(sql).use { statement ->
        args.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
        statement.executeQuery().use { result -> buildList { while (result.next()) add(result.read()) } }
    }

private fun isPgf(data: ByteArray): Boolean =
    data.size >= 3 && data[0] == 'P'.code.toByte() && data[1] == 'G'.code.toByte() && data[2] == 'F'.code.toByte()
