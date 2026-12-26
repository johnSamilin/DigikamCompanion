package ru.example.ninexfifteen

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

class DesktopUiTest {
    @Test
    fun `fractional desktop DPI scales content without doubling native scale`() {
        assertEquals(1.5f, linuxDensity(Density(1f), scaledDpi = 144f).density)
        assertEquals(2f, linuxDensity(Density(2f), scaledDpi = 192f).density)
        val density = linuxDensity(Density(1f), scaledDpi = 240f, unscaledDpi = 120f)
        assertEquals(2f, density.density)
        assertEquals(1.25f, density.fontScale)
        assertEquals(1.5f, parseXdpi("Xcursor.size:\t24\nXft.dpi:\t144.0\n")!! / 96f)
    }

    @Test
    fun `revisiting a thumbnail reuses it and the cache evicts the least recently used size`() = runBlocking {
        val cache = GalleryThumbnails(maxBytes = 128)
        val photo = Photo("catalog", 1, 1, "one.jpg", null, null, 0)
        val image = ImageBitmap(4, 4)
        val larger = ImageBitmap(4, 4)
        val other = photo.copy(id = 2)

        assertSame(image, cache.load(photo, 192) { image })
        assertSame(larger, cache.load(photo, 320) { larger })
        assertSame(image, cache.load(photo, 192) { error("visible thumbnail was decoded again") })
        cache.load(other, 192) { ImageBitmap(4, 4) }
        assertSame(image, cache.load(photo, 192) { error("recent thumbnail was evicted") })
        assertSame(image, cache.load(photo, 320) { image })
    }
}
