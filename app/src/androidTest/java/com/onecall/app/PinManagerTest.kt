package com.onecall.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.onecall.app.security.PinManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinManagerTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Before fun reset() = PinManager.resetForTest(ctx)

    @Test fun starterPinUnlocksAndIsFlagged() {
        assertTrue(PinManager.isDefaultPin)
        assertEquals(PinManager.Result.Ok, PinManager.verify("401"))
    }

    @Test fun wrongPinFailsAndLocksOutAfterFive() {
        repeat(4) { assertTrue(PinManager.verify("000") is PinManager.Result.Wrong) }
        assertTrue(PinManager.verify("000") is PinManager.Result.LockedOut)
        assertTrue(PinManager.verify("401") is PinManager.Result.LockedOut)
    }

    @Test fun changePin() {
        assertEquals(PinManager.Result.Ok, PinManager.change("401", "739104"))
        assertFalse(PinManager.isDefaultPin)
        assertTrue(PinManager.verify("401") is PinManager.Result.Wrong)
        assertEquals(PinManager.Result.Ok, PinManager.verify("739104"))
    }

    @Test fun pinIsNotStoredInPlaintext() {
        val prefs = ctx.getSharedPreferences("onecall_pin", android.content.Context.MODE_PRIVATE).all
        assertFalse(prefs.values.any { it.toString().contains("401") && it.toString().length <= 4 })
        assertFalse(prefs.values.any { it.toString() == "401" })
    }
}
