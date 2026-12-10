package com.cinemind.core.domain.editing

import com.cinemind.core.domain.model.Clip
import com.cinemind.core.domain.model.MediaAsset
import com.cinemind.core.domain.model.Project
import com.cinemind.core.domain.model.ProjectFactory
import com.cinemind.core.domain.model.ProjectFormat
import com.cinemind.core.domain.model.ProjectTimeline
import com.cinemind.core.domain.model.Track
import com.cinemind.core.domain.model.TrackType
import kotlin.math.min
import kotlin.math.roundToInt

/** How often AutoCut changes shot. */
enum class CutPace(val label: String, val hint: String) {
    FAST("Fast", "A new shot on every beat"),
    NORMAL("Normal", "Every two beats"),
    SLOW("Slow", "Every four beats, calmer"),
    BUILD("Build-up", "Slow first, faster towards the end"),
}

/** One shot AutoCut chose: a part of source [sourceIndex] that fills one beat gap. */
data class CutShot(val sourceIndex: Int, val sourceInUs: Long, val sourceOutUs: Long) {
    val lengthUs get() = sourceOutUs - sourceInUs
}

/** AutoCut's result: the shots in order and where in the song the video starts (the first beat). */
data class CutPlan(val shots: List<CutShot>, val musicStartUs: Long) {
    val lengthUs get() = shots.sumOf { it.lengthUs }
}

/** What AutoCut knows about one picked video or photo. */
data class CutSource(val durationUs: Long, val isVideo: Boolean)

/**
 * AutoCut: cuts the picked clips to a song so every cut lands on a beat. Shots are taken in the
 * order the clips were picked, round and round; each video gives several different moments,
 * spread through it (never the same moment twice), and photos fill a beat gap each.
 * Pure; unit-tested.
 */
object AutoCut {

    /** A shot shorter than this looks like a flicker, so fast songs get two beats per shot. */
    const val MIN_SHOT_US = 330_000L
    const val MAX_LENGTH_US = 60_000_000L

    /** Beats per shot for [pace] at [bpm], with no shot shorter than [MIN_SHOT_US]. */
    fun beatsPerShot(pace: CutPace, bpm: Float, progress: Float = 0f): Int {
        val beatUs = if (bpm > 0f) 60_000_000f / bpm else 500_000f
        val wanted = when (pace) {
            CutPace.FAST -> 1
            CutPace.NORMAL -> 2
            CutPace.SLOW -> 4
            CutPace.BUILD -> if (progress < 0.4f) 4 else if (progress < 0.75f) 2 else 1
        }
        var k = wanted
        while (k * beatUs < MIN_SHOT_US) k *= 2
        return k
    }

    /** Cut times (from the first beat, which becomes 0) for a video up to [maxLengthUs] long. */
    fun cutTimes(beatsUs: List<Long>, bpm: Float, pace: CutPace, songUs: Long, maxLengthUs: Long = MAX_LENGTH_US): List<Long> {
        val beats = beatsUs.sorted().distinct()
        if (beats.size < 2) return emptyList()
        val start = beats.first()
        val end = min(start + maxLengthUs, if (songUs > 0) songUs else beats.last())
        val usable = beats.filter { it <= end }
        val cuts = mutableListOf(0L)
        var i = 0
        while (true) {
            val progress = (usable[i] - start).toFloat() / (end - start).coerceAtLeast(1)
            val next = i + beatsPerShot(pace, bpm, progress)
            if (next >= usable.size) break
            cuts += usable[next] - start
            i = next
        }
        return cuts
    }

    /**
     * The plan for [sources] (in the order picked) cut at [cutTimes] (from [cutTimes]). Stops when
     * every beat gap is filled or the videos have no fresh moments left. Videos shorter than a gap
     * are skipped for that gap.
     */
    fun plan(sources: List<CutSource>, cutTimes: List<Long>, musicStartUs: Long): CutPlan {
        if (sources.isEmpty() || cutTimes.size < 2) return CutPlan(emptyList(), musicStartUs)
        val gaps = cutTimes.zipWithNext { a, b -> b - a }.filter { it > 0 }
        // 1. Which source fills each gap: round and round in picked order, skipping videos with
        //    too little footage left (each moment is used once).
        val left = LongArray(sources.size) { if (sources[it].isVideo) sources[it].durationUs else Long.MAX_VALUE }
        val owner = ArrayList<Int>()
        var s = 0
        for (gap in gaps) {
            var tries = 0
            while (tries < sources.size && left[s] < gap) { s = (s + 1) % sources.size; tries++ }
            if (tries == sources.size) break // every video is used up
            owner += s
            if (sources[s].isVideo) left[s] -= gap
            s = (s + 1) % sources.size
        }
        // 2. Where in each video its shots come from: in order, with the spare footage shared
        //    out evenly around them, so the moments are spread through the whole video.
        val starts = LongArray(owner.size)
        for (src in sources.indices) {
            val mine = owner.indices.filter { owner[it] == src }
            if (mine.isEmpty() || !sources[src].isVideo) continue
            val total = mine.sumOf { gaps[it] }
            val spare = (sources[src].durationUs - total).coerceAtLeast(0)
            var before = 0L
            mine.forEachIndexed { k, g ->
                starts[g] = before + (spare.toDouble() * (k + 0.5) / mine.size).roundToInt().toLong().coerceAtMost(spare)
                before += gaps[g]
            }
        }
        val shots = owner.indices.map { g -> CutShot(owner[g], starts[g], starts[g] + gaps[g]) }
        return CutPlan(shots, musicStartUs)
    }

    /** A new project laid out from [plan]; the music is added separately (it starts at [CutPlan.musicStartUs]). */
    fun timeline(name: String, assets: List<MediaAsset>, plan: CutPlan, now: Long = System.currentTimeMillis()): ProjectTimeline {
        require(plan.shots.isNotEmpty()) { "AutoCut made no shots" }
        val first = assets[plan.shots.first().sourceIndex]
        val format = if (first.height >= first.width) ProjectFormat.VERTICAL_9_16 else ProjectFormat.LANDSCAPE_16_9
        val project = Project(
            name = name,
            createdAt = now,
            updatedAt = now,
            aspectRatio = format.ratio,
            resolutionWidth = format.width,
            resolutionHeight = format.height,
            frameRate = ProjectFactory.normalizeFrameRate(assets.firstOrNull { it.isVideo }?.frameRate),
        )
        val track = Track(projectId = project.id, type = TrackType.VIDEO, index = 0, name = "Video 1")
        var cursor = 0L
        val clips = plan.shots.map { shot ->
            Clip(
                trackId = track.id,
                assetId = assets[shot.sourceIndex].id,
                timelineInUs = cursor,
                timelineOutUs = cursor + shot.lengthUs,
                sourceInUs = shot.sourceInUs,
                sourceOutUs = shot.sourceOutUs,
            ).also { cursor += shot.lengthUs }
        }
        return ProjectTimeline(project.copy(durationUs = cursor), listOf(track), clips)
    }
}
