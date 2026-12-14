package io.github.coki83.carservice

import io.github.coki83.carservice.obd.DtcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcParserTest {

    private fun codes(raw: String, service: Int = 3) = DtcParser.parse(raw, service).map { it.code }

    @Test fun decodesLetters() {
        assertEquals("P0133", DtcParser.decode(0x01, 0x33))
        assertEquals("C0123", DtcParser.decode(0x41, 0x23))
        assertEquals("B2A01", DtcParser.decode(0xAA, 0x01))
        assertEquals("U0100", DtcParser.decode(0xC1, 0x00))
    }

    @Test fun olderProtocolPaddedLine() {
        assertEquals(listOf("P0401", "P0300"), codes("SEARCHING...\r43 04 01 03 00 00 00\r\r"))
    }

    @Test fun olderProtocolSeveralLines() {
        assertEquals(listOf("P0401", "P0300", "P0171", "P0420"), codes("43040103000171\r43042000000000\r"))
    }

    @Test fun canSingleFrame() {
        assertEquals(listOf("P0401", "P242F"), codes("43 02 04 01 24 2F\r"))
    }

    @Test fun canNoCodes() {
        assertEquals(emptyList<String>(), codes("43 00\r"))
    }

    @Test fun canMultiFrame() {
        val raw = "00A\r0: 43 04 01 33 02 21\r1: 03 00 04 01 00 00 00\r"
        assertEquals(listOf("P0133", "P0221", "P0300", "P0401"), codes(raw))
    }

    @Test fun twoEcusAndDuplicates() {
        assertEquals(listOf("P0401", "P0700"), codes("43 01 04 01\r43 02 07 00 04 01\r"))
    }

    @Test fun pendingService() {
        assertEquals(listOf("P0299"), codes("47 01 02 99\r", service = 7))
        assertEquals(emptyList<String>(), codes("43 01 02 99\r", service = 7))
    }

    @Test fun noData() {
        assertEquals(emptyList<String>(), codes("NO DATA\r"))
        assertTrue(DtcParser.noData("NO DATA"))
    }

    @Test fun clearConfirmation() {
        assertTrue(DtcParser.clearedOk("44\r"))
        assertTrue(DtcParser.clearedOk("SEARCHING...\r44\r"))
        assertFalse(DtcParser.clearedOk("NO DATA\r"))
        assertFalse(DtcParser.clearedOk("?\r"))
    }
}
