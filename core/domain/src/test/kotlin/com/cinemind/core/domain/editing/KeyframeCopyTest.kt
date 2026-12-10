package com.cinemind.core.domain.editing

import com.cinemind.core.domain.model.Clip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyframeCopyTest {

    private fun clip(inUs: Long, outUs: Long) =
        Clip(id = "c$inUs", trackId = "t", assetId = "a", timelineInUs = 0, timelineOutUs = 0, sourceInUs = inUs, sourceOutUs = outUs)

    @Test
    fun motionStretchesToTheNewClip() {
        val from = clip(1_000_000, 3_000_000)
        val keys = listOf(MotionKey(1_000_000, scale = 1f), MotionKey(2_000_000, scale = 1.5f, ease = SpeedEase.LINEAR), MotionKey(3_000_000, scale = 1.2f))
        val to = clip(0, 8_000_000)
        val pasted = KeyframeCopy.pasteMotion(to, KeyframeCopy.copyMotion(from, keys))
        assertEquals(listOf(0L, 4_000_000L, 8_000_000L), pasted.map { it.sourceUs })
        assertEquals(1.5f, pasted[1].scale, 0f)
        assertEquals(SpeedEase.LINEAR, pasted[1].ease)
    }

    @Test
    fun speedRampStretchesToTheNewClip() {
        val from = clip(0, 2_000_000)
        val pts = SpeedRampPreset.HERO.pointsFor(from)
        val to = clip(5_000_000, 9_000_000)
        val pasted = KeyframeCopy.pasteSpeed(to, KeyframeCopy.copySpeed(from, pts))
        assertEquals(pts.size, pasted.size)
        assertEquals(5_000_000L, pasted.first().sourceUs)
        assertEquals(9_000_000L, pasted.last().sourceUs)
        assertEquals(pts.map { it.speed }, pasted.map { it.speed })
    }

    @Test
    fun neighbourSkipsTheKeyYouAreOn() {
        val times = listOf(0L, 1_000_000L, 2_000_000L)
        assertEquals(2_000_000L, KeyframeCopy.neighbour(times, 1_000_000L, forward = true))
        assertEquals(0L, KeyframeCopy.neighbour(times, 1_050_000L, forward = false))
        assertNull(KeyframeCopy.neighbour(times, 2_000_000L, forward = true))
        assertEquals(1_000_000L, KeyframeCopy.neighbour(times, 1_500_000L, forward = false))
    }

    @Test
    fun easeChangesOnlyTheKeyAtThePlayhead() {
        val f = ClipFraming(keys = listOf(MotionKey(0), MotionKey(1_000_000)))
        val next = KeyframeCopy.setEaseNear(f, 1_040_000, SpeedEase.EASE_OUT)
        assertEquals(SpeedEase.EASE_IN_OUT, next.keys[0].ease)
        assertEquals(SpeedEase.EASE_OUT, next.keys[1].ease)
        assertEquals(f, KeyframeCopy.setEaseNear(f, 500_000, SpeedEase.LINEAR))
    }

    @Test
    fun newRampPresetsStayInRange() {
        val c = clip(0, 3_000_000)
        listOf(SpeedRampPreset.BULLET, SpeedRampPreset.FLASH_IN, SpeedRampPreset.FLASH_OUT, SpeedRampPreset.JUMP).forEach { p ->
            val pts = p.pointsFor(c)
            assertTrue(p.name, pts.all { it.speed in SpeedMath.MIN_SPEED..SpeedMath.MAX_SPEED })
            assertTrue(p.name, SpeedMath.timelineDurationUs(c.copy(speedCurve = SpeedMath.encode(pts))) > 0)
        }
    }
}
