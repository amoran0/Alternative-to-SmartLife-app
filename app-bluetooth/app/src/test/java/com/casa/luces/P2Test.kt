package com.casa.luces

import org.junit.Assert.*
import org.junit.Test

class P2Test {
    private val key = "0123456789abcdef".toByteArray()
    private val mesh = "0102030405060708090a0b0c0d0e0f10".hexToBytes()

    /** Example published in the specification of AzaOne/tuya-beacon-mesh-p2-controller. */
    @Test fun publishedExample() = assertEquals("0b7df9000512340533ea17c6a573426c642bab6266a6479c3ff6",
        P2.command(0x7DF9, 5, 0x1234, "011101".hexToBytes(), key, mesh).toHex())

    @Test fun payloads() {
        assertEquals("011100", P2.turnOff().toHex())
        assertEquals("0111010241000324000003e8", P2.turnOn(1000).toHex())
        assertEquals("01110103240000000a04240000012c", P2.adjust(10, 300).toHex())
    }

    @Test fun decryptUndoesEncrypt() = repeat(50) { n ->
        val d = ByteArray(16) { (it * 37 + n * 11).toByte() }
        assertArrayEquals(d, P2.decrypt(P2.encrypt(d, key), key))
    }

    /** A bulb's report is accepted; the same report altered, or from another home, is not. */
    @Test fun reports() {
        val report = P2.command(7, 0x8000, 1023, byteArrayOf(1), mesh, mesh)
        assertEquals(7, P2.reportingNode(report, mesh))
        assertNull(P2.reportingNode(report.copyOf().also { it[12] = (it[12] + 1).toByte() }, mesh))
        assertNull(P2.reportingNode(report, key))
        assertNull("a ping is not a report", P2.reportingNode(P2.ping(7, 9, mesh), mesh))
    }

    @Test fun frameInsideAnAdvertisement() {
        val f = P2.command(1, 2, 3, P2.turnOff(), key, mesh)
        val flags = byteArrayOf(2, 1, 6)
        assertArrayEquals(f, Lights.meshFrame(flags + byteArrayOf(27, 3) + f + ByteArray(31)))
        assertNull("too short", Lights.meshFrame(flags + byteArrayOf(27, 3) + f.copyOf(20)))
        assertNull(Lights.meshFrame(ByteArray(62)))
    }
}
