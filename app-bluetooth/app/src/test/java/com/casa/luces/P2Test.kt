package com.casa.luces

import org.junit.Assert.*
import org.junit.Test

class P2Test {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun bin(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val key = "0123456789abcdef".toByteArray()
    private val casa = bin("0102030405060708090a0b0c0d0e0f10")

    /** Ejemplo publicado en la especificación de AzaOne/tuya-beacon-mesh-p2-controller. */
    @Test fun ejemploPublicado() = assertEquals("0b7df9000512340533ea17c6a573426c642bab6266a6479c3ff6",
        hex(P2.orden(0x7DF9, 5, 0x1234, bin("011101"), key, casa)))

    @Test fun contenidoDeLasOrdenes() {
        assertEquals("011100", hex(P2.apagar()))
        assertEquals("0111010241000324000003e8", hex(P2.encender(1000)))
        assertEquals("01110103240000000a04240000012c", hex(P2.ajustar(10, 300)))
    }

    @Test fun descifrarDeshaceElCifrado() = repeat(50) { n ->
        val d = ByteArray(16) { (it * 37 + n * 11).toByte() }
        assertArrayEquals(d, P2.decrypt(P2.encrypt(d, key), key))
    }

    /** Un mensaje de bombilla se lee; el mismo mensaje alterado o de otra casa, no. */
    @Test fun lecturaDeRespuestas() {
        val pregunta = P2.preguntar(0x0007, 9, casa)
        assertNull("va a todas, no al móvil", P2.leer(pregunta, casa))
        // Respuesta: se reconstruye cambiando el destino con la misma función de cifrado
        val r = respuesta(7, casa)
        assertEquals(7, P2.leer(r, casa)!!.nodo); assertEquals(1, P2.leer(r, casa)!!.datos[0].toInt())
        assertNull(P2.leer(r.copyOf().also { it[12] = (it[12] + 1).toByte() }, casa))
        assertNull(P2.leer(r, key))
    }

    private fun respuesta(nodo: Int, casa: ByteArray): ByteArray = P2.orden(nodo, 0x8000, 1023, byteArrayOf(1), casa, casa)
}
