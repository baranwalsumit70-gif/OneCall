package com.onecall.app

import com.onecall.app.security.PinHasher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHasherTest {
    @Test fun sameSaltSameHash() {
        val salt = PinHasher.newSalt()
        assertTrue(PinHasher.constantTimeEquals(PinHasher.hash("401", salt, 1000), PinHasher.hash("401", salt, 1000)))
    }

    @Test fun saltChangesHash() {
        assertFalse(PinHasher.constantTimeEquals(
            PinHasher.hash("401", PinHasher.newSalt(), 1000), PinHasher.hash("401", PinHasher.newSalt(), 1000)))
    }

    @Test fun wrongPinDoesNotMatch() {
        val salt = PinHasher.newSalt()
        assertFalse(PinHasher.constantTimeEquals(PinHasher.hash("401", salt, 1000), PinHasher.hash("402", salt, 1000)))
    }

    @Test fun hashIsNotThePin() {
        val h = PinHasher.hash("401", PinHasher.newSalt(), 1000)
        assertEquals(32, h.size)
        assertFalse(String(h, Charsets.ISO_8859_1).contains("401"))
    }

    @Test fun pinFormat() {
        assertTrue(PinHasher.isValidPin("401"))
        assertTrue(PinHasher.isValidPin("739104"))
        assertFalse(PinHasher.isValidPin("12"))
        assertFalse(PinHasher.isValidPin("12a4"))
        assertFalse(PinHasher.isValidPin("1234567890123"))
    }

    @Test fun lockoutGrows() {
        assertEquals(0L, PinHasher.lockoutMs(4))
        assertEquals(30_000L, PinHasher.lockoutMs(5))
        assertEquals(60_000L, PinHasher.lockoutMs(6))
        assertEquals(15 * 60_000L, PinHasher.lockoutMs(50))
    }
}
