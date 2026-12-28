package com.bv.headunit.diagnostics

import java.util.Locale

/** Strict, read-only standard OBD-II survey over a selected ELM serial transport. */
internal interface ElmTransport : AutoCloseable {
    fun open()
    fun command(value: String, timeoutMs: Long): String
    override fun close()
}

internal object ElmSurvey {
    private val rangeMarkers = (0..0xE0 step 0x20).toSet()

    // Headers must be off. Reject echoes, errors, and malformed or ambiguous lines.
    internal fun payloads(response: String, pid: Int): List<List<Int>> {
        val prefix = "41%02X".format(Locale.US, pid)
        return response.lineSequence().map { line ->
            line.trim().uppercase(Locale.US).removePrefix("SEARCHING...").replace(Regex("\\s"), "")
                .removeSuffix(">")
        }.filter { it.startsWith(prefix) && it.length >= 6 && it.length % 2 == 0 &&
            it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
            .map { it.drop(4).chunked(2).map { b -> b.toInt(16) } }.distinct().toList()
    }

    internal fun supported(response: String, base: Int): Set<Int> {
        val pids = sortedSetOf<Int>()
        for (mask in payloads(response, base).filter { it.size == 4 }) {
            for (bit in 0 until 32) {
                val pid = base + bit + 1
                if (pid <= 255 && mask[bit / 8] and (0x80 shr (bit % 8)) != 0) pids.add(pid)
            }
        }
        return pids
    }

    internal fun description(pid: Int, data: List<Int>): String? {
        if (data.isEmpty()) return null
        val a = data[0]
        val ab = if (data.size >= 2) a * 256 + data[1] else null
        fun format(value: Double, unit: String) = "%.2f %s".format(Locale.US, value, unit)
        return when (pid) {
            0x04 -> "Carga: " + format(a * 100.0 / 255, "%")
            0x05 -> "Refrigerante: ${a - 40} °C"
            0x06, 0x07, 0x08, 0x09 -> "Ajuste combustible: " + format((a - 128) * 100.0 / 128, "%")
            0x0A -> "Presión combustible: ${a * 3} kPa"
            0x0B -> "MAP: $a kPa"
            0x0C -> ab?.let { "RPM: " + format(it / 4.0, "rpm") }
            0x0D -> "Velocidad: $a km/h"
            0x0E -> "Avance encendido: " + format(a / 2.0 - 64, "°")
            0x0F -> "Temperatura admisión: ${a - 40} °C"
            0x10 -> ab?.let { "MAF: " + format(it / 100.0, "g/s") }
            0x11 -> "Mariposa: " + format(a * 100.0 / 255, "%")
            0x1F -> ab?.let { "Tiempo motor: $it s" }
            0x21 -> ab?.let { "Distancia con MIL: $it km" }
            0x2F -> "Nivel combustible: " + format(a * 100.0 / 255, "%")
            0x31 -> ab?.let { "Distancia desde borrado DTC: $it km" }
            0x33 -> "Presión barométrica: $a kPa"
            0x42 -> ab?.let { "Voltaje módulo ECU: " + format(it / 1000.0, "V") }
            0x46 -> "Temperatura ambiente: ${a - 40} °C"
            0x5C -> "Temperatura aceite: ${a - 40} °C"
            0x5E -> ab?.let { "Caudal combustible: " + format(it * 0.05, "L/h") }
            else -> null
        }
    }

    private fun valid(pid: Int, data: List<Int>): Boolean {
        // Common telemetry fields require their actual length, not just a positive prefix.
        val expected = when (pid) {
            0x04, 0x05, 0x06, 0x07, 0x08, 0x09, 0x0A, 0x0B, 0x0D, 0x0E,
            0x0F, 0x11, 0x2F, 0x33, 0x46, 0x5C -> 1
            0x0C, 0x10, 0x1F, 0x21, 0x31, 0x42, 0x5E -> 2
            0x01 -> 4
            else -> null
        }
        return if (expected != null) data.size == expected else data.isNotEmpty()
    }

    fun run(transport: ElmTransport, log: (String) -> Unit) {
        val start = System.nanoTime()
        fun elapsed() = (System.nanoTime() - start) / 1_000_000L
        fun query(cmd: String, timeout: Long = 4000L): Pair<String, Long> {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            // Fixed adapter configuration + mode 01 only: no arbitrary ECU commands.
            require(cmd in setOf("ATZ", "ATI", "ATE0", "ATL0", "ATS1", "ATH0", "ATSP0", "ATDP", "ATDPN", "ATRV") ||
                cmd.matches(Regex("01[0-9A-F]{2}")))
            val begin = System.nanoTime()
            val raw = transport.command(cmd, timeout)
            val ms = (System.nanoTime() - begin) / 1_000_000L
            log("$cmd [$ms ms] ${raw.trim().replace(Regex("[\\r\\n]+"), " | ").take(600)}")
            return raw to ms
        }

        transport.open()
        log("Transporte conectado. Inicialización del adaptador ELM (sin modificar la ECU).")
        query("ATZ", 7000)
        query("ATI")
        for (cmd in listOf("ATE0", "ATL0", "ATS1", "ATH0", "ATSP0")) {
            val reply = query(cmd).first
            if (!reply.uppercase(Locale.US).contains("OK")) {
                log("El adaptador no confirmó $cmd; se detiene para evitar interpretar datos incorrectos.")
                return
            }
        }
        query("ATRV") // voltage measured by adapter, not necessarily ECU voltage.
        val announced = sortedSetOf<Int>()
        var base = 0
        while (base <= 0xE0) {
            val raw = query("01%02X".format(Locale.US, base), if (base == 0) 15_000 else 5000).first
            val masks = payloads(raw, base).filter { it.size == 4 }
            if (masks.isEmpty()) {
                log("Sin bitmap válido para 01%02X; no se sondearán rangos no anunciados.".format(Locale.US, base))
                if (base == 0) return
                break
            }
            val pids = supported(raw, base)
            announced.addAll(pids)
            if (base + 32 !in pids) break
            base += 32
        }
        query("ATDP")
        query("ATDPN")
        val wanted = announced.filterNot { it in rangeMarkers }
        log("PIDs anunciados (${wanted.size}): " + wanted.joinToString(" ") { "%02X".format(Locale.US, it) })
        val answered = mutableSetOf<Int>()
        val unanswered = mutableSetOf<Int>()
        val tested = mutableSetOf<Int>()
        fun measure(pid: Int): Long? {
            val (raw, ms) = query("01%02X".format(Locale.US, pid))
            val frames = payloads(raw, pid).filter { valid(pid, it) }
            if (frames.isEmpty()) {
                unanswered.add(pid)
                log("PID %02X: sin respuesta positiva válida".format(Locale.US, pid))
                return null
            }
            answered.add(pid)
            if (frames.size > 1) log("  Varias respuestas distintas; no se asigna una ECU sin cabeceras.")
            for (frame in frames) description(pid, frame)?.let { log("  $it") }
            return ms
        }
        // Prioritize common telemetry before remaining advertised PIDs.
        val priority = listOf(0x0C,0x0D,0x05,0x04,0x0F,0x10,0x11,0x2F,0x42,0x5C,0x5E,0x0B)
        val ordered = (priority.filter { it in wanted } + wanted).distinct()
        for (pid in ordered) {
            if (elapsed() > 135_000L) break
            tested.add(pid)
            measure(pid)
        }
        val sampled = priority.filter { it in answered }.take(5)
        val times = mutableListOf<Long>()
        var attempts = 0
        val repeatStart = elapsed()
        repeat(3) {
            for (pid in sampled) {
                if (elapsed() > 150_000L) break
                attempts++
                measure(pid)?.let { times.add(it) }
            }
        }
        log("RESUMEN anunciados=${wanted.size}; probados=${tested.size}; con respuesta=${answered.size}; con algún fallo=${unanswered.size}")
        log("Respondieron: " + answered.sorted().joinToString(" ") { "%02X".format(Locale.US, it) })
        log("Con algún fallo: " + unanswered.sorted().joinToString(" ") { "%02X".format(Locale.US, it) })
        log("Sin probar: " + wanted.filterNot { it in tested }.joinToString(" ") { "%02X".format(Locale.US, it) })
        if (attempts > 0) log("Repetición: ${times.size}/$attempts válidas; " +
            "mediana=${times.sorted().getOrNull(times.size / 2) ?: "-"} ms; duración=${elapsed() - repeatStart} ms")
        log("Levantamiento terminado. Sin borrado DTC, VIN, servicios propietarios, ni escritura en ECU.")
    }
}
