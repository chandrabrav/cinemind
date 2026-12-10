package com.cinemind.feature.editor.timeline.ai

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.cinemind.core.domain.vision.DepthMath
import com.cinemind.core.domain.vision.FaceBox
import com.cinemind.core.domain.vision.FaceDecode
import com.cinemind.core.domain.vision.Tiles
import kotlinx.coroutines.ensureActive
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.roundToInt

private fun floats(n: Int): ByteBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())

/**
 * YuNet face detector (litert-community/YuNet-Face-LiteRT, BSD-3): 640×640 BGR 0–255 NCHW in,
 * 12 outputs (cls / obj / bbox / kps for strides 8, 16, 32). Outputs are told apart by shape, so
 * their order in the file doesn't matter (cls and obj are multiplied, so swapping them is harmless).
 */
class FaceFinder(model: File) : Closeable {

    private val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(4))
    private val input = floats(3 * FaceDecode.INPUT * FaceDecode.INPUT)
    private val outShapes = (0 until interpreter.outputTensorCount).map { interpreter.getOutputTensor(it).shape() }
    private val outBufs = outShapes.map { s -> floats(s.fold(1, Int::times)) }
    private val canvasBmp = Bitmap.createBitmap(FaceDecode.INPUT, FaceDecode.INPUT, Bitmap.Config.ARGB_8888)
    private val pixels = IntArray(FaceDecode.INPUT * FaceDecode.INPUT)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    /** Faces in [frame], as fractions (0..1) of the frame, best first. */
    fun find(frame: Bitmap): List<FaceBox> {
        val size = FaceDecode.INPUT
        // Letterbox: scale the longer side to 640, top-left aligned, black elsewhere.
        val scale = size.toFloat() / max(frame.width, frame.height)
        val canvas = Canvas(canvasBmp)
        canvas.drawColor(Color.BLACK)
        canvas.save()
        canvas.scale(scale, scale)
        canvas.drawBitmap(frame, 0f, 0f, paint)
        canvas.restore()
        canvasBmp.getPixels(pixels, 0, size, 0, 0, size, size)
        input.rewind()
        val plane = size * size
        val fb = input.asFloatBuffer()
        for (i in 0 until plane) {
            val p = pixels[i]
            fb.put(i, (p and 0xFF).toFloat())                   // B
            fb.put(plane + i, ((p shr 8) and 0xFF).toFloat())   // G
            fb.put(2 * plane + i, ((p shr 16) and 0xFF).toFloat()) // R
        }
        val outputs = HashMap<Int, Any>()
        outBufs.forEachIndexed { i, b -> b.rewind(); outputs[i] = b }
        interpreter.runForMultipleInputsOutputs(arrayOf(input.rewind()), outputs)

        val faces = ArrayList<FaceBox>()
        for (stride in FaceDecode.STRIDES) {
            val n = (size / stride) * (size / stride)
            val ones = outShapes.indices.filter { outShapes[it].last() == 1 && count(outShapes[it]) == n }
            val box = outShapes.indices.firstOrNull { outShapes[it].last() == 4 && count(outShapes[it]) == n * 4 } ?: continue
            if (ones.size < 2) continue
            faces += FaceDecode.decode(read(ones[0]), read(ones[1]), read(box), stride)
        }
        val w = frame.width * scale
        val h = frame.height * scale
        return FaceDecode.nms(faces).map { f -> FaceBox(f.left / w, f.top / h, f.right / w, f.bottom / h, f.score) }
    }

    private fun count(shape: IntArray) = shape.fold(1, Int::times)

    private fun read(index: Int): FloatArray {
        val fb: FloatBuffer = outBufs[index].rewind().let { (it as ByteBuffer).asFloatBuffer() }
        return FloatArray(fb.remaining()).also { fb.get(it) }
    }

    override fun close() {
        interpreter.close()
        canvasBmp.recycle()
    }
}

/**
 * Real-ESRGAN general x4v3 (litert-community/real-esrgan-x4v3-litert, BSD-3): 128×128 RGB 0–1
 * NHWC in, 512×512 RGB 0–1 NCHW out. Big pictures are done in overlapping tiles.
 */
class PhotoUpscaler(model: File) : Closeable {

    private val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(4))
    private val input = floats(TILE * TILE * 3)
    private val output = floats(3 * OUT * OUT)
    private val tilePixels = IntArray(TILE * TILE)

    /** [src] four times larger. [onProgress] gets 0..1. */
    suspend fun upscale(src: Bitmap, onProgress: (Float) -> Unit = {}): Bitmap {
        val w = src.width
        val h = src.height
        val all = IntArray(w * h).also { src.getPixels(it, 0, w, 0, 0, w, h) }
        val out = Bitmap.createBitmap(w * 4, h * 4, Bitmap.Config.ARGB_8888)
        val plan = Tiles.plan(w, h, TILE, PAD)
        val row = IntArray(OUT)
        plan.forEachIndexed { n, t ->
            coroutineContext.ensureActive()
            // Input window with the picture's edges repeated where it reaches outside.
            for (y in 0 until TILE) {
                val sy = (t.inY + y).coerceIn(0, h - 1)
                for (x in 0 until TILE) {
                    val sx = (t.inX + x).coerceIn(0, w - 1)
                    tilePixels[y * TILE + x] = all[sy * w + sx]
                }
            }
            val fb = input.rewind().let { (it as ByteBuffer).asFloatBuffer() }
            for (i in 0 until TILE * TILE) {
                val p = tilePixels[i]
                fb.put(((p shr 16) and 0xFF) / 255f)
                fb.put(((p shr 8) and 0xFF) / 255f)
                fb.put((p and 0xFF) / 255f)
            }
            output.rewind()
            interpreter.run(input.rewind(), output)
            val ob = output.rewind().let { (it as ByteBuffer).asFloatBuffer() }
            val plane = OUT * OUT
            // Copy the useful middle of the tile (skipping the overlap) into place.
            val ox = (t.x - t.inX) * 4
            val oy = (t.y - t.inY) * 4
            for (y in 0 until t.h * 4) {
                val srcRow = (oy + y) * OUT
                for (x in 0 until t.w * 4) {
                    val i = srcRow + ox + x
                    val r = (ob.get(i).coerceIn(0f, 1f) * 255f).roundToInt()
                    val g = (ob.get(plane + i).coerceIn(0f, 1f) * 255f).roundToInt()
                    val b = (ob.get(2 * plane + i).coerceIn(0f, 1f) * 255f).roundToInt()
                    row[x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                }
                out.setPixels(row, 0, OUT, t.x * 4, t.y * 4 + y, t.w * 4, 1)
            }
            onProgress((n + 1f) / plan.size)
        }
        return out
    }

    override fun close() = interpreter.close()

    companion object {
        const val TILE = 128
        const val OUT = 512
        const val PAD = 8
    }
}

/**
 * MiDaS small (litert-community/MiDaS-small, MIT): 256×256 RGB NHWC, ImageNet-normalised, in;
 * relative inverse depth out (near = bright). Returns a 256×256 grey picture (near = white).
 */
class DepthMaker(model: File) : Closeable {

    private val interpreter = Interpreter(model, Interpreter.Options().setNumThreads(4))
    private val input = floats(SIZE * SIZE * 3)
    private val output = floats(SIZE * SIZE)

    fun depth(src: Bitmap): Bitmap {
        val scaled = Bitmap.createScaledBitmap(src, SIZE, SIZE, true)
        val px = IntArray(SIZE * SIZE).also { scaled.getPixels(it, 0, SIZE, 0, 0, SIZE, SIZE) }
        if (scaled !== src) scaled.recycle()
        val fb = input.rewind().let { (it as ByteBuffer).asFloatBuffer() }
        for (p in px) {
            fb.put((((p shr 16) and 0xFF) / 255f - 0.485f) / 0.229f)
            fb.put((((p shr 8) and 0xFF) / 255f - 0.456f) / 0.224f)
            fb.put(((p and 0xFF) / 255f - 0.406f) / 0.225f)
        }
        output.rewind()
        interpreter.run(input.rewind(), output)
        val raw = FloatArray(SIZE * SIZE).also { output.rewind().let { b -> (b as ByteBuffer).asFloatBuffer().get(it) } }
        val d = DepthMath.normalize(raw)
        val grey = IntArray(SIZE * SIZE) { i -> val v = (d[i] * 255f).roundToInt(); (0xFF shl 24) or (v shl 16) or (v shl 8) or v }
        return Bitmap.createBitmap(grey, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }

    override fun close() = interpreter.close()

    companion object {
        const val SIZE = 256
    }
}
