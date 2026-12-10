package com.cinemind.core.domain.color

import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI

/** The colour ranges the HSL tool works on; [hue] is the centre in degrees. */
enum class HueBand(val label: String, val hue: Float, val swatch: Int) {
    RED("Red", 0f, 0xFFE5484D.toInt()),
    ORANGE("Orange", 30f, 0xFFF76B15.toInt()),
    YELLOW("Yellow", 60f, 0xFFFFD60A.toInt()),
    GREEN("Green", 120f, 0xFF30A46C.toInt()),
    AQUA("Aqua", 180f, 0xFF12A594.toInt()),
    BLUE("Blue", 225f, 0xFF0090FF.toInt()),
    PURPLE("Purple", 270f, 0xFF8E4EC6.toInt()),
    MAGENTA("Magenta", 315f, 0xFFD6409F.toInt()),
}

/** Shift for one colour range, each −1..1: hue (±30°), saturation, luminance. */
data class HslShift(val hue: Float = 0f, val saturation: Float = 0f, val luminance: Float = 0f) {
    val isZero get() = abs(hue) < 0.001f && abs(saturation) < 0.001f && abs(luminance) < 0.001f
}

/**
 * A tone curve: points (input → output, both 0..1) joined by a smooth curve that never overshoots
 * (monotone cubic), so dragging a point can't make colours flip. Two points (0,0)–(1,1) = no change.
 */
data class ToneCurve(val points: List<Pair<Float, Float>> = IDENTITY) {

    val isIdentity get() = points.size == 2 && points[0] == (0f to 0f) && points[1] == (1f to 1f) ||
        points.all { abs(it.first - it.second) < 0.001f }

    /** Points sorted, clamped, at least two, ends always at x = 0 and x = 1. */
    fun normalized(): ToneCurve {
        val p = points.map { it.first.coerceIn(0f, 1f) to it.second.coerceIn(0f, 1f) }.sortedBy { it.first }.distinctBy { it.first }
        if (p.size < 2) return ToneCurve()
        val fixed = p.toMutableList()
        if (fixed.first().first > 0f) fixed.add(0, 0f to fixed.first().second)
        if (fixed.last().first < 1f) fixed.add(1f to fixed.last().second)
        return ToneCurve(fixed.take(MAX_POINTS))
    }

    /** Output for input [x] (0..1). */
    fun map(x: Float): Float {
        val p = points
        if (p.size < 2) return x
        val v = x.coerceIn(0f, 1f)
        if (v <= p.first().first) return p.first().second
        if (v >= p.last().first) return p.last().second
        val n = p.size
        // Fritsch–Carlson monotone cubic slopes.
        val d = FloatArray(n - 1) { i -> (p[i + 1].second - p[i].second) / (p[i + 1].first - p[i].first).coerceAtLeast(1e-6f) }
        val m = FloatArray(n) { i ->
            when (i) {
                0 -> d[0]
                n - 1 -> d[n - 2]
                else -> if (d[i - 1] * d[i] <= 0f) 0f else (d[i - 1] + d[i]) / 2f
            }
        }
        for (i in 0 until n - 1) {
            if (abs(d[i]) < 1e-6f) { m[i] = 0f; m[i + 1] = 0f; continue }
            val a = m[i] / d[i]
            val b = m[i + 1] / d[i]
            val s = a * a + b * b
            if (s > 9f) {
                val t = 3f / kotlin.math.sqrt(s)
                m[i] = t * a * d[i]
                m[i + 1] = t * b * d[i]
            }
        }
        val i = (0 until n - 1).first { v <= p[it + 1].first }
        val h = (p[i + 1].first - p[i].first).coerceAtLeast(1e-6f)
        val t = (v - p[i].first) / h
        val t2 = t * t
        val t3 = t2 * t
        val y = (2 * t3 - 3 * t2 + 1) * p[i].second + (t3 - 2 * t2 + t) * h * m[i] +
            (-2 * t3 + 3 * t2) * p[i + 1].second + (t3 - t2) * h * m[i + 1]
        return y.coerceIn(0f, 1f)
    }

    fun encode(): String = points.joinToString("/") { String.format(Locale.ROOT, "%.3f,%.3f", it.first, it.second) }

    companion object {
        val IDENTITY = listOf(0f to 0f, 1f to 1f)
        const val MAX_POINTS = 8

        fun decode(text: String): ToneCurve {
            val p = text.split('/').mapNotNull { s ->
                val xy = s.split(',')
                val x = xy.getOrNull(0)?.toFloatOrNull() ?: return@mapNotNull null
                val y = xy.getOrNull(1)?.toFloatOrNull() ?: return@mapNotNull null
                x to y
            }
            return ToneCurve(p).normalized()
        }
    }
}

/** Curves for all channels together ([master]) and each of red, green and blue. */
data class ToneCurves(
    val master: ToneCurve = ToneCurve(),
    val red: ToneCurve = ToneCurve(),
    val green: ToneCurve = ToneCurve(),
    val blue: ToneCurve = ToneCurve(),
) {
    val isIdentity get() = master.isIdentity && red.isIdentity && green.isIdentity && blue.isIdentity

    fun encode(): String = listOf("M" to master, "R" to red, "G" to green, "B" to blue)
        .filterNot { it.second.isIdentity }
        .joinToString("|") { "${it.first}:${it.second.encode()}" }

    companion object {
        fun decode(text: String): ToneCurves {
            var c = ToneCurves()
            text.split('|').forEach { part ->
                val curve = ToneCurve.decode(part.substringAfter(':', ""))
                c = when (part.substringBefore(':')) {
                    "M" -> c.copy(master = curve)
                    "R" -> c.copy(red = curve)
                    "G" -> c.copy(green = curve)
                    "B" -> c.copy(blue = curve)
                    else -> c
                }
            }
            return c
        }
    }
}

/** Ready-made curves (on all channels). */
enum class CurvePreset(val label: String, val curve: ToneCurve) {
    SOFT_S("Soft contrast", ToneCurve(listOf(0f to 0f, 0.25f to 0.2f, 0.75f to 0.8f, 1f to 1f))),
    STRONG_S("Punchy", ToneCurve(listOf(0f to 0f, 0.25f to 0.15f, 0.75f to 0.87f, 1f to 1f))),
    MATTE("Matte", ToneCurve(listOf(0f to 0.1f, 0.3f to 0.3f, 0.8f to 0.82f, 1f to 0.95f))),
    BRIGHTEN("Brighten", ToneCurve(listOf(0f to 0f, 0.45f to 0.58f, 1f to 1f))),
    DARKEN("Darken", ToneCurve(listOf(0f to 0f, 0.55f to 0.42f, 1f to 1f))),
    FILM("Film fade", ToneCurve(listOf(0f to 0.06f, 0.2f to 0.18f, 0.7f to 0.74f, 1f to 0.92f))),
}

/** HSL and curves maths, applied inside [ColorMath.adjust] (so baked into the clip's LUT). Pure; unit-tested. */
object ColorExtrasMath {

    /** How much a colour of hue [h] (degrees) belongs to [band]: 1 at the centre, 0 a band away. */
    fun bandWeight(band: HueBand, h: Float): Float {
        var d = abs(h - band.hue) % 360f
        if (d > 180f) d = 360f - d
        val width = 45f
        if (d >= width) return 0f
        return (0.5f + 0.5f * cos(PI * d / width).toFloat())
    }

    /** Applies the HSL shifts to [c] (r, g, b 0..1, in place). Greys are left alone. */
    fun applyHsl(c: FloatArray, hsl: Map<HueBand, HslShift>) {
        if (hsl.isEmpty()) return
        val r = c[0]; val g = c[1]; val b = c[2]
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val chroma = mx - mn
        if (chroma < 1e-4f) return
        var l = (mx + mn) / 2f
        var s = chroma / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-4f)
        var h = when (mx) {
            r -> 60f * (((g - b) / chroma) % 6f)
            g -> 60f * ((b - r) / chroma + 2f)
            else -> 60f * ((r - g) / chroma + 4f)
        }
        if (h < 0f) h += 360f
        var dh = 0f; var ds = 0f; var dl = 0f
        for ((band, shift) in hsl) {
            val w = bandWeight(band, h)
            if (w <= 0f) continue
            dh += w * shift.hue; ds += w * shift.saturation; dl += w * shift.luminance
        }
        // Stronger colours move more; washed-out ones barely (keeps skin and greys natural).
        val strength = s.coerceIn(0f, 1f)
        h = (h + dh * 30f + 360f) % 360f
        s = (s * (1f + ds)).coerceIn(0f, 1f)
        l = (l + dl * 0.25f * strength).coerceIn(0f, 1f)
        val cc = (1f - abs(2f * l - 1f)) * s
        val x = cc * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - cc / 2f
        val (rr, gg, bb) = when {
            h < 60f -> Triple(cc, x, 0f)
            h < 120f -> Triple(x, cc, 0f)
            h < 180f -> Triple(0f, cc, x)
            h < 240f -> Triple(0f, x, cc)
            h < 300f -> Triple(x, 0f, cc)
            else -> Triple(cc, 0f, x)
        }
        c[0] = (rr + m).coerceIn(0f, 1f); c[1] = (gg + m).coerceIn(0f, 1f); c[2] = (bb + m).coerceIn(0f, 1f)
    }

    fun applyCurves(c: FloatArray, curves: ToneCurves) {
        if (curves.isIdentity) return
        c[0] = curves.red.map(curves.master.map(c[0]))
        c[1] = curves.green.map(curves.master.map(c[1]))
        c[2] = curves.blue.map(curves.master.map(c[2]))
    }

    fun encodeHsl(hsl: Map<HueBand, HslShift>): String = hsl.filterValues { !it.isZero }.entries.joinToString("|") { (b, s) ->
        String.format(Locale.ROOT, "%s:%.3f,%.3f,%.3f", b.name, s.hue, s.saturation, s.luminance)
    }

    fun decodeHsl(text: String): Map<HueBand, HslShift> = text.split('|').mapNotNull { part ->
        val band = HueBand.entries.firstOrNull { it.name == part.substringBefore(':') } ?: return@mapNotNull null
        val v = part.substringAfter(':', "").split(',').map { it.toFloatOrNull()?.coerceIn(-1f, 1f) ?: 0f }
        band to HslShift(v.getOrElse(0) { 0f }, v.getOrElse(1) { 0f }, v.getOrElse(2) { 0f })
    }.filterNot { it.second.isZero }.toMap()
}
