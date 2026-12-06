package com.igloo.blindpenguincoder.feature.auth

import com.igloo.blindpenguincoder.MainDispatcherRule
import com.igloo.blindpenguincoder.data.repository.ProfileRepository
import com.igloo.blindpenguincoder.data.repository.TestHttp
import com.igloo.blindpenguincoder.data.repository.authUserJson
import com.igloo.blindpenguincoder.data.repository.jsonResponse
import com.igloo.blindpenguincoder.data.repository.picker
import com.igloo.blindpenguincoder.data.repository.testStoredProfile
import io.ktor.client.engine.mock.MockRequestHandler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfilePickerViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private class Fixture(val viewModel: ProfilePickerViewModel, val sessionManager: SessionManager)

    private suspend fun fixture(profileCount: Int = 2, handler: MockRequestHandler): Fixture {
        val sessionManager = TestHttp(handler = handler).restoredSession(
            main.newScope(),
            *(1..profileCount).map { testStoredProfile(userId = it.toLong(), name = "User$it") }.toTypedArray(),
        )
        return Fixture(ProfilePickerViewModel(sessionManager), sessionManager)
    }

    @Test
    fun `selecting a profile without a PIN signs it in`() = runTest {
        val fixture = fixture { jsonResponse(authUserJson(id = 1, name = "User1")) }

        fixture.viewModel.select(fixture.sessionManager.picker.profiles.first { it.userId == 1L })

        fixture.sessionManager.state.first { it is AppAuthState.Authenticated }
    }

    @Test
    fun `reset clears a failure left by an earlier visit to the gate`() = runTest {
        val fixture = fixture { throw java.io.IOException("offline") }
        fixture.viewModel.select(fixture.sessionManager.picker.profiles.first())
        assertNotNull(fixture.viewModel.uiState.first { it.error != null }.error)

        fixture.viewModel.reset()

        assertEquals(ProfilePickerUiState(), fixture.viewModel.uiState.value)
    }

    @Test
    fun `a transient failure leaves an error on the picker`() = runTest {
        val fixture = fixture { throw java.io.IOException("offline") }

        fixture.viewModel.select(fixture.sessionManager.picker.profiles.first())

        assertNotNull(fixture.viewModel.uiState.first { it.error != null }.error)
        assertTrue(fixture.sessionManager.state.value is AppAuthState.ChooseProfile)
    }

    @Test
    fun `adding a profile moves to sign-in with a way back`() = runTest {
        val fixture = fixture { error("no request expected") }

        fixture.viewModel.addProfile(profileCount = 2)

        val state = fixture.sessionManager.state.value as AppAuthState.NeedsLogin
        assertTrue(state.canCancel)
    }

    @Test
    fun `a full TV explains itself instead of starting another pairing`() = runTest {
        val fixture = fixture(profileCount = ProfileRepository.MAX_PROFILES) {
            error("no request expected")
        }

        fixture.viewModel.addProfile(profileCount = ProfileRepository.MAX_PROFILES)

        assertTrue(fixture.sessionManager.state.value is AppAuthState.ChooseProfile)
        // Points at the only sign-out the app actually offers — the active profile's, from the
        // nav rail. The picker has no way to sign out a tile.
        assertEquals(
            "This TV holds ${ProfileRepository.MAX_PROFILES} profiles. To add someone else, " +
                "sign in as one of them and use Sign out.",
            fixture.viewModel.uiState.value.error,
        )
    }

    @Test
    fun `changing server leaves the picker for setup`() = runTest {
        val fixture = fixture { error("no request expected") }

        fixture.viewModel.changeServer()

        assertTrue(fixture.sessionManager.state.value is AppAuthState.NeedsServer)
    }
}
