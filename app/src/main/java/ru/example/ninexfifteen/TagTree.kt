package ru.example.ninexfifteen

internal class TagTree(tags: List<DigikamLibrary.Tag>) {
    private val childrenByParent = tags.groupBy(DigikamLibrary.Tag::parentId)
    private val tagsById = tags.associateBy(DigikamLibrary.Tag::id)

    val systemTagIds: Set<Long> = buildSet {
        fun hideBranch(tag: DigikamLibrary.Tag) {
            if (!add(tag.id)) return
            childrenByParent[tag.id].orEmpty().forEach(::hideBranch)
        }
        tags.filter { it.name.startsWith("_Digikam_", ignoreCase = true) }.forEach(::hideBranch)
    }

    val rows: List<Row> = buildList {
        val tagIds = tags.mapTo(mutableSetOf(), DigikamLibrary.Tag::id)
        val visited = systemTagIds.toMutableSet()
        fun addBranch(tag: DigikamLibrary.Tag, depth: Int) {
            if (!visited.add(tag.id)) return
            add(Row(tag, depth))
            childrenByParent[tag.id].orEmpty().forEach { addBranch(it, depth + 1) }
        }
        tags.filter { it.parentId !in tagIds }.forEach { addBranch(it, 0) }
        // Keep tags from malformed branches that have no root.
        tags.forEach { addBranch(it, 0) }
    }

    fun parentChoices(tagId: Long?): List<Row> {
        if (tagId == null) return rows
        val subtree = mutableSetOf<Long>()
        fun collect(id: Long) {
            if (!subtree.add(id)) return
            childrenByParent[id].orEmpty().forEach { collect(it.id) }
        }
        collect(tagId)
        return rows.filterNot { it.tag.id in subtree }
    }

    fun path(tag: DigikamLibrary.Tag): String {
        val names = mutableListOf<String>()
        val visited = mutableSetOf<Long>()
        var current: DigikamLibrary.Tag? = tag
        while (current != null && visited.add(current.id)) {
            names.add(current.name)
            current = current.parentId?.let(tagsById::get)
        }
        return names.asReversed().joinToString(" / ")
    }

    fun validateEdit(tagId: Long?, parentId: Long, name: String): String {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty() && '/' !in cleanName && '\u0000' !in cleanName) {
            "Enter a tag name without slashes."
        }
        require(!cleanName.startsWith("_Digikam_", ignoreCase = true)) { "This name is reserved by digiKam." }
        require(tagId == null || rows.any { it.tag.id == tagId }) { "This tag is no longer available." }
        require(parentId == 0L || parentChoices(tagId).any { it.tag.id == parentId }) { "Choose a valid parent tag." }
        require(rows.none { (tag) -> tag.id != tagId && (tag.parentId ?: 0L) == parentId && tag.name == cleanName }) {
            "A tag with this name already exists under that parent."
        }
        return cleanName
    }

    data class Row(val tag: DigikamLibrary.Tag, val depth: Int)
}
