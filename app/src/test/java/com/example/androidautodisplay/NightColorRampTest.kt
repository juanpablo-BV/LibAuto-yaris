package com.example.androidautodisplay

import org.junit.Assert.*
import org.junit.Test

class NightColorRampTest {
    @Test fun rampStartsPaleAndEndsLime() {
        assertEquals(0xFFFFF9DD.toInt(), NightColorRamp.colorAt(0))
        assertEquals(0xFF7CDF30.toInt(), NightColorRamp.colorAt(1000))
        assertEquals("#FFF9DD", NightColorRamp.hex(NightColorRamp.colorAt(0)))
        assertEquals("#7CDF30", NightColorRamp.hex(NightColorRamp.colorAt(1000)))
    }

    @Test fun whiteIsIndependentOfCustomPositionOrIntensity() {
        for (position in listOf(0, 420, 1000)) for (intensity in listOf(65, 80, 100)) {
            assertEquals(NightColorRamp.WHITE, NightColorRamp.foreground(false, position, intensity))
        }
    }

    @Test fun boundsAndIntensityAreSafeAndDeterministic() {
        assertEquals(NightColorRamp.colorAt(0, 65), NightColorRamp.colorAt(-50, 0))
        assertEquals(NightColorRamp.colorAt(1000, 100), NightColorRamp.colorAt(1200, 200))
        for (p in 0..1000) {
            val full = NightColorRamp.colorAt(p, 100)
            val dim = NightColorRamp.colorAt(p, 65)
            assertEquals(255, dim ushr 24)
            for (shift in listOf(0, 8, 16))
                assertTrue(((dim ushr shift) and 255) <= ((full ushr shift) and 255))
        }
    }

    @Test fun returnedStopsCannotMutateRamp() {
        val colors = NightColorRamp.stops()
        colors[0] = 0
        assertEquals(0xFFFFF9DD.toInt(), NightColorRamp.colorAt(0))
    }
}
