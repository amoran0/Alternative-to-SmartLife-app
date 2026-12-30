package com.home.lights

import java.nio.ByteBuffer

/**
 * Tuya Beacon Mesh "P2": encrypted 26-byte frames carried inside a Bluetooth LE advertisement.
 *
 *     header(1) | sender(2) | node(2) | counter(2) | type(1) | CRC-8 of the payload(1)
 *     | XXTEA(payload, local key) xor mesh key (16) | CRC-8 of the frame before the xor (1)
 *
 * The local key belongs to one bulb. The mesh key is shared by every bulb in the same Tuya home.
 */
object P2 {
    const val FRAME_SIZE = 26
    private const val EVERYONE = 0xFFFF
    private const val DELTA = 0x9E3779B9.toInt()

    // ---- Primitives ----

    /** CRC-8, polynomial 0x07, initial value 0. */
    fun crc(data: ByteArray): Int {
        var c = 0
        for (b in data) {
            c = c xor (b.toInt() and 0xFF)
            repeat(8) { c = if (c and 0x80 != 0) ((c shl 1) xor 7) and 0xFF else (c shl 1) and 0xFF }
        }
        return c
    }

    private fun words(d: ByteArray) = IntArray(4).also { ByteBuffer.wrap(d).asIntBuffer().get(it) }
    private fun bytes(v: IntArray): ByteArray = ByteBuffer.allocate(16).apply { asIntBuffer().put(v) }.array()
    private fun mix(z: Int, y: Int, s: Int, p: Int, e: Int, k: IntArray) =
        (((z ushr 5) xor (y shl 2)) + ((y ushr 3) xor (z shl 4))) xor ((s xor y) + (k[p xor e] xor z))

    /** XXTEA over one 16-byte block, big-endian words, 19 rounds. */
    fun encrypt(data: ByteArray, key: ByteArray): ByteArray {
        val v = words(data); val k = words(key)
        var s = 0; var z = v[3]
        repeat(19) {
            s += DELTA
            val e = (s ushr 2) and 3
            for (p in 0..3) { v[p] += mix(z, v[(p + 1) and 3], s, p, e, k); z = v[p] }
        }
        return bytes(v)
    }

    fun decrypt(data: ByteArray, key: ByteArray): ByteArray {
        val v = words(data); val k = words(key)
        var s = 19 * DELTA; var y = v[0]
        repeat(19) {
            val e = (s ushr 2) and 3
            for (p in 3 downTo 0) { v[p] -= mix(v[(p + 3) and 3], y, s, p, e, k); y = v[p] }
            s -= DELTA
        }
        return bytes(v)
    }

    private fun xor(a: ByteArray, b: ByteArray) = ByteArray(16) { (a[it].toInt() xor b[it].toInt()).toByte() }
    private fun u16(f: ByteArray, at: Int) = ((f[at].toInt() and 0xFF) shl 8) or (f[at + 1].toInt() and 0xFF)

    /** The two low header bits count mesh hops, so they are left out of the checksum. */
    private fun seal(header: Int, head: ByteArray, cipher: ByteArray) =
        crc(byteArrayOf((header and 0xFC).toByte()) + head + cipher)

    // ---- Frames we send ----

    private fun build(header: Int, type: Int, sender: Int, node: Int, counter: Int,
                      payload: ByteArray, key: ByteArray, meshKey: ByteArray): ByteArray {
        require(payload.size <= 16 && key.size == 16 && meshKey.size == 16)
        val plain = payload.copyOf(16)
        val cipher = encrypt(plain, key)
        val head = ByteBuffer.allocate(8).putShort(sender.toShort()).putShort(node.toShort())
            .putShort(counter.toShort()).put(type.toByte()).put(crc(plain).toByte()).array()
        return byteArrayOf(header.toByte()) + head + xor(cipher, meshKey) + seal(header, head, cipher).toByte()
    }

    /** With [answer], the bulb is asked to report its new state. */
    fun command(sender: Int, node: Int, counter: Int, payload: ByteArray, localKey: ByteArray, meshKey: ByteArray, answer: Boolean = false) =
        build(0x0B, if (answer) 6 else 5, sender, node, counter, payload, localKey, meshKey)

    /** Asks every bulb in the home to answer. It does not change the light. */
    fun ping(sender: Int, counter: Int, meshKey: ByteArray) =
        build(0x13, 1, sender, EVERYONE, counter, byteArrayOf(1), meshKey, meshKey)

    // ---- Frames we hear ----

    /** Something a bulb says: the answer to a ping if [state] is null, or else its state. */
    class Report(val node: Int, val counter: Int, val state: LightState?)

    /** Reads a frame sent by a bulb, or returns null if it is not from this home or says nothing of interest. */
    fun report(f: ByteArray, meshKey: ByteArray): Report? {
        if (f.size != FRAME_SIZE || f[0].toInt() and 0x80 != 0) return null
        if (u16(f, 3) != 0x8000 && u16(f, 3) != 0x8001) return null
        val cipher = xor(f.copyOfRange(9, 25), meshKey)
        if (seal(f[0].toInt(), f.copyOfRange(1, 9), cipher).toByte() != f[25]) return null
        val plain = decrypt(cipher, meshKey)
        if (crc(plain).toByte() != f[8]) return null
        val state = when (f[7].toInt()) {
            2 -> if (plain[0].toInt() == 1) null else return null
            7, 9, 10, 11 -> state(plain)
            else -> return null
        }
        return Report(u16(f, 1), u16(f, 5), state)
    }

    private fun state(payload: ByteArray): LightState {
        var s = LightState()
        var i = 0
        while (i + 1 < payload.size && payload[i].toInt() != 0) {
            val size = payload[i + 1].toInt() and 0x0F
            if (i + 2 + size > payload.size) break
            var v = 0
            for (k in 0 until size) v = (v shl 8) or (payload[i + 2 + k].toInt() and 0xFF)
            when (payload[i].toInt()) {
                1 -> s = s.copy(on = v != 0)
                3 -> s = s.copy(brightness = v.coerceIn(10, 1000))
                4 -> s = s.copy(tone = v.coerceIn(0, 1000))
            }
            i += 2 + size
        }
        return s
    }

    /**
     * An on or off command sent by Smart Life. [meshKey] is what the mesh key has to be if the command
     * was encrypted with the local key we tried, or null if the checksum rules that local key out.
     */
    class Switch(val on: Boolean, val sender: Int, val node: Int, val counter: Int, val meshKey: ByteArray?)

    /**
     * Reads an on/off command without knowing the mesh key. The payload is known in advance, so
     * encrypting it with the local key and xoring the result with the frame leaves the mesh key.
     */
    fun switchCommand(f: ByteArray, localKey: ByteArray): Switch? {
        if (f.size != FRAME_SIZE || f[0].toInt() and 0x80 != 0) return null
        val node = u16(f, 3)
        if (f[7].toInt() !in 5..6 || node !in 1..0x7FFF) return null
        for (on in listOf(true, false)) {
            val plain = power(on).copyOf(16)
            if (crc(plain).toByte() != f[8]) continue
            val cipher = encrypt(plain, localKey)
            val fits = seal(f[0].toInt(), f.copyOfRange(1, 9), cipher).toByte() == f[25]
            return Switch(on, u16(f, 1), node, u16(f, 5), if (fits) xor(f.copyOfRange(9, 25), cipher) else null)
        }
        return null
    }

    // ---- Payloads: Tuya data points as id, type and length, value ----

    private fun flag(id: Int, v: Boolean) = byteArrayOf(id.toByte(), 0x11, if (v) 1 else 0)
    private fun number(id: Int, v: Int) = byteArrayOf(id.toByte(), 0x24) + ByteBuffer.allocate(4).putInt(v).array()
    private val whiteMode = byteArrayOf(2, 0x41, 0)

    private fun power(on: Boolean) = flag(1, on)

    /** The order that leads to [s]. Only what is mentioned is sent, to disturb the light as little as possible. */
    fun payload(s: LightState): ByteArray {
        if (s.on == false) return power(false)
        var p = if (s.on == true) power(true) else ByteArray(0)
        // Switching on without a tone also leaves any color set from another app
        if (s.on == true && s.tone == null) p += whiteMode
        if (s.brightness != null) p += number(3, s.brightness)
        if (s.tone != null) p += number(4, s.tone)
        return p
    }
}
