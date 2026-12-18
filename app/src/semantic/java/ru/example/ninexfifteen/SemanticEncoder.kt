package ru.example.ninexfifteen

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.nio.channels.FileChannel

internal class SemanticEncoder(private val context: Context) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment().apply { setTelemetry(false) }
    private val options = OrtSession.SessionOptions()
    private val session: OrtSession
    private val tokenizer by lazy {
        val vocab = context.assets.open("semantic/vocab.json").bufferedReader().use { JSONObject(it.readText()) }
        val ids = vocab.keys().asSequence().associateWith(vocab::getInt)
        context.assets.open("semantic/merges.txt").bufferedReader().use { ClipTokenizer(ids, it.lineSequence()) }
    }

    init {
        try {
            options.setIntraOpNumThreads(2)
            options.addConfigEntry("session.intra_op.allow_spinning", "0")
            session = context.assets.openFd("semantic/model_quantized.onnx").use { asset ->
                asset.createInputStream().channel.use { channel ->
                    val model = channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
                    environment.createSession(model, options)
                }
            }
        } catch (error: Exception) {
            options.close()
            throw error
        }
    }

    fun embedText(text: String): FloatArray {
        val tokens = tokenizer.encode(text)
        val length = tokens.mask.count { it != 0L }
        return embed(FloatArray(PIXELS * 3), tokens.ids.copyOf(length), "text_embeds")
    }

    fun embedImage(file: File): FloatArray? {
        val bitmap = try {
            decodeImage(file)
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } ?: return null
        val pixels = try {
            imageTensor(bitmap)
        } finally {
            bitmap.recycle()
        }
        // The combined ONNX export requires both inputs; two tokens suffice for its unused text branch.
        return embed(pixels, longArrayOf(ClipTokenizer.START_TOKEN, ClipTokenizer.END_TOKEN), "image_embeds")
    }

    private fun embed(pixels: FloatArray, tokens: LongArray, output: String): FloatArray {
        val shape = longArrayOf(1, tokens.size.toLong())
        OnnxTensor.createTensor(environment, LongBuffer.wrap(tokens), shape).use { inputIds ->
            OnnxTensor.createTensor(environment, LongBuffer.wrap(LongArray(tokens.size) { 1L }), shape).use { mask ->
                OnnxTensor.createTensor(environment, FloatBuffer.wrap(pixels), IMAGE_SHAPE).use { image ->
                    val inputs = mapOf("input_ids" to inputIds, "attention_mask" to mask, "pixel_values" to image)
                    session.run(inputs, setOf(output)).use { result ->
                        val data = (result[0] as OnnxTensor).floatBuffer
                        check(data.remaining() == DIMENSIONS) { "Unexpected embedding size" }
                        val vector = FloatArray(DIMENSIONS).also { data.get(it) }
                        return checkNotNull(normalizeEmbedding(vector)) { "Invalid embedding" }
                    }
                }
            }
        }
    }

    override fun close() {
        try {
            session.close()
        } finally {
            options.close()
        }
    }

    private fun decodeImage(file: File): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
                decoder.setTargetSampleSize(sampleSize(info.size.width, info.size.height))
            }
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }) ?: return null
        val exif = try {
            ExifInterface(file.path)
        } catch (_: IOException) {
            return bitmap
        }
        val matrix = Matrix().apply {
            if (exif.isFlipped) setScale(-1f, 1f)
            postRotate(exif.rotationDegrees.toFloat())
        }
        if (matrix.isIdentity) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }

    private fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (minOf(width, height) / (sample * 2) >= IMAGE_SIZE || maxOf(width, height) / sample > 4096) {
            sample *= 2
        }
        return sample
    }

    private fun imageTensor(bitmap: Bitmap): FloatArray {
        val square = Bitmap.createBitmap(IMAGE_SIZE, IMAGE_SIZE, Bitmap.Config.ARGB_8888)
        val colors = IntArray(PIXELS)
        try {
            val scale = IMAGE_SIZE.toFloat() / minOf(bitmap.width, bitmap.height)
            val transform = Matrix().apply {
                setScale(scale, scale)
                postTranslate((IMAGE_SIZE - bitmap.width * scale) / 2, (IMAGE_SIZE - bitmap.height * scale) / 2)
            }
            Canvas(square).drawBitmap(bitmap, transform, Paint(Paint.FILTER_BITMAP_FLAG))
            square.getPixels(colors, 0, IMAGE_SIZE, 0, 0, IMAGE_SIZE, IMAGE_SIZE)
        } finally {
            square.recycle()
        }
        val input = FloatArray(PIXELS * 3)
        for (i in colors.indices) {
            val rgb = colors[i]
            for (channel in 0..2) {
                val value = ((rgb shr ((2 - channel) * 8)) and 255) / 255f
                input[i + channel * PIXELS] = (value - MEAN[channel]) / STD[channel]
            }
        }
        return input
    }

    companion object {
        const val DIMENSIONS = 512
        private const val IMAGE_SIZE = 224
        private const val PIXELS = IMAGE_SIZE * IMAGE_SIZE
        private val IMAGE_SHAPE = longArrayOf(1, 3, IMAGE_SIZE.toLong(), IMAGE_SIZE.toLong())
        private val MEAN = floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f)
        private val STD = floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)

        fun modelHash(context: Context): String = context.assets.open("semantic/model-hash.txt")
            .bufferedReader().use { it.readText().trim() }
    }
}
