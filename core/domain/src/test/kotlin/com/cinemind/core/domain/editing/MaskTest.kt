package com.cinemind.core.domain.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaskTest {

    private fun f(shape: MaskShape, place: MaskPlace = MaskPlace()) = ClipFraming(mask = shape, maskFeather = 0.01f, maskPlace = place)

    @Test
    fun linearKeepsTheTopHalf() {
        assertEquals(1f, MaskMath.keep(f(MaskShape.LINEAR), 0f, -0.5f), 1e-3f)
        assertEquals(0f, MaskMath.keep(f(MaskShape.LINEAR), 0f, 0.5f), 1e-3f)
    }

    @Test
    fun invertKeepsTheOtherSide() {
        val inv = f(MaskShape.LINEAR, MaskPlace(invert = true))
        assertEquals(0f, MaskMath.keep(inv, 0f, -0.5f), 1e-3f)
        assertEquals(1f, MaskMath.keep(inv, 0f, 0.5f), 1e-3f)
    }

    @Test
    fun mirrorKeepsABandAcrossTheMiddle() {
        assertEquals(1f, MaskMath.keep(f(MaskShape.MIRROR), 0.9f, 0f), 1e-3f)
        assertEquals(0f, MaskMath.keep(f(MaskShape.MIRROR), 0f, 0.9f), 1e-3f)
    }

    @Test
    fun turningTheLineAQuarterKeepsOneSide() {
        // Turned 90° clockwise, the kept "top" side faces right.
        val turned = f(MaskShape.LINEAR, MaskPlace(angle = 90f))
        assertEquals(1f, MaskMath.keep(turned, 0.5f, 0f), 1e-3f)
        assertEquals(0f, MaskMath.keep(turned, -0.5f, 0f), 1e-3f)
    }

    @Test
    fun movedAndShrunkCircle() {
        val small = f(MaskShape.CIRCLE, MaskPlace(x = 0.5f, y = 0.5f, size = 0.3f))
        assertEquals(1f, MaskMath.keep(small, 0.5f, 0.5f), 1e-3f)
        assertEquals(0f, MaskMath.keep(small, 0f, 0f), 1e-3f)
    }

    @Test
    fun maskPlaceAndBlendSurviveEncoding() {
        val src = ClipFraming(mask = MaskShape.STAR, maskFeather = 0.1f, maskPlace = MaskPlace(0.2f, -0.3f, 0.5f, 45f, true), blend = OverlayBlend.SCREEN)
        val back = ClipFraming.decode(src.encode())
        assertEquals(MaskShape.STAR, back.mask)
        assertEquals(0.2f, back.maskPlace.x, 1e-3f)
        assertEquals(-0.3f, back.maskPlace.y, 1e-3f)
        assertEquals(0.5f, back.maskPlace.size, 1e-3f)
        assertEquals(45f, back.maskPlace.angle, 0.1f)
        assertTrue(back.maskPlace.invert)
        assertEquals(OverlayBlend.SCREEN, back.blend)
        assertTrue(back.hasKeyOrMask)
    }

    @Test
    fun oldMasksStillDecode() {
        val back = ClipFraming.decode("mask=HEART,0.100")
        assertEquals(MaskShape.HEART, back.mask)
        assertTrue(back.maskPlace.isDefault)
        assertEquals(OverlayBlend.NORMAL, back.blend)
        assertFalse(ClipFraming.decode("").hasKeyOrMask)
    }

    @Test
    fun blendAloneIsAnEffect() {
        val b = ClipFraming(blend = OverlayBlend.MULTIPLY)
        assertTrue(b.hasKeyOrMask)
        assertFalse(b.isNone)
        assertEquals(OverlayBlend.MULTIPLY, ClipFraming.decode(b.encode()).blend)
    }
}
