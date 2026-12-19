package com.igloo.blindpenguincoder.core.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FocusRequestersTest {
    @get:Rule
    val rule = createComposeRule(tvTestConfig)

    @Test
    fun rejectedAndDetachedRequestsAllowFallback() {
        val captured = FocusRequester()
        val other = FocusRequester()
        rule.setContent {
            Box(Modifier.fillMaxSize().focusRequester(captured).focusable())
            Box(Modifier.fillMaxSize().focusRequester(other).focusable())
        }
        rule.runOnIdle {
            assertTrue(captured.requestFocusSafely())
            assertTrue(captured.captureFocus())
            assertFalse(other.requestFocusSafely())
            assertFalse(FocusRequester().requestFocusSafely())
            assertTrue(captured.freeFocus())
            assertTrue(other.requestFocusSafely())
        }
    }
}
