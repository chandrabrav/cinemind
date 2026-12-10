package com.cinemind.core.domain.vision

import com.cinemind.core.domain.editing.ClipFraming
import com.cinemind.core.domain.editing.MotionKey
import com.cinemind.core.domain.editing.SpeedEase
import com.cinemind.core.domain.model.Clip
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** A face in a picture: box in pixels of the model's input, [score] 0..1. */
data class FaceBox(val left: Float, val top: Float, val right: Float, val bottom: Float, val score: Float) {
    val cx get() = (left + right) / 2f
    val cy get() = (top + bottom) / 2f
    val width get() = right - left
    val height get() = bottom - top
    val area get() = max(0f, width) * max(0f, height)
}

/**
 * Turns YuNet's raw outputs into faces (litert-community/YuNet-Face-LiteRT): anchor-free priors at
 * (col·s, row·s), score = cls·obj, box centre = bbox·s + prior, size = exp(wh)·s, then greedy NMS.
 * Pure; unit-tested.
 */
object FaceDecode {

    const val INPUT = 640
    val STRIDES = intArrayOf(8, 16, 32)

    /** Faces of one stride. [cls]/[obj] have N values, [bbox] 4·N; N = (INPUT / stride)². */
    fun decode(cls: FloatArray, obj: FloatArray, bbox: FloatArray, stride: Int, threshold: Float = 0.6f): List<FaceBox> {
        val fw = INPUT / stride
        val out = ArrayList<FaceBox>()
        for (i in cls.indices) {
            val score = cls[i] * obj.getOrElse(i) { 0f }
            if (score <= threshold) continue
            val px = (i % fw) * stride.toFloat()
            val py = (i / fw) * stride.toFloat()
            val cx = bbox[i * 4] * stride + px
            val cy = bbox[i * 4 + 1] * stride + py
            val w = exp(bbox[i * 4 + 2]) * stride
            val h = exp(bbox[i * 4 + 3]) * stride
            out += FaceBox(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, score)
        }
        return out
    }

    fun iou(a: FaceBox, b: FaceBox): Float {
        val ix = max(0f, min(a.right, b.right) - max(a.left, b.left))
        val iy = max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
        val u = a.area + b.area - ix * iy
        return if (u > 0f) ix * iy / u else 0f
    }

    fun nms(faces: List<FaceBox>, iouLimit: Float = 0.45f): List<FaceBox> {
        val kept = ArrayList<FaceBox>()
        for (f in faces.sortedByDescending { it.score }) if (kept.all { iou(it, f) < iouLimit }) kept += f
        return kept
    }
}

/** Where the main face is at one moment: centre as a fraction (0..1) of the source picture, or null if none. */
data class FaceSample(val sourceUs: Long, val cx: Float?, val cy: Float?, val size: Float = 0f)

/**
 * Auto reframe: a wide video shown filling a tall frame, panned so the main face stays in view.
 * Face positions are smoothed (no jitter), held when the face is briefly lost, and turned into a
 * few eased keyframes, only where the framing really moves. Pure; unit-tested.
 */
object AutoReframe {

    /** Keyframes at least this far apart, so the camera glides instead of twitching. */
    const val MIN_GAP_US = 800_000L

    /** How much wider the filled picture is than the frame (1 = same shape, nothing to pan). */
    fun overscanX(srcAspect: Float, frameAspect: Float): Float = max(1f, srcAspect / frameAspect)
    fun overscanY(srcAspect: Float, frameAspect: Float): Float = max(1f, frameAspect / srcAspect)

    /** Offset (in frame widths) that puts source position [cx] (0..1) in the middle, kept inside the picture. */
    fun offsetFor(cx: Float, overscan: Float): Float {
        val limit = (overscan - 1f) / 2f
        return ((0.5f - cx) * overscan).coerceIn(-limit, limit)
    }

    /** Fills gaps (no face) with the last seen position (or the next one at the start), then smooths. */
    fun smooth(values: List<Float?>, window: Int = 2): List<Float> {
        if (values.isEmpty()) return emptyList()
        val first = values.firstOrNull { it != null } ?: return values.map { 0.5f }
        var last = first
        val filled = values.map { v -> (v ?: last).also { last = it } }
        // Median of a small window removes single wrong detections; then a moving average calms it.
        val med = filled.indices.map { i ->
            filled.subList(max(0, i - window), min(filled.size, i + window + 1)).sorted().let { it[it.size / 2] }
        }
        return med.indices.map { i -> med.subList(max(0, i - window), min(med.size, i + window + 1)).average().toFloat() }
    }

    /**
     * Keyframes for [clip] from face [samples] (in source time order). [minMove] is the smallest
     * pan (in frame widths) worth a keyframe; the result always has a key at the start and the end.
     */
    fun keys(
        clip: Clip,
        samples: List<FaceSample>,
        srcAspect: Float,
        frameAspect: Float,
        minMove: Float = 0.06f,
    ): List<MotionKey> {
        if (samples.isEmpty()) return emptyList()
        val ox = overscanX(srcAspect, frameAspect)
        val oy = overscanY(srcAspect, frameAspect)
        val xs = smooth(samples.map { it.cx })
        val ys = smooth(samples.map { it.cy })
        val pts = samples.indices.map { i -> Triple(samples[i].sourceUs.coerceIn(clip.sourceInUs, clip.sourceOutUs), offsetFor(xs[i], ox), offsetFor(ys[i], oy)) }
        val keys = ArrayList<MotionKey>()
        fun add(t: Long, x: Float, y: Float) = keys.add(MotionKey(t, x = x, y = y, scale = 1f, ease = SpeedEase.EASE_IN_OUT))
        add(clip.sourceInUs, pts.first().second, pts.first().third)
        var lastX = pts.first().second
        var lastY = pts.first().third
        for (p in pts.drop(1)) {
            if (abs(p.second - lastX) >= minMove || abs(p.third - lastY) >= minMove) {
                if (p.first - keys.last().sourceUs >= MIN_GAP_US) {
                    add(p.first, p.second, p.third)
                    lastX = p.second; lastY = p.third
                }
            }
        }
        if (keys.last().sourceUs < clip.sourceOutUs) add(clip.sourceOutUs, lastX, lastY)
        return keys.distinctBy { it.sourceUs }
    }

    /** [framing] filled and moving with the face. */
    fun apply(framing: ClipFraming, keys: List<MotionKey>): ClipFraming = framing.copy(fill = true, keys = keys)
}

/** Splits a picture into overlapping tiles for a fixed-size model (the upscaler takes 128×128). */
object Tiles {

    data class Tile(val x: Int, val y: Int, val inX: Int, val inY: Int, val w: Int, val h: Int)

    /**
     * Tiles of [size] covering a [width]×[height] picture with [pad] pixels of overlap on each side.
     * [x]/[y] is where the tile's useful middle starts, [inX]/[inY] where the model's input
     * window starts (may be outside the picture: edges are repeated), [w]/[h] the useful size.
     */
    fun plan(width: Int, height: Int, size: Int = 128, pad: Int = 8): List<Tile> {
        val step = size - 2 * pad
        val out = ArrayList<Tile>()
        var y = 0
        while (y < height) {
            var x = 0
            val h = min(step, height - y)
            while (x < width) {
                val w = min(step, width - x)
                out += Tile(x, y, x - pad, y - pad, w, h)
                x += step
            }
            y += step
        }
        return out
    }
}

object DepthMath {

    /** Scales a relative depth map to 0..1 (near = 1), ignoring the extreme 1 % at each end. */
    fun normalize(values: FloatArray): FloatArray {
        if (values.isEmpty()) return values
        val sorted = values.copyOf().also { it.sort() }
        val lo = sorted[(sorted.size * 0.01f).toInt().coerceIn(0, sorted.lastIndex)]
        val hi = sorted[(sorted.size * 0.99f).toInt().coerceIn(0, sorted.lastIndex)]
        val range = (hi - lo).takeIf { it > 1e-6f } ?: return FloatArray(values.size) { 0.5f }
        return FloatArray(values.size) { ((values[it] - lo) / range).coerceIn(0f, 1f) }
    }
}
