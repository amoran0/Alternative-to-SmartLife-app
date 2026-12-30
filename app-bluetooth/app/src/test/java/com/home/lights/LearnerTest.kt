package com.home.lights

import com.home.lights.Learner.Hint
import org.junit.Assert.*
import org.junit.Test

class LearnerTest {
    private val key = "0123456789abcdef".toByteArray()
    private val mesh = "0102030405060708090a0b0c0d0e0f10".hexToBytes()
    private val on = "011101".hexToBytes()
    private val off = "011100".hexToBytes()

    private fun sent(payload: ByteArray, counter: Int, node: Int = 7, k: ByteArray = key) = P2.command(0x1234, node, counter, payload, k, mesh)

    @Test fun firstBulbNeedsOnAndOff() {
        val l = Learner(key)
        assertNull(l.offer(sent(on, 40)))
        assertEquals(Hint.HEARD_ON, l.hint)
        assertNull("the same order again proves nothing", l.offer(sent(on, 42)))
        val f = l.offer(sent(off, 43))!!
        assertEquals(7, f.node); assertEquals(0x1234, f.sender); assertEquals(43, f.counter)
        assertArrayEquals(mesh, f.meshKey)
    }

    @Test fun knownMeshNeedsOneCommand() = assertEquals(9, Learner(key, mesh).offer(sent(on, 5, node = 9))!!.node)

    @Test fun aBulbFromAnotherHomeReplacesTheKnownMeshKey() {
        val l = Learner(key, ByteArray(16) { 9 })
        assertNull(l.offer(sent(on, 1)))
        assertArrayEquals(mesh, l.offer(sent(off, 2))!!.meshKey)
    }

    @Test fun onAndOffForDifferentBulbsAreNotCombined() {
        val l = Learner(key)
        assertNull(l.offer(sent(on, 1, node = 7)))
        assertNull(l.offer(sent(off, 2, node = 8)))
    }

    /** Whatever the wrong key does to the checksums, it must never be accepted and must end in the hint. */
    @Test fun wrongLocalKeyIsNeverAccepted() = repeat(300) { n ->
        val wrong = ByteArray(16) { ('a' + (n * 7 + it * it) % 26).code.toByte() }
        val l = Learner(wrong)
        for (c in 1..12) assertNull(l.offer(sent(if (c % 2 == 0) on else off, n * 20 + c)))
        assertEquals("key $n", Hint.WRONG_KEY, l.hint)
    }

    @Test fun otherOrdersAreIgnored() {
        val l = Learner(key)
        assertNull(l.offer(P2.ping(0x1234, 5, mesh)))
        assertNull(l.offer(P2.command(7, 0x8000, 5, on, mesh, mesh)))
        assertNull(l.offer(ByteArray(26)))
        assertEquals(Hint.LISTENING, l.hint)
    }
}
