package ru.example.ninexfifteen

import kotlin.math.roundToInt

// digiKam stores face regions in pixels of the full-size, oriented image.
internal data class FaceRegion(val x: Int, val y: Int, val width: Int, val height: Int) {
    fun toXml(): String = """<rect x="$x" y="$y" width="$width" height="$height"/>"""

    fun contains(photoX: Float, photoY: Float): Boolean =
        photoX >= x && photoY >= y && photoX < x.toLong() + width && photoY < y.toLong() + height

    companion object {
        private val rect = Regex("""\s*<rect\s+([^>]+?)(?:/\s*>|>\s*</rect\s*>)\s*""")
        private val attribute = Regex("""\b(x|y|width|height)\s*=\s*["'](-?\d+)["']""")

        fun parse(value: String): FaceRegion? {
            val attributes = rect.matchEntire(value)?.groupValues?.get(1) ?: return null
            val values = attribute.findAll(attributes).associate { it.groupValues[1] to it.groupValues[2].toIntOrNull() }
            val x = values["x"] ?: return null
            val y = values["y"] ?: return null
            val width = values["width"]?.takeIf { it > 0 } ?: return null
            val height = values["height"]?.takeIf { it > 0 } ?: return null
            return FaceRegion(x, y, width, height)
        }

        fun around(x: Float, y: Float, size: Int, photoWidth: Int, photoHeight: Int): FaceRegion {
            val side = size.coerceIn(1, minOf(photoWidth, photoHeight))
            val left = (x - side / 2f).roundToInt().coerceIn(0, photoWidth - side)
            val top = (y - side / 2f).roundToInt().coerceIn(0, photoHeight - side)
            return FaceRegion(left, top, side, side)
        }
    }
}
