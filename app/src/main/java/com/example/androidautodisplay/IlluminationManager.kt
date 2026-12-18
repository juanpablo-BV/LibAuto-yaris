package com.example.androidautodisplay

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings

/**
 * Read-only K2401/NWD illumination source.
 * The MCU selects the backlight level for each physical light-switch state.
 * An unknown/invalid reading never overrides the last known good mode.
 */
internal class IlluminationManager(context: Context) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val power = app.getSystemService(PowerManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var lastNight: Boolean? = null
    private var lastReading: Pair<Int?, Int?>? = null

    private val refresh = Runnable { if (running) sample("observer") }
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            if (!running) return
            // Let the MCU finish writing related settings before reading both.
            handler.removeCallbacks(refresh)
            handler.postDelayed(refresh, 200L)
        }
    }
    private val poll = object : Runnable {
        override fun run() {
            if (!running) return
            sample("poll")
            handler.postDelayed(this, 1000L)
        }
    }

    // Called on the service's main thread, before an AA session can start.
    fun start() {
        if (running) return
        running = true
        listOf(CURRENT, NIGHT_REFERENCE).forEach { key ->
            runCatching {
                resolver.registerContentObserver(Settings.System.getUriFor(key), false, observer)
            }.onFailure {
                LogFileHelper.appendEvent(app, "ILLUMINATION", "observer unavailable key=" + key)
            }
        }
        sample("initial")
        handler.postDelayed(poll, 1000L)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(refresh)
        handler.removeCallbacks(poll)
        runCatching { resolver.unregisterContentObserver(observer) }
    }

    private fun sample(source: String) {
        // Display-off brightness can be unrelated to the headlight switch.
        if (power?.isInteractive == false) return
        val current = read(CURRENT)
        val nightReference = read(NIGHT_REFERENCE)
        val reading = current to nightReference
        val night = classify(current, nightReference)
        latestSnapshot = Snapshot(current, nightReference, night, night ?: latestSnapshot.effectiveNight)
        if (reading != lastReading) {
            lastReading = reading
            LogFileHelper.appendEvent(
                app, "ILLUMINATION",
                "source=" + source + " current=" + current + " nightReference=" + nightReference +
                    " state=" + (if (night == null) "UNKNOWN" else if (night) "NIGHT" else "DAY")
            )
        }
        if (night == null || lastNight == night) return
        // Native caches this even before the phone subscribes to NIGHT_DATA.
        AasdkNative.nativeSetNightMode(night)
        lastNight = night
    }

    private fun read(key: String): Int? = runCatching {
        Settings.System.getString(resolver, key)?.trim()?.toIntOrNull()
    }.getOrNull()

    internal data class Snapshot(
        val current: Int?,
        val nightReference: Int?,
        val detectedNight: Boolean?,
        val effectiveNight: Boolean?
    )

    companion object {
        // Same process as the Activity; UI reads the exact state used by AA.
        @Volatile
        var latestSnapshot = Snapshot(null, null, null, null)
            private set

        private const val CURRENT = "key_system_true_value_backlight"
        private const val NIGHT_REFERENCE = "mcu_back_light_night"

        internal fun classify(current: Int?, nightReference: Int?): Boolean? {
            if (current == null || nightReference == null ||
                current < 0 || nightReference < 0 || current < nightReference) return null
            return current == nightReference
        }
    }
}
