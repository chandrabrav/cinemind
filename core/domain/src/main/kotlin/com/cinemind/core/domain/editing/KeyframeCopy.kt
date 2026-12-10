package com.cinemind.core.domain.editing

import com.cinemind.core.domain.model.Clip
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Motion keyframes or a speed ramp copied from one clip, stored as fractions (0..1) of that clip's
 * footage, so pasting onto a longer or shorter clip stretches the move to fit it.
 */
data class CopiedKeys(
    val motion: List<Pair<Float, MotionKey>> = emptyList(),
    val speed: List<Pair<Float, SpeedPoint>> = emptyList(),
) {
    val hasMotion get() = motion.size >= 2
    val hasSpeed get() = speed.size >= 2
}

/** Copy / paste of keyframes and ramps between clips, and moving between keyframes. Pure; unit-tested. */
object KeyframeCopy {

    private fun length(clip: Clip) = (clip.sourceOutUs - clip.sourceInUs).coerceAtLeast(1)

    private fun fraction(clip: Clip, sourceUs: Long) = ((sourceUs - clip.sourceInUs).toFloat() / length(clip)).coerceIn(0f, 1f)

    private fun at(clip: Clip, f: Float) = clip.sourceInUs + (length(clip) * f.toDouble()).roundToLong()

    fun copyMotion(clip: Clip, keys: List<MotionKey>): List<Pair<Float, MotionKey>> =
        keys.sortedBy { it.sourceUs }.map { fraction(clip, it.sourceUs) to it }

    fun pasteMotion(clip: Clip, copied: List<Pair<Float, MotionKey>>): List<MotionKey> =
        copied.map { (f, k) -> k.copy(sourceUs = at(clip, f)) }.distinctBy { it.sourceUs }.sortedBy { it.sourceUs }

    fun copySpeed(clip: Clip, points: List<SpeedPoint>): List<Pair<Float, SpeedPoint>> =
        points.sortedBy { it.sourceUs }.map { fraction(clip, it.sourceUs) to it }

    fun pasteSpeed(clip: Clip, copied: List<Pair<Float, SpeedPoint>>): List<SpeedPoint> =
        copied.map { (f, p) -> p.copy(sourceUs = at(clip, f)) }.distinctBy { it.sourceUs }.sortedBy { it.sourceUs }

    /**
     * The next keyframe time after [atUs] ([forward]) or the one before it, ignoring a key within
     * [snapUs] of [atUs] (the one you are standing on). null when there is none that way.
     */
    fun neighbour(times: List<Long>, atUs: Long, forward: Boolean, snapUs: Long = 100_000): Long? =
        if (forward) times.filter { it > atUs + snapUs }.minOrNull()
        else times.filter { it < atUs - snapUs }.maxOrNull()

    /** [framing] with the easing of the key within [snapUs] of [sourceUs] changed (the move from it to the next key). */
    fun setEaseNear(framing: ClipFraming, sourceUs: Long, ease: SpeedEase, snapUs: Long = 100_000): ClipFraming {
        val i = framing.keys.indexOfFirst { abs(it.sourceUs - sourceUs) <= snapUs }
        if (i < 0) return framing
        return framing.copy(keys = framing.keys.toMutableList().also { it[i] = it[i].copy(ease = ease) })
    }

    fun keyNear(framing: ClipFraming, sourceUs: Long, snapUs: Long = 100_000): MotionKey? =
        framing.keys.firstOrNull { abs(it.sourceUs - sourceUs) <= snapUs }
}
