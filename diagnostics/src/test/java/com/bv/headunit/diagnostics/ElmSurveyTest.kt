package com.bv.headunit.diagnostics

import org.junit.Assert.*
import org.junit.Test

class ElmSurveyTest {
    @Test fun mergesBitmapsAndIgnoresEchoAndErrors() {
        val raw = "0100\rSEARCHING...\r41 00 80 10 00 01\r410040000000\rNO DATA\r>"
        assertEquals(setOf(1, 2, 12, 32), ElmSurvey.supported(raw, 0))
        assertEquals(setOf(33, 64), ElmSurvey.supported("41 20 80 00 00 01", 32))
        assertTrue(ElmSurvey.supported("4100FF00\r?", 0).isEmpty())
    }

    @Test fun refusesMalformedOrNonPositiveResponses() {
        assertTrue(ElmSurvey.payloads("010C\rNO DATA\r7F 01 12\r410CZZ\r410C0\r>", 0x0C).isEmpty())
        assertEquals(listOf(listOf(0x1A, 0xF8)), ElmSurvey.payloads("41 0C 1A F8\r>", 0x0C))
    }

    @Test fun decodesKnownTelemetry() {
        assertEquals("RPM: 1726.00 rpm", ElmSurvey.description(0x0C, listOf(0x1A, 0xF8)))
        assertEquals("Refrigerante: 90 °C", ElmSurvey.description(0x05, listOf(130)))
        assertEquals("Velocidad: 87 km/h", ElmSurvey.description(0x0D, listOf(87)))
        assertNull(ElmSurvey.description(0x0C, listOf(1)))
    }

    private class Fake(private val mask: String) : ElmTransport {
        val sent = mutableListOf<String>()
        override fun open() {}
        override fun close() {}
        override fun command(value: String, timeoutMs: Long): String {
            sent.add(value)
            return when(value) {
                "0100" -> mask
                "010C" -> "41 0C 1A F8"
                "010D" -> "41 0D 57"
                "ATI", "ATZ" -> "ELM327"
                else -> "OK"
            }
        }
    }

    @Test fun surveysOnlyAdvertisedPidsAndRepeatsTelemetry() {
        val fake = Fake("41 00 00 18 00 00")
        val output = mutableListOf<String>()
        ElmSurvey.run(fake) { output.add(it) }
        assertEquals(setOf("0100", "010C", "010D"), fake.sent.filter { it.startsWith("01") }.toSet())
        assertEquals(4, fake.sent.count { it == "010C" })
        assertTrue(output.any { it.contains("anunciados=2; probados=2; con respuesta=2") })
        assertFalse(fake.sent.any { it.startsWith("04") || it.startsWith("09") })
    }

    @Test fun stopsWhenThereIsNoValidVehicleBitmap() {
        val fake = Fake("NO DATA")
        ElmSurvey.run(fake) {}
        assertEquals(listOf("0100"), fake.sent.filter { it.startsWith("01") })
    }
}
