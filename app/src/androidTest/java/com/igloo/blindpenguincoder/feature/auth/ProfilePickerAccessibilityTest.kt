package com.igloo.blindpenguincoder.feature.auth

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.awaitContentDescription
import com.igloo.blindpenguincoder.core.ui.ANNOUNCED_FOCUS_WAIT_MS
import com.igloo.blindpenguincoder.iglooApp
import com.igloo.blindpenguincoder.seedInactiveProfiles
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testUser
import com.igloo.blindpenguincoder.tvTestConfig
import java.net.ServerSocket
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfilePickerAccessibilityTest {

    @get:Rule
    val composeRule = createComposeRule(tvTestConfig)

    // The tiles are disabled meanwhile, so the identity block gets their focus.
    @Test
    fun changeServerIsReachedDuringASignInAndKeepsFocusWhenItFails() {
        // Never answers, until closing it fails the request.
        ServerSocket(0).use { server ->
            seedInactiveProfiles("http://127.0.0.1:${server.localPort}/api", testUser(1, "Ana"), testUser(2, "Jose"))
            val sessionManager = iglooApp().container.sessionManager
            runBlocking { sessionManager.restore() }
            val state = sessionManager.state.value as AppAuthState.ChooseProfile
            val viewModel = ProfilePickerViewModel(sessionManager)
            composeRule.setIglooContent {
                ProfilePickerScreen(viewModel, state, spokenAccessibilityEnabled = true)
            }
            composeRule.waitForIdle()
            composeRule.mainClock.advanceTimeBy(ANNOUNCED_FOCUS_WAIT_MS + HEADLINE_STOP_WAIT_MS + 100L)
            val identity = composeRule.onNodeWithContentDescription("Who's watching?. ${state.serverAddress.origin}")
            val changeServer = composeRule.onNodeWithContentDescription("Change server address")

            composeRule.onNodeWithContentDescription("Jose").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionCenter) }
            composeRule.awaitContentDescription("Signing in as Jose")
            identity.assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
            changeServer.assertIsFocused()
            identity.requestFocus()
            identity.performKeyInput { pressKey(Key.DirectionDown) }
            changeServer.assertIsFocused()

            server.close()
            composeRule.awaitContentDescription("Jose")
            composeRule.waitForIdle()
            changeServer.assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
            composeRule.onNodeWithContentDescription("Jose").assertIsFocused()
        }
    }
}
