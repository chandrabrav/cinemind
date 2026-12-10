package com.cinemind.core.domain.color

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorExtrasTest {

    @Test
    fun identityCurveChangesNothing() {
        val c = ToneCurve()
        listOf(0f, 0.2f, 0.5f, 0.9f, 1f).forEach { assertEquals(it, c.map(it), 1e-4f) }
        assertTrue(c.isIdentity)
    }

    @Test
    fun curvePassesThroughItsPointsAndNeverGoesBackwards() {
        val c = CurvePreset.STRONG_S.curve
        assertEquals(0.15f, c.map(0.25f), 1e-3f)
        assertEquals(0.87f, c.map(0.75f), 1e-3f)
        var last = -1f
        for (i in 0..100) {
            val y = c.map(i / 100f)
            assertTrue("curve went down at $i", y >= last - 1e-5f)
            last = y
        }
    }

    @Test
    fun curvesSurviveEncoding() {
        val curves = ToneCurves(master = CurvePreset.MATTE.curve, blue = ToneCurve(listOf(0f to 0.1f, 1f to 0.9f)))
        val g = ColorGrade(curves = curves)
        val back = ColorGrade.decode(g.encode())
        assertEquals(curves.master.points.size, back.curves.master.points.size)
        assertEquals(0.1f, back.curves.blue.map(0f), 1e-3f)
        assertTrue(back.curves.red.isIdentity)
        assertTrue(back.hasAdjustments)
    }

    @Test
    fun hslShiftsOnlyTheChosenColour() {
        val hsl = mapOf(HueBand.BLUE to HslShift(saturation = -1f))
        val blue = floatArrayOf(0.1f, 0.3f, 0.9f)
        ColorExtrasMath.applyHsl(blue, hsl)
        assertEquals(blue[0], blue[2], 0.02f) // blue turned grey
        val red = floatArrayOf(0.9f, 0.1f, 0.1f)
        ColorExtrasMath.applyHsl(red, hsl)
        assertEquals(0.9f, red[0], 1e-3f)
        assertEquals(0.1f, red[1], 1e-3f)
    }

    @Test
    fun greysAreLeftAlone() {
        val grey = floatArrayOf(0.5f, 0.5f, 0.5f)
        ColorExtrasMath.applyHsl(grey, HueBand.entries.associateWith { HslShift(1f, 1f, 1f) })
        assertEquals(0.5f, grey[0], 1e-4f)
        assertEquals(0.5f, grey[2], 1e-4f)
    }

    @Test
    fun hueShiftMovesGreenTowardsAqua() {
        val green = floatArrayOf(0.2f, 0.8f, 0.2f)
        ColorExtrasMath.applyHsl(green, mapOf(HueBand.GREEN to HslShift(hue = 1f)))
        assertTrue("blue should rise", green[2] > 0.25f)
    }

    @Test
    fun hslSurvivesEncodingAndOldGradesStillDecode() {
        val g = ColorGrade(hsl = mapOf(HueBand.ORANGE to HslShift(0.1f, -0.2f, 0.3f)))
        val back = ColorGrade.decode(g.encode())
        assertEquals(HslShift(0.1f, -0.2f, 0.3f), back.hsl[HueBand.ORANGE])
        val old = ColorGrade.decode("int=1.000;exp=0.500")
        assertTrue(old.hsl.isEmpty())
        assertTrue(old.curves.isIdentity)
        assertFalse(ColorGrade().hasAdjustments)
    }
}
