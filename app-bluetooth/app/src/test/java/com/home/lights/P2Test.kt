package com.home.lights

import org.junit.Assert.*
import org.junit.Test

class P2Test {
    private val key = "0123456789abcdef".toByteArray()
    private val mesh = "0102030405060708090a0b0c0d0e0f10".hexToBytes()

    /** Example published in the specification of AzaOne/tuya-beacon-mesh-p2-controller. */
    @Test fun publishedExample() = assertEquals("0b7df9000512340533ea17c6a573426c642bab6266a6479c3ff6",
        P2.command(0x7DF9, 5, 0x1234, "011101".hexToBytes(), key, mesh).toHex())

    @Test fun payloads() {
        assertEquals("011100", P2.payload(LightState(on = false, brightness = 500)).toHex())
        assertEquals("0111010241000324000003e8", P2.payload(LightState(on = true, brightness = 1000)).toHex())
        assertEquals("01110103240000000a04240000012c", P2.payload(LightState(true, 10, 300)).toHex())
        assertEquals("only what changes", "04240000012c", P2.payload(LightState(tone = 300)).toHex())
    }

    @Test fun decryptUndoesEncrypt() = repeat(50) { n ->
        val d = ByteArray(16) { (it * 37 + n * 11).toByte() }
        assertArrayEquals(d, P2.decrypt(P2.encrypt(d, key), key))
    }

    /** A bulb's report is accepted; the same report altered, or from another home, is not. */
    @Test fun reports() {
        val report = fromBulb(7, "0111010324000001f404240000012c")
        val r = P2.report(report, mesh)!!
        assertEquals(7, r.node); assertEquals(1023, r.counter); assertEquals(LightState(true, 500, 300), r.state)
        assertNull(P2.report(report.copyOf().also { it[12] = (it[12] + 1).toByte() }, mesh))
        assertNull(P2.report(report, key))
        assertNull("a ping is not a report", P2.report(P2.ping(7, 9, mesh), mesh))
        assertEquals("other data points are skipped", LightState(on = false), P2.report(fromBulb(7, "02410001110013040000abcd"), mesh)!!.state)
        assertNotNull("damaged lengths do not crash", P2.report(fromBulb(7, "011f"), mesh))
        val pong = P2.report(fromBulb(2, "01"), mesh)!!
        assertEquals(7, pong.node); assertNull(pong.state)
    }

    /** Builds a report the way a bulb does: same frame, with the mesh key in both places and its own type. */
    private fun fromBulb(type: Int, payload: String): ByteArray {
        val f = P2.command(7, 0x8000, 1023, payload.hexToBytes(), mesh, mesh)
        f[7] = type.toByte()
        val cipher = P2.encrypt(payload.hexToBytes().copyOf(16), mesh)
        f[25] = P2.crc(byteArrayOf(0x08) + f.copyOfRange(1, 9) + cipher).toByte()
        return f
    }

    @Test fun frameInsideAnAdvertisement() {
        val f = P2.command(1, 2, 3, "011100".hexToBytes(), key, mesh)
        val flags = byteArrayOf(2, 1, 6)
        assertArrayEquals(f, Lights.meshFrame(flags + byteArrayOf(27, 3) + f + ByteArray(31)))
        assertNull("too short", Lights.meshFrame(flags + byteArrayOf(27, 3) + f.copyOf(20)))
        assertNull(Lights.meshFrame(ByteArray(62)))
    }
}
