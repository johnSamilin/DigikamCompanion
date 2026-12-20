package ru.example.ninexfifteen

internal class TagTree(tags: List<DigikamLibrary.Tag>) {
    private val childrenByParent = tags.groupBy(DigikamLibrary.Tag::parentId)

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

    data class Row(val tag: DigikamLibrary.Tag, val depth: Int)
}
