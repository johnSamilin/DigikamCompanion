package ru.example.ninexfifteen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceRegionTest {
    @Test fun readsAndWritesDigikamPixelRectangles() {
        val region = FaceRegion.parse("""<rect width="300" y="1200" x="540" height="250"/>""")

        assertEquals(FaceRegion(540, 1200, 300, 250), region)
        assertEquals("""<rect x="540" y="1200" width="300" height="250"/>""", region?.toXml())
        assertNull(FaceRegion.parse("""<rect x="540" y="1200" width="0" height="250"/>"""))
    }

    @Test fun framesCenteredOnATapStayInsideThePhotoAtAnEdge() {
        val region = FaceRegion.around(x = 12f, y = 799f, size = 100, photoWidth = 1200, photoHeight = 800)

        assertEquals(FaceRegion(0, 700, 100, 100), region)
        assertTrue(region.contains(12f, 799f))
        assertFalse(region.contains(12f, 699f))
    }
}
