package ru.example.ninexfifteen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TagTreeTest {
    @Test fun branchesKeepSiblingOrderAndIndentEachLevel() {
        val tags = listOf(
            DigikamLibrary.Tag(1, 2, "Alpaca"),
            DigikamLibrary.Tag(2, 4, "Animals"),
            DigikamLibrary.Tag(3, 0, "Places"),
            DigikamLibrary.Tag(4, 0, "Subjects"),
            DigikamLibrary.Tag(5, 4, "Vehicles"),
        )

        val rows = TagTree(tags).rows

        assertEquals(listOf("Places", "Subjects", "Animals", "Alpaca", "Vehicles"), rows.map { it.tag.name })
        assertEquals(listOf(0, 0, 1, 2, 1), rows.map { it.depth })
    }

    @Test fun aSystemTagHidesItsEntireBranch() {
        val tags = listOf(
            DigikamLibrary.Tag(1, 0, "_Digikam_Tags"),
            DigikamLibrary.Tag(2, 1, "Internal"),
            DigikamLibrary.Tag(3, 2, "Nested internal"),
            DigikamLibrary.Tag(4, null, "Visible"),
        )

        val tree = TagTree(tags)

        assertEquals(setOf(1L, 2L, 3L), tree.systemTagIds)
        assertEquals(listOf(TagTree.Row(tags.last(), 0)), tree.rows)
    }

    @Test fun editingCannotMoveATagBelowItsOwnDescendant() {
        val tree = TagTree(listOf(
            DigikamLibrary.Tag(1, 0, "People"),
            DigikamLibrary.Tag(2, 1, "Friends"),
            DigikamLibrary.Tag(3, 2, "Sam"),
            DigikamLibrary.Tag(4, 0, "Places"),
        ))

        assertEquals(listOf(4L), tree.parentChoices(1).map { it.tag.id })
        assertThrows(IllegalArgumentException::class.java) { tree.validateEdit(1, 3, "People") }
    }

    @Test fun rootTagsWithNullParentStillPreventDuplicateNames() {
        val tree = TagTree(listOf(DigikamLibrary.Tag(1, null, "People")))

        assertThrows(IllegalArgumentException::class.java) { tree.validateEdit(null, 0, " People ") }
        assertEquals("People", tree.validateEdit(1, 0, " People "))
    }
}
