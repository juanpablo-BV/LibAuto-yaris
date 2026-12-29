package com.example.androidautodisplay

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class DashboardGeometryTest {
    @Test fun allPanelsFitAndDoNotOverlapAcrossScreensAndBandSizes() {
        for ((width, height) in listOf(800 to 480, 1024 to 600, 1280 to 720, 1920 to 1080, 1920 to 720)) {
            for (fuel in 10..20) for (bottom in 10..20) for (linked in listOf(true, false)) {
                val g = DashboardGeometry.dashboard(width, height, fuel, bottom, linked)
                // Home and native-menu body elements are mutually exclusive.
                for (boxes in listOf(
                    listOf(g.map, g.telemetry, g.footer, g.logo),
                    listOf(g.rail, g.panel, g.telemetry, g.footer, g.logo)
                )) {
                    for (b in boxes) {
                        assertTrue(b.width > 0 && b.height > 0)
                        assertTrue(b.left >= 0 && b.top >= 0 && b.right <= width && b.bottom <= height)
                    }
                    for (i in boxes.indices) for (j in i + 1 until boxes.size) {
                        val a = boxes[i]; val b = boxes[j]
                        assertTrue("Overlap: $a and $b", a.right <= b.left || b.right <= a.left ||
                            a.bottom <= b.top || b.bottom <= a.top)
                    }
                }
                assertTrue(g.map.left >= g.rail.left && g.map.right <= g.panel.right)
                assertTrue(g.map.top >= g.rail.top && g.map.bottom <= g.panel.bottom)
                if (linked) assertEquals(g.map.width * 9, g.map.height * 16)
            }
        }
    }

    @Test fun homeProjectionUsesFullBody() {
        val g = DashboardGeometry.dashboard(1280, 720)
        assertEquals(1120, g.map.width)
        assertEquals(630, g.map.height)
        assertEquals(g.map.width * 9, g.map.height * 16)
        assertTrue(g.map.width.toDouble() * g.map.height / (1280 * 720) >= 0.76)
        assertTrue(g.map.width > g.panel.width)
    }

    @Test fun bandsChangeMapDimensions() {
        val small = DashboardGeometry.dashboard(1280, 720, 10, 10, false)
        val large = DashboardGeometry.dashboard(1280, 720, 20, 20, false)
        assertTrue(large.telemetry.width > small.telemetry.width)
        assertTrue(large.footer.height > small.footer.height)
        assertTrue(large.map.width < small.map.width)
        assertTrue(large.map.height < small.map.height)
    }

    @Test fun linkedBandsUseWidthSettingAndMaintainAspectEvenOnNon16x9Screen() {
        val linked = DashboardGeometry.dashboard(1024, 600, 12, 20, true)
        val same = DashboardGeometry.dashboard(1024, 600, 12, 12, true)
        assertEquals(linked, same)
        assertEquals(linked.map.width * 9, linked.map.height * 16)
        val unlinked = DashboardGeometry.dashboard(1024, 600, 12, 20, false)
        assertTrue(unlinked.footer.height > linked.footer.height)
    }

    @Test fun negotiatedPaddingAndLayoutMatchDashboardWithoutStretch() {
        for ((w, h) in listOf(800 to 480, 1024 to 600, 1280 to 720, 1920 to 1080)) {
            val map = DashboardGeometry.dashboard(w, h).map
            for ((fw, fh) in listOf(800 to 480, 1280 to 720, 1920 to 1080)) {
                val active = DashboardGeometry.activeFrame(fw, fh, map.width.toDouble() / map.height)
                assertEquals(fw, active.width + active.marginWidth)
                assertEquals(fh, active.height + active.marginHeight)
                assertEquals(0, active.marginWidth % 2)
                assertEquals(0, active.marginHeight % 2)
                val mini = DashboardGeometry.fitVideo(map.width, map.height, active.width, active.height,
                    fw, fh, active.marginWidth, active.marginHeight)
                assertTrue(abs(mini.viewportWidth - map.width) <= 3)
                assertTrue(abs(mini.viewportHeight - map.height) <= 3)
                val full = DashboardGeometry.fitVideo(w, h, active.width, active.height,
                    fw, fh, active.marginWidth, active.marginHeight)
                assertTrue(full.viewportWidth <= w && full.viewportHeight <= h)
                assertEquals(active.width.toDouble() / active.height, full.viewportWidth.toDouble() / full.viewportHeight, 0.01)
                for (fit in listOf(mini, full)) {
                    val left = -fit.surfaceLeft.toFloat()
                    val top = -fit.surfaceTop.toFloat()
                    val centerX = left + fit.viewportWidth / 2f
                    val centerY = top + fit.viewportHeight / 2f
                    assertTrue(DashboardGeometry.touchAxis(left, fit.surfaceWidth, fw, active.marginWidth, active.width) <= 2)
                    assertTrue(DashboardGeometry.touchAxis(top, fit.surfaceHeight, fh, active.marginHeight, active.height) <= 2)
                    assertTrue(abs(DashboardGeometry.touchAxis(centerX, fit.surfaceWidth, fw, active.marginWidth, active.width) - active.width / 2) <= 3)
                    assertTrue(abs(DashboardGeometry.touchAxis(centerY, fit.surfaceHeight, fh, active.marginHeight, active.height) - active.height / 2) <= 3)
                }
            }
        }
    }
}
