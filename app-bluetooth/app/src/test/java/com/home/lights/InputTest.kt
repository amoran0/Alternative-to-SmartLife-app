package com.home.lights

import org.junit.Assert.*
import org.junit.Test

class InputTest {
    @Test fun localKey() {
        assertEquals("ab'<C(d1234567&~", Input.localKey(" ab'<C(d1234567&~\n"))
        assertNull(Input.localKey("tooshort")); assertNull(Input.localKey("0123456789abcdeñ")); assertNull(Input.localKey(""))
    }

    @Test fun mac() {
        for (s in listOf("aa:bb:cc:00:11:22", "AA-BB-CC-00-11-22", "aabbcc001122", " aabb.cc00.1122 ")) assertEquals("AA:BB:CC:00:11:22", Input.mac(s))
        assertEquals("", Input.mac(" ")); assertNull(Input.mac("aa:bb:cc")); assertNull(Input.mac("gg:bb:cc:00:11:22"))
    }

    @Test fun meshKey() {
        assertEquals("0102030405060708090a0b0c0d0e0f10", Input.meshKey("0102030405060708 090A0B0C0D0E0F10"))
        assertEquals("", Input.meshKey("")); assertNull(Input.meshKey("0102")); assertNull(Input.meshKey("z".repeat(32)))
    }

    @Test fun hex16() {
        assertEquals(7, Input.hex16("0007")); assertEquals(0x8001, Input.hex16("0x8001")); assertEquals(0, Input.hex16(""))
        assertNull(Input.hex16("8001", 0x7FFF)); assertNull(Input.hex16("12345")); assertNull(Input.hex16("0")); assertNull(Input.hex16("xy"))
    }
}
