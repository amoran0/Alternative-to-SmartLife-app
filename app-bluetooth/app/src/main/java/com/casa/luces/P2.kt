package com.casa.luces

import java.nio.ByteBuffer

/** Mensajes Tuya Beacon Mesh "P2": 26 bytes cifrados que viajan en un anuncio Bluetooth. */
object P2 {
    const val TODAS = 0xFFFF
    private const val DELTA = 0x9E3779B9.toInt()

    fun crc(d: ByteArray): Int {
        var c = 0
        for (b in d) {
            c = c xor (b.toInt() and 0xFF)
            repeat(8) { c = if (c and 0x80 != 0) ((c shl 1) xor 7) and 0xFF else (c shl 1) and 0xFF }
        }
        return c
    }

    private fun words(d: ByteArray) = IntArray(4).also { ByteBuffer.wrap(d).asIntBuffer().get(it) }
    private fun bytes(v: IntArray): ByteArray = ByteBuffer.allocate(16).apply { asIntBuffer().put(v) }.array()
    private fun mx(z: Int, y: Int, s: Int, p: Int, e: Int, k: IntArray) =
        (((z ushr 5) xor (y shl 2)) + ((y ushr 3) xor (z shl 4))) xor ((s xor y) + (k[p xor e] xor z))

    fun encrypt(data: ByteArray, key: ByteArray): ByteArray {
        val v = words(data); val k = words(key)
        var s = 0; var z = v[3]
        repeat(19) {
            s += DELTA
            val e = (s ushr 2) and 3
            for (p in 0..3) { v[p] += mx(z, v[(p + 1) and 3], s, p, e, k); z = v[p] }
        }
        return bytes(v)
    }

    fun decrypt(data: ByteArray, key: ByteArray): ByteArray {
        val v = words(data); val k = words(key)
        var s = 19 * DELTA; var y = v[0]
        repeat(19) {
            val e = (s ushr 2) and 3
            for (p in 3 downTo 0) { v[p] -= mx(v[(p + 3) and 3], y, s, p, e, k); y = v[p] }
            s -= DELTA
        }
        return bytes(v)
    }

    private fun build(hdr: Int, sub: Int, src: Int, node: Int, sn: Int, payload: ByteArray, key: ByteArray, casa: ByteArray): ByteArray {
        require(payload.size <= 16 && key.size == 16 && casa.size == 16)
        val plain = payload.copyOf(16)
        val c = encrypt(plain, key)
        val head = ByteBuffer.allocate(8).putShort(src.toShort()).putShort(node.toShort()).putShort(sn.toShort())
            .put(sub.toByte()).put(crc(plain).toByte()).array()
        val seal = crc(byteArrayOf((hdr and 0xFC).toByte()) + head + c)
        return byteArrayOf(hdr.toByte()) + head + xor(c, casa) + seal.toByte()
    }

    private fun xor(a: ByteArray, b: ByteArray) = ByteArray(16) { (a[it].toInt() xor b[it].toInt()).toByte() }

    fun orden(src: Int, node: Int, sn: Int, payload: ByteArray, key: ByteArray, casa: ByteArray) =
        build(0x0B, 5, src, node, sn, payload, key, casa)

    /** Pregunta a todas las bombillas de la casa si están ahí. No cambia la luz. */
    fun preguntar(src: Int, sn: Int, casa: ByteArray) = build(0x13, 1, src, TODAS, sn, byteArrayOf(1), casa, casa)

    /** Mensaje que manda una bombilla. Devuelve su número, o null si no es de esta casa. */
    class Respuesta(val nodo: Int, val sub: Int, val datos: ByteArray)

    fun leer(f: ByteArray, casa: ByteArray): Respuesta? {
        if (f.size != 26 || f[0].toInt() and 0x80 != 0) return null
        val destino = ((f[3].toInt() and 0xFF) shl 8) or (f[4].toInt() and 0xFF)
        if (destino != 0x8000 && destino != 0x8001) return null
        val c = xor(f.copyOfRange(9, 25), casa)
        if (crc(byteArrayOf((f[0].toInt() and 0xFC).toByte()) + f.copyOfRange(1, 9) + c).toByte() != f[25]) return null
        val plain = decrypt(c, casa)
        if (crc(plain).toByte() != f[8]) return null
        return Respuesta(((f[1].toInt() and 0xFF) shl 8) or (f[2].toInt() and 0xFF), f[7].toInt() and 0xFF, plain)
    }

    // ---- Contenido de las órdenes ----
    private fun si(id: Int, v: Boolean) = byteArrayOf(id.toByte(), 0x11, if (v) 1 else 0)
    private fun num(id: Int, v: Int) = byteArrayOf(id.toByte(), 0x24) + ByteBuffer.allocate(4).putInt(v).array()
    private val blanco = byteArrayOf(2, 0x41, 0)

    fun apagar() = si(1, false)
    /** Enciende en blanco con ese brillo (10-1000); así también sale de cualquier color anterior. */
    fun encender(brillo: Int) = si(1, true) + blanco + num(3, brillo)
    /** Brillo 10-1000 y tono 0 (cálido) a 1000 (frío). */
    fun ajustar(brillo: Int, tono: Int) = si(1, true) + num(3, brillo) + num(4, tono)
}
