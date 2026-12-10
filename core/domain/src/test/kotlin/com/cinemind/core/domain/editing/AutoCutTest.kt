package com.cinemind.core.domain.editing

import com.cinemind.core.domain.model.MediaAsset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCutTest {

    // 120 BPM: a beat every 0.5 s, first beat at 1.2 s (an intro before it).
    private val beats = (0 until 80).map { 1_200_000L + it * 500_000L }

    @Test
    fun cutsLandOnBeatsCountedFromTheFirstBeat() {
        val cuts = AutoCut.cutTimes(beats, 120f, CutPace.NORMAL, songUs = 60_000_000)
        assertEquals(0L, cuts.first())
        assertTrue(cuts.zipWithNext().all { (a, b) -> b - a == 1_000_000L }) // two beats
        assertTrue(cuts.all { (it + 1_200_000L) in beats })
    }

    @Test
    fun fastSongsNeverFlicker() {
        // 200 BPM: one beat is 0.3 s, shorter than the minimum, so a shot takes two.
        assertEquals(2, AutoCut.beatsPerShot(CutPace.FAST, 200f))
        assertEquals(1, AutoCut.beatsPerShot(CutPace.FAST, 120f))
    }

    @Test
    fun buildUpGetsFaster() {
        assertEquals(4, AutoCut.beatsPerShot(CutPace.BUILD, 120f, 0.1f))
        assertEquals(1, AutoCut.beatsPerShot(CutPace.BUILD, 120f, 0.9f))
    }

    @Test
    fun videosGiveDifferentMomentsInPickedOrder() {
        val cuts = AutoCut.cutTimes(beats, 120f, CutPace.NORMAL, songUs = 9_200_000) // 8 s → 8 shots
        val plan = AutoCut.plan(listOf(CutSource(10_000_000, true), CutSource(6_000_000, true)), cuts, 1_200_000)
        assertEquals(8, plan.shots.size)
        assertEquals(listOf(0, 1, 0, 1, 0, 1, 0, 1), plan.shots.map { it.sourceIndex })
        // Each video's shots don't overlap and move forward through it.
        for (src in 0..1) {
            val mine = plan.shots.filter { it.sourceIndex == src }
            assertTrue(mine.zipWithNext().all { (a, b) -> b.sourceInUs >= a.sourceOutUs })
        }
        assertEquals(1_200_000L, plan.musicStartUs)
        assertEquals(8_000_000L, plan.lengthUs)
    }

    @Test
    fun shortVideosAreSkippedAndPhotosFillGaps() {
        val cuts = listOf(0L, 1_000_000L, 2_000_000L, 3_000_000L)
        val plan = AutoCut.plan(listOf(CutSource(400_000, true), CutSource(0, false)), cuts, 0)
        assertEquals(3, plan.shots.size)
        assertTrue(plan.shots.all { it.sourceIndex == 1 })
    }

    @Test
    fun stopsWhenVideosRunOut() {
        val cuts = (0..20).map { it * 1_000_000L }
        val plan = AutoCut.plan(listOf(CutSource(3_000_000, true)), cuts, 0)
        assertEquals(3, plan.shots.size)
    }

    @Test
    fun timelineFollowsThePlan() {
        val a = MediaAsset(uri = "a", mimeType = "video/mp4", width = 1080, height = 1920, durationUs = 10_000_000, displayName = "a", sizeBytes = 1)
        val plan = CutPlan(listOf(CutShot(0, 2_000_000, 3_000_000), CutShot(0, 5_000_000, 5_500_000)), 0)
        val t = AutoCut.timeline("x", listOf(a), plan)
        assertEquals(listOf(0L to 1_000_000L, 1_000_000L to 1_500_000L), t.clips.map { it.timelineInUs to it.timelineOutUs })
        assertEquals(1_500_000L, t.project.durationUs)
        assertEquals(2_000_000L, t.clips.first().sourceInUs)
    }
}
