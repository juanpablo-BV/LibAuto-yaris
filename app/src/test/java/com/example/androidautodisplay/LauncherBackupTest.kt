package com.example.androidautodisplay

import org.junit.Assert.*
import org.junit.Test
import java.security.MessageDigest

class LauncherBackupTest {
    private val entry = FuelEntry(1234, 12.345, 34567, 2345, true)
    private val backup = LauncherBackup(mapOf(
        Constants.BV_NIGHT_CUSTOM to true,
        Constants.BV_NIGHT_COLOR_POSITION to 876,
        Constants.BV_NIGHT_COLOR_INTENSITY to 65,
        Constants.PROJECTION_RESOLUTION to "1080p",
        Constants.BV_FUEL_BAND_PERCENT to 20,
        Constants.BV_LINK_BANDS to false,
        Constants.PROJECTION_FPS to 60
    ), listOf(entry, entry.copy(fullTank = false, odometerKm = 2500)))

    private fun read(bytes: ByteArray) = LauncherBackup.read(bytes.inputStream())
    private fun checked(payload: ByteArray) = payload + MessageDigest.getInstance("SHA-256").digest(payload)

    @Test fun restoresSettingsAndFullAndPartialFillsExactly() {
        assertEquals(backup, read(backup.encode()))
    }

    @Test fun supportsFactoryDefaultsAndEmptyHistory() {
        val empty = LauncherBackup(emptyMap(), emptyList())
        assertEquals(empty, read(empty.encode()))
    }

    @Test fun rejectsCorruptionTruncationAndOversize() {
        val bytes = backup.encode()
        assertThrows(Exception::class.java) { read(bytes.copyOf(15)) }
        bytes[5]++
        assertThrows(IllegalArgumentException::class.java) { read(bytes) }
        assertThrows(IllegalArgumentException::class.java) { read(ByteArray(400001)) }
    }

    @Test fun rejectsInvalidDataEvenWithFreshChecksum() {
        val bytes = backup.encode()
        val payload = bytes.copyOf(bytes.size - 32)
        assertThrows(IllegalArgumentException::class.java) { read(checked(payload + 0.toByte())) }
        assertThrows(IllegalArgumentException::class.java) { read(checked(payload.clone().apply { this[3]++ })) }
        assertThrows(IllegalArgumentException::class.java) { read(checked(payload.clone().apply { this[lastIndex] = 2 })) }
        // Last odometer below the first. Validation must run on import.
        payload.fill(0, payload.size - 9, payload.size - 1)
        assertThrows(IllegalArgumentException::class.java) { read(checked(payload)) }
    }

    @Test fun rejectsUnknownSettingsWrongTypesAndOutOfRangeValues() {
        for (pair in listOf("target_host" to "host", Constants.BV_DEMO_VALUES to 1,
            Constants.PROJECTION_FPS to 120, Constants.BV_FUEL_BAND_PERCENT to 21,
            Constants.BV_NIGHT_COLOR_INTENSITY to 64, Constants.BV_NIGHT_COLOR_POSITION to -1)) {
            assertThrows(IllegalArgumentException::class.java) { backup.copy(settings = mapOf(pair)).encode() }
        }
    }

    @Test fun rejectsInvalidFuel() {
        for (bad in listOf(entry.copy(costCents = 0), entry.copy(liters = Double.NaN),
            entry.copy(timeMs = -1), entry.copy(liters = 251.0), entry.copy(odometerKm = -1))) {
            assertThrows(IllegalArgumentException::class.java) { backup.copy(fuel = listOf(bad)).encode() }
        }
    }

    @Test fun restoreReplacesHistoryAndRollsBackOnDiskFailure() {
        val old = LauncherBackup(emptyMap(), listOf(entry))
        val writes = mutableListOf<Pair<LauncherBackup, Boolean>>()
        val restored = read(backup.encode())
        restored.restore(old, false) { data, local -> writes.add(data to local) }
        assertEquals(listOf(backup to true), writes)
        writes.clear()
        assertThrows(IllegalStateException::class.java) {
            restored.restore(old, false) { data, local ->
                writes.add(data to local)
                writes.size == 2
            }
        }
        assertEquals(listOf(backup to true, old to false), writes)
    }

    @Test fun invalidRestoreNeverWrites() {
        val bad = backup.copy(settings = mapOf(Constants.BV_DEMO_DSP to 4))
        assertThrows(IllegalArgumentException::class.java) {
            bad.restore(backup, true) { _, _ -> error("Unexpected write") }
        }
    }
}
