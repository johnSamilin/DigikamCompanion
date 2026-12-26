package ru.example.ninexfifteen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.util.Size
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

class ZoomImageView(context: Context) : ImageView(context) {
    private var photoSize: Size? = null
    private var faces: List<FaceMark> = emptyList()
    private var faceNames = emptyMap<Long, String>()
    private var draft: FaceRegion? = null
    private var onFaceTap: ((FaceRegion, FaceMark?, () -> Unit) -> Unit)? = null
    private var multiTouch = false
    private val imageBounds = RectF()
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tapDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent) = true

        override fun onSingleTapUp(event: MotionEvent): Boolean {
            if (multiTouch) return false
            return selectFaceAt(event.x, event.y)
        }
    })
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(scaleGestureDetector: ScaleGestureDetector): Boolean {
            scale = (scale * scaleGestureDetector.scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE)
            applyTransform()
            parent.requestDisallowInterceptTouchEvent(true)
            return true
        }
    })
    private var scale = MIN_SCALE
    private var lastX = 0f
    private var lastY = 0f

    fun showPhoto(file: File): Boolean {
        resetZoom()
        photoSize = null
        setImageDrawable(null)
        if (!file.isFile) return false
        return try {
            if (Build.VERSION.SDK_INT >= 28) {
                showDecodedPhoto(file)
            } else {
                showLegacyPhoto(file)
            }
            drawable != null
        } catch (_: IOException) {
            false
        }
    }

    @RequiresApi(28)
    private fun showDecodedPhoto(file: File) {
        setImageDrawable(ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, info, _ ->
            // This is the source size after EXIF orientation, before drawing or zooming.
            photoSize = info.size
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        })
    }

    private fun showLegacyPhoto(file: File) {
        val bitmap = BitmapFactory.decodeFile(file.path) ?: return
        val exif = runCatching { ExifInterface(file.path) }.getOrNull()
        val matrix = Matrix().apply {
            if (exif?.isFlipped == true) setScale(-1f, 1f)
            postRotate(exif?.rotationDegrees?.toFloat() ?: 0f)
        }
        val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        photoSize = Size(oriented.width, oriented.height)
        setImageBitmap(oriented)
    }

    internal fun showFaces(selection: DigikamLibrary.FaceSelection?, onTap: ((FaceRegion, FaceMark?, () -> Unit) -> Unit)?) {
        faces = selection?.marks.orEmpty()
        faceNames = selection?.tags.orEmpty().associate { it.id to it.name }
        draft = null
        onFaceTap = onTap
        invalidate()
    }

    private fun mapImageBounds(): Boolean {
        val image = drawable ?: return false
        imageBounds.set(0f, 0f, image.intrinsicWidth.toFloat(), image.intrinsicHeight.toFloat())
        imageMatrix.mapRect(imageBounds)
        imageBounds.offset(paddingLeft.toFloat(), paddingTop.toFloat())
        return !imageBounds.isEmpty
    }

    private fun selectFaceAt(viewX: Float, viewY: Float): Boolean {
        val action = onFaceTap ?: return false
        val size = photoSize ?: return false
        if (!mapImageBounds() || !imageBounds.contains(viewX, viewY)) return false

        val photoX = (viewX - imageBounds.left) * size.width / imageBounds.width()
        val photoY = (viewY - imageBounds.top) * size.height / imageBounds.height()
        val mark = faces.filter { it.region.contains(photoX, photoY) }
            .minWithOrNull(compareBy({ it.region.width.toLong() * it.region.height }, { !it.confirmed }))
        val frameSize = (72 * resources.displayMetrics.density * size.width / (imageBounds.width() * scale)).roundToInt()
        val region = mark?.region ?: FaceRegion.around(photoX, photoY, frameSize, size.width, size.height)
        draft = region.takeIf { mark == null }
        invalidate()
        performClick()
        action(region, mark) {
            draft = null
            invalidate()
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = photoSize ?: return
        if (onFaceTap == null || !mapImageBounds()) return
        canvas.save()
        canvas.clipRect(imageBounds)
        faces.forEach { mark -> drawFrame(canvas, size, mark.region, faceNames[mark.tagId], mark.confirmed) }
        draft?.let { drawFrame(canvas, size, it, null, false) }
        canvas.restore()
    }

    private fun drawFrame(canvas: Canvas, size: Size, region: FaceRegion, name: String?, confirmed: Boolean) {
        val ratioX = imageBounds.width() / size.width
        val ratioY = imageBounds.height() / size.height
        val left = imageBounds.left + region.x * ratioX
        val top = imageBounds.top + region.y * ratioY
        val right = left + region.width * ratioX
        val bottom = top + region.height * ratioY
        val unit = resources.displayMetrics.density / scale
        framePaint.color = if (confirmed) Color.WHITE else Color.YELLOW
        framePaint.style = Paint.Style.STROKE
        framePaint.strokeWidth = 2 * unit
        canvas.drawRect(left, top, right, bottom, framePaint)
        if (name != null) {
            labelPaint.textSize = 13 * unit
            val labelHeight = 19 * unit
            val labelLeft = left.coerceAtLeast(imageBounds.left)
            val labelTop = (bottom - labelHeight).coerceIn(imageBounds.top, (imageBounds.bottom - labelHeight).coerceAtLeast(imageBounds.top))
            labelPaint.color = 0xcc000000.toInt()
            canvas.drawRect(labelLeft, labelTop, labelLeft + labelPaint.measureText(name) + 8 * unit, labelTop + labelHeight, labelPaint)
            labelPaint.color = Color.WHITE
            canvas.drawText(name, labelLeft + 4 * unit, labelTop + 14 * unit, labelPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) multiTouch = false
        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) multiTouch = true
        if (onFaceTap != null) tapDetector.onTouchEvent(event)
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastX = event.x
                lastY = event.y
            }

            MotionEvent.ACTION_MOVE -> if (!scaleDetector.isInProgress && scale > MIN_SCALE) {
                translationX += event.x - lastX
                translationY += event.y - lastY
                applyTransform()
                parent.requestDisallowInterceptTouchEvent(true)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (scale == MIN_SCALE) parent.requestDisallowInterceptTouchEvent(false)
            }
        }
        lastX = event.x
        lastY = event.y
        return true
    }

    fun resetZoom() {
        scale = MIN_SCALE
        translationX = 0f
        translationY = 0f
        applyTransform()
    }

    private fun applyTransform() {
        scaleX = scale
        scaleY = scale
        val maxX = width * (scale - 1f) / 2f
        val maxY = height * (scale - 1f) / 2f
        translationX = translationX.coerceIn(-maxX, maxX)
        translationY = translationY.coerceIn(-maxY, maxY)
    }

    private companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 5f
    }
}
