package com.example.androidautodisplay

import org.junit.Assert.*
import org.junit.Test

class FuelStatisticsTest {
    private fun fill(km: Long, liters: Double, full: Boolean = true) =
        FuelEntry(1L, liters, 10000L, km, full)

    @Test fun firstFullTankEstablishesBaseline() {
        assertNull(FuelStatistics.lastCompleteAverage(listOf(fill(100000, 32.0))))
    }
    @Test fun partialFillsCountBetweenFullTanks() {
        val fills = listOf(fill(100000, 30.0), fill(100250, 15.0, false), fill(100500, 20.0))
        assertEquals(500.0 / 35.0, FuelStatistics.lastCompleteAverage(fills)!!, 0.0001)
    }
    @Test fun partialAfterFullDoesNotChangeLastClosedInterval() {
        val fills = listOf(fill(100000, 30.0), fill(100450, 30.0), fill(100500, 5.0, false))
        assertEquals(15.0, FuelStatistics.lastCompleteAverage(fills)!!, 0.0001)
    }
    @Test fun validatesAndConvertsMoneyToCents() {
        val result = FuelStatistics.parse("32,5", "850.25", "123456", true, 1L)
        assertEquals(32.5, result.liters, 0.0)
        assertEquals(85025L, result.costCents)
        assertEquals(123456L, result.odometerKm)
    }
    @Test(expected = IllegalArgumentException::class)
    fun rejectsZeroVolume() { FuelStatistics.parse("0", "10", "123", false, 1L) }
}
