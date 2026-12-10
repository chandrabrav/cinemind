package com.cinemind.core.domain.vision

import com.cinemind.core.domain.model.Clip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ln

class VisionTest {

    @Test
    fun decodesOneFaceAtItsPrior() {
        val stride = 32
        val n = (640 / stride) * (640 / stride)
        val cls = FloatArray(n)
        val obj = FloatArray(n)
        val bbox = FloatArray(n * 4)
        val i = 3 * 20 + 5 // row 3, col 5
        cls[i] = 0.9f; obj[i] = 0.9f
        bbox[i * 4] = 0.5f; bbox[i * 4 + 1] = 0.5f
        bbox[i * 4 + 2] = ln(2f); bbox[i * 4 + 3] = ln(2f)
        val faces = FaceDecode.decode(cls, obj, bbox, stride)
        assertEquals(1, faces.size)
        val f = faces.single()
        assertEquals(5 * 32 + 16f, f.cx, 1e-3f)
        assertEquals(3 * 32 + 16f, f.cy, 1e-3f)
        assertEquals(64f, f.width, 1e-3f)
    }

    @Test
    fun nmsKeepsTheBestOfOverlappingBoxes() {
        val a = FaceBox(0f, 0f, 100f, 100f, 0.9f)
        val b = FaceBox(5f, 5f, 105f, 105f, 0.8f)
        val c = FaceBox(300f, 300f, 400f, 400f, 0.7f)
        assertEquals(listOf(a, c), FaceDecode.nms(listOf(b, c, a)))
    }

    @Test
    fun offsetCentresTheFaceButNeverShowsAnEdge() {
        val o = AutoReframe.overscanX(16f / 9f, 9f / 16f) // ≈ 3.16
        assertEquals(0f, AutoReframe.offsetFor(0.5f, o), 1e-4f)
        assertTrue(AutoReframe.offsetFor(0.7f, o) < 0f) // face right of centre → picture moves left
        assertEquals((o - 1f) / 2f, AutoReframe.offsetFor(0f, o), 1e-4f) // clamped at the edge
        assertEquals(0f, AutoReframe.offsetFor(0.9f, 1f), 0f) // same shape: nothing to pan
    }

    @Test
    fun smoothingFillsGapsAndDropsOneOffs() {
        val s = AutoReframe.smooth(listOf(null, 0.5f, 0.5f, 0.95f, 0.5f, null, 0.5f))
        assertEquals(7, s.size)
        s.forEach { assertEquals(0.5f, it, 0.08f) }
    }

    @Test
    fun keysFollowAMovingFaceWithFewKeyframes() {
        val clip = Clip(id = "c", trackId = "t", assetId = "a", timelineInUs = 0, timelineOutUs = 4_000_000, sourceInUs = 0, sourceOutUs = 4_000_000)
        val samples = (0..8).map { FaceSample(it * 500_000L, if (it < 4) 0.3f else 0.7f, 0.5f) }
        val keys = AutoReframe.keys(clip, samples, 16f / 9f, 9f / 16f)
        assertTrue(keys.size in 2..5)
        assertEquals(0L, keys.first().sourceUs)
        assertEquals(4_000_000L, keys.last().sourceUs)
        assertTrue(keys.first().x > 0f) // face on the left: picture moved right
        assertTrue(keys.last().x < 0f)
    }

    @Test
    fun tilesCoverThePictureExactlyOnce() {
        val tiles = Tiles.plan(300, 130)
        val covered = Array(130) { BooleanArray(300) }
        tiles.forEach { t -> for (y in t.y until t.y + t.h) for (x in t.x until t.x + t.w) { assertTrue(!covered[y][x]); covered[y][x] = true } }
        assertTrue(covered.all { row -> row.all { it } })
        assertTrue(tiles.all { it.inX == it.x - 8 && it.inY == it.y - 8 })
    }

    @Test
    fun depthIsScaledToZeroOne() {
        val d = DepthMath.normalize(FloatArray(200) { it.toFloat() })
        assertEquals(0f, d.first(), 1e-3f)
        assertEquals(1f, d.last(), 1e-3f)
        assertTrue(DepthMath.normalize(FloatArray(10) { 3f }).all { it == 0.5f })
    }
}
