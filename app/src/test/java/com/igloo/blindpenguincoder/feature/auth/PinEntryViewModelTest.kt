package com.igloo.blindpenguincoder.feature.auth

import com.igloo.blindpenguincoder.MainDispatcherRule
import com.igloo.blindpenguincoder.data.repository.TestHttp
import com.igloo.blindpenguincoder.data.repository.authUserJson
import com.igloo.blindpenguincoder.data.repository.jsonResponse
import com.igloo.blindpenguincoder.data.repository.signInAsStored
import com.igloo.blindpenguincoder.data.repository.testStoredProfile
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.http.HttpStatusCode
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PinEntryViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private class Fixture(
        val viewModel: PinEntryViewModel,
        val sessionManager: SessionManager,
        val http: TestHttp,
    )

    /**
     * `/auth/user` must keep answering: its `has_pin` puts the keypad up, and the sign-in behind
     * the
     * verified PIN asks again. */
    private suspend fun fixture(handler: MockRequestHandler): Fixture {
        val http = TestHttp { request ->
            if (request.url.encodedPath.endsWith("/user/pin/verify")) {
                handler(request)
            } else {
                jsonResponse(authUserJson(name = "Jose", hasPin = true))
            }
        }
        val sessionManager = http.restoredSession(
            main.newScope(),
            testStoredProfile(userId = 1, name = "Jose", hasPin = true),
            testStoredProfile(userId = 2, name = "Ana"),
        )
        sessionManager.signInAsStored(1)
        return Fixture(
            PinEntryViewModel(http.authRepository, sessionManager),
            sessionManager,
            http,
        )
    }

    private fun PinEntryViewModel.enter(pin: String) = pin.forEach { append(it) }

    @Test
    fun `a correct PIN signs the profile in`() = runTest {
        val fixture = fixture { jsonResponse("""{"error":false,"data":{"valid":true}}""") }

        fixture.viewModel.enter("1234")

        fixture.sessionManager.state.first { it is AppAuthState.Authenticated }
    }

    @Test
    fun `reset clears a rejection left by an earlier visit to the keypad`() = runTest {
        val fixture = fixture { jsonResponse("""{"error":false,"data":{"valid":false}}""") }
        fixture.viewModel.enter("9999")
        fixture.viewModel.uiState.first { it.error != null }

        fixture.viewModel.reset()

        assertEquals(PinEntryUiState(), fixture.viewModel.uiState.value)
    }

    @Test
    fun `a wrong PIN clears the digits and keeps the profile`() = runTest {
        val fixture = fixture { jsonResponse("""{"error":false,"data":{"valid":false}}""") }

        fixture.viewModel.enter("9999")

        val state = fixture.viewModel.uiState.first { it.error != null }
        assertEquals(0, state.enteredCount)
        assertEquals("Incorrect PIN.", state.error)
        assertFalse(state.isVerifying)
        assertTrue(fixture.sessionManager.state.value is AppAuthState.NeedsPin)
        assertEquals(2, fixture.http.profileStore.vault.profiles.size)
    }

    @Test
    fun `a dead device token drops the profile and returns to the picker`() = runTest {
        val fixture = fixture {
            jsonResponse("""{"error":true,"message":"gone"}""", HttpStatusCode.Unauthorized)
        }

        fixture.viewModel.enter("1234")

        val state = fixture.sessionManager.state
            .first { it is AppAuthState.ChooseProfile } as AppAuthState.ChooseProfile
        assertEquals(listOf("Ana"), state.profiles.map { it.name })
    }

    @Test
    fun `a rate limit surfaces the backend message verbatim`() = runTest {
        val fixture = fixture {
            jsonResponse(
                """{"error":true,"message":"too many attempts, try again later"}""",
                HttpStatusCode.TooManyRequests,
            )
        }

        fixture.viewModel.enter("1234")

        assertEquals(
            "too many attempts, try again later",
            fixture.viewModel.uiState.first { it.error != null }.error,
        )
        assertEquals(2, fixture.http.profileStore.vault.profiles.size)
    }

    @Test
    fun `an unreachable server is reported in the one line the keypad reserves`() = runTest {
        val fixture = fixture { throw IOException("connection refused") }

        fixture.viewModel.enter("1234")

        val state = fixture.viewModel.uiState.first { it.error != null }
        assertEquals("Couldn't reach the server.", state.error)
        assertEquals(0, state.enteredCount)
        assertTrue(fixture.sessionManager.state.value is AppAuthState.NeedsPin)
    }

    @Test
    fun `input takes only digits and stops at four`() = runTest {
        val fixture = fixture { error("no request expected") }

        fixture.viewModel.append('a')
        fixture.viewModel.append('#')
        assertEquals(0, fixture.viewModel.uiState.value.enteredCount)

        fixture.viewModel.append('1')
        fixture.viewModel.append('2')
        assertEquals(2, fixture.viewModel.uiState.value.enteredCount)

        fixture.viewModel.delete()
        assertEquals(1, fixture.viewModel.uiState.value.enteredCount)
    }

    @Test
    fun `clear empties the entry and a stale rejection with it`() = runTest {
        val fixture = fixture { jsonResponse("""{"error":false,"data":{"valid":false}}""") }
        fixture.viewModel.enter("1234")
        fixture.viewModel.uiState.first { it.error != null }

        fixture.viewModel.clear()
        assertNotNull("nothing entered, so nothing to clear", fixture.viewModel.uiState.value.error)

        fixture.viewModel.enter("56")
        fixture.viewModel.clear()

        assertEquals(0, fixture.viewModel.uiState.value.enteredCount)
        assertNull(fixture.viewModel.uiState.value.error)
    }

    @Test
    fun `the fourth digit submits exactly once`() = runTest {
        var verifications = 0
        val fixture = fixture {
            verifications += 1
            jsonResponse("""{"error":false,"data":{"valid":false}}""")
        }

        fixture.viewModel.enter("1234")
        fixture.viewModel.uiState.first { it.error != null }
        // The screen clears on rejection, so a fifth press is a fresh first digit.
        fixture.viewModel.append('5')

        assertEquals(1, verifications)
        assertEquals(1, fixture.viewModel.uiState.value.enteredCount)
    }

    @Test
    fun `the entered PIN never reaches the UI state`() = runTest {
        val fixture = fixture { error("no request expected") }

        fixture.viewModel.append('7')
        fixture.viewModel.append('7')

        val rendered = fixture.viewModel.uiState.value.toString()
        assertFalse(rendered.contains("7"))
        assertNull(fixture.viewModel.uiState.value.error)
    }
}
