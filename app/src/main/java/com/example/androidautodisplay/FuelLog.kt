package com.example.androidautodisplay

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

internal data class FuelEntry(val timeMs: Long, val liters: Double, val costCents: Long,
                              val odometerKm: Long, val fullTank: Boolean)

internal object FuelStatistics {
    /** Full-to-full measured economy, including partial fills within the interval. */
    fun lastCompleteAverage(entries: List<FuelEntry>): Double? {
        val fullIndices = entries.indices.filter { entries[it].fullTank }
        if (fullIndices.size < 2) return null
        val previous = fullIndices[fullIndices.size - 2]
        val current = fullIndices.last()
        val km = entries[current].odometerKm - entries[previous].odometerKm
        val liters = entries.subList(previous + 1, current + 1).sumOf { it.liters }
        return if (km > 0 && liters > 0) km / liters else null
    }

    fun parse(liters: String, payment: String, odometer: String, full: Boolean, nowMs: Long): FuelEntry {
        fun decimal(value: String): BigDecimal = value.trim().replace(',', '.').toBigDecimalOrNull()
            ?: throw IllegalArgumentException("Introduce un número válido sin separador de miles.")
        val volume = decimal(liters).toDouble()
        val amount = decimal(payment)
        val km = odometer.trim().toLongOrNull()
            ?: throw IllegalArgumentException("Introduce el kilometraje total del odómetro en km.")
        require(volume.isFinite() && volume > 0 && volume <= 250) { "Los litros deben ser mayores a 0 y no exceder 250." }
        require(amount > BigDecimal.ZERO && amount <= BigDecimal("100000")) { "Introduce un importe pagado válido." }
        require(km in 0L..9_999_999L) { "Kilometraje fuera de rango." }
        val cents = amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact()
        require(cents > 0) { "El importe debe ser mayor a cero." }
        return FuelEntry(nowMs, volume, cents, km, full)
    }
}

/** Local append-only fill history. Never clears previous records when a tank is reset. */
internal class FuelLog(context: Context) {
    private val original = context.getSharedPreferences("bv_fuel_history", Context.MODE_PRIVATE)
    private val launcher = context.getSharedPreferences(Constants.PROJECTION_PREFS, Context.MODE_PRIVATE)
    // Once restored, history lives with the settings so one commit replaces both.
    private val prefs get() = if (launcher.contains(key)) launcher else original
    private val key = "entries_v1"
    fun entries(): List<FuelEntry> {
        val array = JSONArray(prefs.getString(key, "[]") ?: "[]")
        return (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            FuelEntry(item.getLong("timeMs"), item.getDouble("liters"), item.getLong("costCents"),
                item.getLong("odometerKm"), item.getBoolean("fullTank"))
        }
    }

    fun add(entry: FuelEntry) {
        val previous = entries()
        require(previous.lastOrNull()?.let { entry.odometerKm >= it.odometerKm } ?: true) {
            "El kilometraje no puede ser inferior al último registro."
        }
        check(prefs.edit().putString(key, json(previous + entry)).commit()) { "No se pudo guardar la carga." }
    }

    fun snapshot() = LauncherBackup(launcher.all.filterKeys { it in LauncherBackup.keys }
        .mapValues { requireNotNull(it.value) }, entries())

    fun restore(backup: LauncherBackup) {
        backup.restore(snapshot(), launcher.contains(key), ::write)
    }

    private fun write(backup: LauncherBackup, includeHistory: Boolean): Boolean {
        val edit = launcher.edit()
        LauncherBackup.keys.forEach { edit.remove(it) }
        backup.settings.forEach { (name, value) ->
            when (value) {
                is Int -> edit.putInt(name, value)
                is String -> edit.putString(name, value)
                is Boolean -> edit.putBoolean(name, value)
            }
        }
        if (includeHistory) edit.putString(key, json(backup.fuel)) else edit.remove(key)
        return edit.commit()
    }

    private fun json(entries: List<FuelEntry>): String {
        val array = JSONArray()
        entries.forEach {
            array.put(JSONObject().put("timeMs", it.timeMs).put("liters", it.liters)
                .put("costCents", it.costCents).put("odometerKm", it.odometerKm).put("fullTank", it.fullTank))
        }
        return array.toString()
    }

    fun csv(): String = buildString {
        appendLine("fecha_epoch_ms,litros,importe_mxn,kilometraje_km,tanque_lleno")
        entries().forEach {
            appendLine("%d,%.3f,%.2f,%d,%s".format(Locale.US, it.timeMs, it.liters,
                it.costCents / 100.0, it.odometerKm, if (it.fullTank) "si" else "no"))
        }
    }
}
