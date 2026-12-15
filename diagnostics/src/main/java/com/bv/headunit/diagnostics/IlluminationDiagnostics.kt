package com.bv.headunit.diagnostics

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.SystemClock
import android.provider.Settings
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Read-only investigation of the headunit's illumination signal. A dark display
 * or Android night mode is not, by itself, proof of a physical ILL+ transition.
 * All lifecycle and sample calls run on the service's main handler.
 */
internal class IlluminationDiagnostics(
    private val context: Context,
    private val handler: Handler
) {
    private val resolver = context.contentResolver
    private val worker = Executors.newSingleThreadExecutor()
    private var active = false
    private var generation = 0L
    private var lastState: String? = null
    private var previousMarker: MarkerSnapshot? = null
    private var markerBusy = false

    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            sample("observer:" + (uri?.lastPathSegment ?: "unknown"))
        }
    }

    fun start() {
        if (active) return
        active = true
        generation++
        lastState = null
        previousMarker = null
        markerBusy = false

        val uris = listOf(
            Settings.System.getUriFor("car_mode"),
            Settings.Secure.getUriFor("car_mode"),
            Settings.Global.getUriFor("car_mode"),
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
            Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE),
            Settings.Secure.getUriFor("ui_night_mode")
        )
        uris.forEach { uri ->
            runCatching { resolver.registerContentObserver(uri, false, observer) }
                .onFailure { log("observer unavailable uri=" + uri + " error=" + it.javaClass.simpleName) }
        }
        sample("session-start", force = true)
    }

    fun stop() {
        if (!active) return
        sample("session-end", force = true)
        active = false
        generation++
        previousMarker = null
        lastState = null
        runCatching { resolver.unregisterContentObserver(observer) }
    }

    fun close() {
        stop()
        worker.shutdownNow()
    }

    fun sample(reason: String, force: Boolean = false) {
        if (!active) return
        val state = readState()
        if (force || state != lastState) {
            lastState = state
            log("state reason=" + reason + " " + state)
        }
    }

    fun mark(label: String) {
        if (!active || label !in VALID_MARKERS) return
        val time = SystemClock.elapsedRealtime()
        log("marker=" + label + " elapsedMs=" + time + " " + readState())
        if (markerBusy) {
            log("marker=" + label + " detailed scan skipped: previous scan busy; repeat after 5 seconds")
            return
        }
        markerBusy = true
        val currentGeneration = generation
        worker.execute {
            val result = captureCandidates()
            handler.post {
                if (!active || generation != currentGeneration) return@post
                markerBusy = false
                val previous = previousMarker
                log("marker_scan=" + label + " markerElapsedMs=" + time +
                    " scanDurationMs=" + (SystemClock.elapsedRealtime() - time) +
                    " sources=" + result.status.entries.joinToString(";") { it.key + ":" + it.value })
                // Full filtered values at every marker; differences are only
                // meaningful when both source scans succeeded.
                log("candidates=" + label + " " + result.values.entries.sortedBy { it.key }
                    .joinToString(";") { it.key + "=" + it.value }.ifEmpty { "(none)" })
                if (previous != null) {
                    val keys = (previous.values.keys + result.values.keys).sorted()
                    val changes = keys.filter { key ->
                        val source = key.substringBefore("/")
                        previous.status[source] == "ok" && result.status[source] == "ok" &&
                            previous.values[key] != result.values[key]
                    }
                    log("changes_since_previous_marker=" + label + " " + changes.joinToString(";") { key ->
                        key + ":" + (previous.values[key] ?: "<missing>") + " -> " +
                            (result.values[key] ?: "<missing>")
                    }.ifEmpty { "(none among readable candidates)" })
                } else {
                    log("marker baseline recorded=" + label)
                }
                previousMarker = result
                sample("marker-scan-complete", force = true)
            }
        }
    }

    private fun readState(): String {
        val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val configNight = when (nightMask) {
            Configuration.UI_MODE_NIGHT_YES -> "YES"
            Configuration.UI_MODE_NIGHT_NO -> "NO"
            else -> "UNDEFINED(" + nightMask + ")"
        }
        val system = readValue { Settings.System.getString(resolver, "car_mode") }
        val secure = readValue { Settings.Secure.getString(resolver, "car_mode") }
        val global = readValue { Settings.Global.getString(resolver, "car_mode") }
        val brightness = readValue { Settings.System.getString(resolver, Settings.System.SCREEN_BRIGHTNESS) }
        val brightnessMode = readValue { Settings.System.getString(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE) }
        val uiNight = readValue { Settings.Secure.getString(resolver, "ui_night_mode") }
        val managerNight = readValue { context.getSystemService(UiModeManager::class.java)?.nightMode?.toString() }
        return "car_mode.system=" + system + " car_mode.secure=" + secure + " car_mode.global=" + global +
            " screen_brightness=" + brightness + " screen_brightness_mode=" + brightnessMode +
            " configNight=" + configNight + " ui_night_mode=" + uiNight + " managerNightMode=" + managerNight
    }

    private fun readValue(read: () -> String?): String =
        runCatching { read()?.let(::clean) ?: "<missing>" }
            .getOrElse { "<unavailable:" + it.javaClass.simpleName + ">" }

    private data class MarkerSnapshot(val values: Map<String, String>, val status: Map<String, String>)

    private fun captureCandidates(): MarkerSnapshot {
        val values = mutableMapOf<String, String>()
        val status = mutableMapOf<String, String>()
        listOf(
            "system" to Settings.System.CONTENT_URI,
            "secure" to Settings.Secure.CONTENT_URI,
            "global" to Settings.Global.CONTENT_URI
        ).forEach { (source, uri) ->
            try {
                val found = mutableMapOf<String, String>()
                val cursor = resolver.query(uri, arrayOf("name", "value"), null, null, null)
                    ?: throw IllegalStateException("null cursor")
                cursor.use {
                    while (it.moveToNext()) {
                        val key = it.getString(0) ?: continue
                        if (isCandidate(key)) found[source + "/" + key] = clean(it.getString(1) ?: "<null>")
                    }
                }
                values.putAll(found)
                status[source] = "ok"
            } catch (e: Exception) {
                status[source] = "unavailable(" + e.javaClass.simpleName + ")"
            }
        }

        // Ordinary app UID, no su/ADB/hidden API. Redirect to a private temporary
        // file so waitFor has a real timeout and cannot block on a full pipe.
        var output: File? = null
        var process: Process? = null
        try {
            val file = File.createTempFile("illumination-", ".tmp", context.cacheDir)
            output = file
            val running = ProcessBuilder("getprop").redirectErrorStream(true)
                .redirectOutput(file).start()
            process = running
            if (!running.waitFor(3, TimeUnit.SECONDS)) {
                status["prop"] = "timeout"
            } else if (running.exitValue() != 0) {
                status["prop"] = "exit-" + running.exitValue()
            } else {
                val pattern = Regex("""^\[([^]]+)]\s*:\s*\[(.*)]$""")
                file.useLines { lines ->
                    lines.forEach { line ->
                        val match = pattern.matchEntire(line) ?: return@forEach
                        val key = match.groupValues[1]
                        if (isCandidate(key)) values["prop/" + key] = clean(match.groupValues[2])
                    }
                }
                status["prop"] = "ok"
            }
        } catch (e: Exception) {
            status["prop"] = "unavailable(" + e.javaClass.simpleName + ")"
        } finally {
            process?.destroyForcibly()
            output?.delete()
        }
        return MarkerSnapshot(values, status)
    }

    private fun log(message: String) = DiagnosticLog.append(context, "ILLUMINATION", message)

    private fun clean(value: String): String = value.replace('\n', ' ').replace('\r', ' ').take(200)

    private fun isCandidate(key: String): Boolean {
        val normalized = key.lowercase(Locale.ROOT)
        return CANDIDATE_TERMS.any { normalized.contains(it) } ||
            normalized.split('.', '_', '-').any { it in setOf("ill", "illum", "dim") }
    }

    companion object {
        val VALID_MARKERS = setOf("LIGHTS_OFF", "POSITION_LIGHTS", "LOW_BEAM")
        private val CANDIDATE_TERMS = listOf(
            "illumination", "illumin", "brightness", "backlight", "dimmer", "dimming",
            "night", "daymode", "day_mode", "headlight", "head_light", "lamp", "car_mode"
        )
    }
}
