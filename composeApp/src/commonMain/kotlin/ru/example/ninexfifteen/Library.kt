package ru.example.ninexfifteen

import androidx.compose.ui.graphics.ImageBitmap

internal data class Photo(
    val catalogKey: String,
    val id: Long,
    val albumId: Long,
    val relativePath: String,
    val date: String?,
    val uniqueHash: String?,
    val fileSize: Long,
)

internal data class Tag(val id: Long, val parentId: Long?, val name: String)
internal data class Album(val id: Long, val rootId: Long, val path: String)
internal data class PhotoTagSelection(val assignedIds: Set<Long>, val writable: Boolean)

internal data class Library(
    val photos: List<Photo>,
    val tags: List<Tag>,
    val albums: List<Album>,
    val assignments: Map<Long, Set<Long>>,
)

internal interface LibraryRepository {
    val location: String
    suspend fun load(): Library
    suspend fun loadPhotoTags(photo: Photo): PhotoTagSelection
    suspend fun setPhotoTag(photo: Photo, tagId: Long, assigned: Boolean)
    suspend fun image(photo: Photo, large: Boolean, thumbnailSize: Int): ImageBitmap?
    suspend fun copy(photos: List<Photo>, destination: String): CopyResult
    suspend fun showContainingFolders(photos: List<Photo>)
}

internal data class CopyResult(val copied: Int, val skipped: Int)

internal data class Filters(
    val tags: Set<Long> = emptySet(),
    val albums: Set<Long> = emptySet(),
    val from: String = "",
    val to: String = "",
) {
    fun matches(photo: Photo, assigned: Set<Long>): Boolean =
        (tags.isEmpty() || assigned.any(tags::contains)) &&
            (albums.isEmpty() || photo.albumId in albums) &&
            (from.isEmpty() || (photo.date != null && photo.date >= from)) &&
            (to.isEmpty() || (photo.date != null && photo.date <= to))
}

internal data class TreeRow(val id: Long, val label: String, val depth: Int, val branch: Set<Long>)

internal fun tagRows(tags: List<Tag>): List<TreeRow> = treeRows(tags.map { Node(it.id, it.parentId, it.name) })

internal fun albumRows(albums: List<Album>): List<TreeRow> {
    val byPath = albums.associateBy { it.rootId to it.path.trim('/') }
    return treeRows(albums.map { album ->
        val path = album.path.trim('/')
        val parent = byPath[album.rootId to path.substringBeforeLast('/', "")]?.id
        Node(album.id, parent?.takeUnless { it == album.id }, path.substringAfterLast('/').ifEmpty { "Collection" })
    })
}

private data class Node(val id: Long, val parent: Long?, val label: String)

private fun treeRows(nodes: List<Node>): List<TreeRow> = buildList {
    val ids = nodes.mapTo(mutableSetOf(), Node::id)
    val children = nodes.groupBy { it.parent?.takeIf(ids::contains) }
    val visited = mutableSetOf<Long>()

    fun append(node: Node, depth: Int): Set<Long> {
        if (!visited.add(node.id)) return emptySet()
        val rowIndex = size
        add(TreeRow(node.id, node.label, depth, emptySet()))
        val branch = buildSet {
            add(node.id)
            children[node.id].orEmpty().forEach { addAll(append(it, depth + 1)) }
        }
        this[rowIndex] = TreeRow(node.id, node.label, depth, branch)
        return branch
    }

    children[null].orEmpty().forEach { append(it, 0) }
    nodes.forEach { append(it, 0) }
}
