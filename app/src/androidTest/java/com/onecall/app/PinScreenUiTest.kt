package com.onecall.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.onecall.app.security.PinManager
import com.onecall.app.ui.screens.PinScreen
import com.onecall.app.ui.theme.OneCallTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinScreenUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun typingPinUnlocks() {
        var entered = ""
        var unlocked = false
        rule.setContent {
            OneCallTheme {
                PinScreen(onUnlocked = { unlocked = true }, verify = { entered = it; if (it == "401") PinManager.Result.Ok else PinManager.Result.Wrong(4) })
            }
        }
        listOf("4", "0", "1", "OK").forEach { rule.onNodeWithText(it).performClick() }
        rule.waitForIdle()
        assertEquals("401", entered)
        assertTrue(unlocked)
    }

    @Test fun wrongPinShowsMessage() {
        rule.setContent { OneCallTheme { PinScreen(onUnlocked = {}, verify = { PinManager.Result.Wrong(4) }) } }
        listOf("1", "2", "3", "OK").forEach { rule.onNodeWithText(it).performClick() }
        rule.onNodeWithText("Wrong PIN").assertExists()
    }
}
