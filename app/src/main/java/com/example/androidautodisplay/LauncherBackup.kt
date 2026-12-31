package com.example.androidautodisplay

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.security.MessageDigest

internal data class LauncherBackup(val settings: Map<String, Any>, val fuel: List<FuelEntry>) {
    companion object {
        private const val HEADER = "com.bv.libauto.yaris/backup/1"
        private const val MAX_ENTRIES = 10000
        private const val LIMIT = 400000
        private const val HASH_SIZE = 32

        private val flags = setOf(
            Constants.BV_LINK_BANDS, Constants.BV_DEMO_VALUES, Constants.BV_NIGHT_CUSTOM,
            Constants.PROJECTION_NATIVE_ASPECT, Constants.PROJECTION_DASHBOARD_ASPECT,
            Constants.AUTOCONNECT_SINGLE_DEVICE
        )
        private val ranges = mapOf(
            Constants.BV_FUEL_BAND_PERCENT to DashboardGeometry.MIN_BAND..DashboardGeometry.MAX_BAND,
            Constants.BV_BOTTOM_BAND_PERCENT to DashboardGeometry.MIN_BAND..DashboardGeometry.MAX_BAND,
            Constants.BV_DEMO_DSP to 1..3,
            Constants.BV_NIGHT_COLOR_POSITION to 0..NightColorRamp.POSITION_MAX,
            Constants.BV_NIGHT_COLOR_INTENSITY to NightColorRamp.MIN_INTENSITY..100
        )
        val keys = flags + ranges.keys + Constants.PROJECTION_FPS + Constants.PROJECTION_RESOLUTION

        private fun DataInputStream.flag(): Boolean = readUnsignedByte().also { require(it <= 1) } == 1

        fun read(input: InputStream): LauncherBackup {
            val buffer = ByteArray(LIMIT + 1)
            var size = 0
            while (size <= LIMIT) {
                val n = input.read(buffer, size, buffer.size - size)
                if (n < 0) break
                require(n > 0)
                size += n
            }
            require(size in (HASH_SIZE + 1)..LIMIT)
            val end = size - HASH_SIZE
            val digest = MessageDigest.getInstance("SHA-256").digest(buffer.copyOf(end))
            require(digest.contentEquals(buffer.copyOfRange(end, size)))
            val data = DataInputStream(ByteArrayInputStream(buffer, 0, end))
            require(data.readUTF() == HEADER)
            val settings = mutableMapOf<String, Any>()
            repeat(data.readUnsignedByte().also { require(it <= keys.size) }) {
                val key = data.readUTF()
                require(key in keys && key !in settings)
                settings[key] = when (key) {
                    in flags -> data.flag()
                    Constants.PROJECTION_RESOLUTION -> data.readUTF()
                    else -> data.readInt()
                }
            }
            val count = data.readInt()
            require(count in 0..MAX_ENTRIES && data.available() == count * 33)
            val fuel = List(count) {
                FuelEntry(data.readLong(), data.readDouble(), data.readLong(), data.readLong(), data.flag())
            }
            return LauncherBackup(settings, fuel).also { it.validate() }
        }
    }

    private fun validate() {
        settings.forEach { (key, value) ->
            require(when (key) {
                in flags -> value is Boolean
                in ranges -> value is Int && value in ranges.getValue(key)
                Constants.PROJECTION_FPS -> value == 30 || value == 60
                Constants.PROJECTION_RESOLUTION -> value is String && value in setOf("480p", "720p", "1080p")
                else -> false
            })
        }
        require(fuel.size <= MAX_ENTRIES)
        var previous = 0L
        fuel.forEach {
            require(it.timeMs in 1L..253402300799999L && it.liters > 0 && it.liters <= 250)
            require(it.costCents in 1L..10000000L && it.odometerKm in previous..9999999L)
            previous = it.odometerKm
        }
    }

    fun restore(previous: LauncherBackup, hadLocalHistory: Boolean,
                write: (LauncherBackup, Boolean) -> Boolean) {
        validate()
        if (!write(this, true)) {
            // SharedPreferences may update its memory map even if the disk write fails.
            check(write(previous, hadLocalHistory)) { "No se pudo revertir la escritura" }
            error("No se pudo restaurar")
        }
    }

    fun encode(): ByteArray {
        validate()
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeUTF(HEADER)
            out.writeByte(settings.size)
            settings.toSortedMap().forEach { (key, value) ->
                out.writeUTF(key)
                when (value) {
                    is Boolean -> out.writeBoolean(value)
                    is Int -> out.writeInt(value)
                    is String -> out.writeUTF(value)
                }
            }
            out.writeInt(fuel.size)
            fuel.forEach {
                out.writeLong(it.timeMs)
                out.writeDouble(it.liters)
                out.writeLong(it.costCents)
                out.writeLong(it.odometerKm)
                out.writeBoolean(it.fullTank)
            }
        }
        val payload = bytes.toByteArray()
        return payload + MessageDigest.getInstance("SHA-256").digest(payload)
    }
}
