package com.igloo.blindpenguincoder

import androidx.test.platform.app.InstrumentationRegistry
import com.igloo.blindpenguincoder.data.model.AuthUser
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

internal fun iglooApp(): IglooApplication =
    InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as IglooApplication

internal fun clearStoredSetup() {
    val app = iglooApp()
    runBlocking {
        app.container.serverSettingsStore.clear()
        app.container.profileRepository.clearAll()
    }
    app.container.serverUrlProvider.set(null)
}

internal fun seedPinProtectedProfile(apiBaseUrl: String) =
    seedInactiveProfiles(apiBaseUrl, testUser(1, "Jose", hasPin = true))

// Committing a sign-in is pure vault work, so this seeds real profiles without a server. The last
// user is the most recently used.
internal fun seedInactiveProfiles(apiBaseUrl: String, vararg users: AuthUser) {
    val app = iglooApp()
    runBlocking {
        app.container.serverSettingsStore.save(apiBaseUrl)
        app.container.profileRepository.clearAll()
        users.forEachIndexed { index, user ->
            // Distinct wall-clock stamps, so "most recently used" is unambiguous.
            if (index > 0) delay(2)
            app.container.profileRepository.setPending("igd_${user.name.lowercase()}")
            app.container.profileRepository.commitSignIn(user)
        }
        app.container.profileRepository.deactivate()
    }
    app.container.serverUrlProvider.set(null)
}

internal fun testUser(id: Long, name: String, hasPin: Boolean = false) =
    AuthUser(id = id, name = name, isAdmin = false, avatar = null, hasPin = hasPin)
