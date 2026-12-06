package com.igloo.blindpenguincoder.feature.auth

import android.os.SystemClock
import com.igloo.blindpenguincoder.core.config.ServerAddress
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.image.ImageCache
import com.igloo.blindpenguincoder.core.network.AuthEventBus
import com.igloo.blindpenguincoder.core.network.NetworkAccess
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.UnrestrictedNetworkAccess
import com.igloo.blindpenguincoder.core.storage.ServerSettingsStore
import com.igloo.blindpenguincoder.data.model.ProfileSummary
import com.igloo.blindpenguincoder.data.repository.AuthRepository
import com.igloo.blindpenguincoder.data.repository.ProfileRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface SignInResult {
    data object Authenticated : SignInResult

    /** The server says this user has a PIN; [AppAuthState.NeedsPin] has been published instead. */
    data object PinRequired : SignInResult

    data object Revoked : SignInResult

    /** The token is still stored, so the caller may retry. */
    data class Failed(val error: AppError) : SignInResult
}

/** One device token belongs to one user; several profiles means several stored tokens. */
class SessionManager(
    private val authRepository: AuthRepository,
    private val profiles: ProfileRepository,
    private val settings: ServerSettingsStore,
    private val serverUrl: ServerUrlProvider,
    authEvents: AuthEventBus,
    private val scope: CoroutineScope,
    private val imageCache: ImageCache,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
    private val networkAccess: NetworkAccess = UnrestrictedNetworkAccess,
) {
    private val _state = MutableStateFlow<AppAuthState>(AppAuthState.Loading)
    val state: StateFlow<AppAuthState> = _state.asStateFlow()

    private val transitionMutex = Mutex()
    private var lastValidatedAt = Long.MIN_VALUE

    init {
        scope.launch {
            authEvents.unauthorized.collect { profileId ->
                profileId?.let { handleSessionRevoked(it) }
            }
        }
    }

    /**
     * Drops to Loading synchronously before `setContent`: this singleton outlives the Activity,
     * and the stale session would otherwise compose and fire user-scoped fetches first.
     */
    fun beginLaunch() {
        _state.value = AppAuthState.Loading
    }

    /**
     * A no-op unless still Loading, so an Activity recreation (font scale, ui mode, locale) resumes
     * the session instead of returning to the keypad (§11.1.2).
     */
    suspend fun restoreOnLaunch() = transitionMutex.withLock {
        if (_state.value !is AppAuthState.Loading) return@withLock
        restoreLocked()
    }

    suspend fun restore() = transitionMutex.withLock { restoreLocked() }

    private suspend fun restoreLocked() {
        val storedUrl = settings.serverUrl.first()
        if (storedUrl == null) {
            _state.value = AppAuthState.NeedsServer(firstRun = true)
            return
        }
        val storedAddress = ServerAddress.fromApiBaseUrl(storedUrl)
        if (storedAddress == null) {
            settings.clear()
            profiles.clearAll()
            serverUrl.set(null)
            _state.value = AppAuthState.NeedsServer()
            return
        }
        serverUrl.set(storedAddress)
        networkAccess.awaitAccess(storedAddress.origin)

        val stored = profiles.load()
        when {
            // Pairing again would mint a second device for one person.
            stored.hasPendingToken -> {
                if (profiles.activatePending()) {
                    finishOrGateLocked(revokedName = null, expectedProfileId = null)
                } else {
                    gateLocked()
                }
            }

            stored.profiles.isEmpty() -> _state.value = AppAuthState.NeedsLogin(storedAddress)

            // Whether there is a PIN is the server's answer, not the stored flag's.
            stored.profiles.size == 1 -> {
                val only = stored.profiles.single()
                if (!profiles.activate(only.userId)) {
                    gateLocked()
                } else {
                    finishOrGateLocked(
                        revokedName = only.name,
                        expectedProfileId = only.userId,
                    )
                }
            }

            else -> _state.value = AppAuthState.ChooseProfile(
                serverAddress = storedAddress,
                profiles = stored.profiles,
                initialFocusUserId = stored.lastActiveUserId,
            )
        }
    }

    /** For paths where the user has just proved who they are, so it never gates on the PIN. */
    suspend fun completeSignIn(): SignInResult = transitionMutex.withLock {
        completeSignInLocked(
            expectedProfileId = profiles.activeProfileId,
            enforcePin = false,
        )
    }

    /**
     * [enforcePin] asks the server, not [ProfileSummary.hasPin], which can be stale: a PIN set or
     * removed elsewhere since pairing would otherwise be skipped or strand the user on the keypad.
     */
    private suspend fun completeSignInLocked(
        expectedProfileId: Long?,
        enforcePin: Boolean,
    ): SignInResult =
        when (val result = authRepository.fetchCurrentUser()) {
            is ApiResult.Success -> {
                val user = result.value
                val address = serverUrl.current.value
                if (address == null) {
                    gateLocked()
                    SignInResult.Failed(AppError.Unexpected("no server address"))
                } else if (enforcePin && user.hasPin) {
                    // The vault's active user must not advance yet, so a kill at the keypad
                    // returns to the gate.
                    _state.value = AppAuthState.NeedsPin(
                        serverAddress = address,
                        profile = ProfileSummary(
                            userId = user.id,
                            name = user.name,
                            avatarUrl = user.avatar,
                            hasPin = true,
                        ),
                    )
                    SignInResult.PinRequired
                } else {
                    val commit = profiles.commitSignIn(user)
                    // A re-pairing leaves the old device registered; tidying it up is best effort.
                    commit.replacedToken?.let { replaced ->
                        scope.launch { authRepository.logout(bearerOverride = replaced) }
                    }
                    lastValidatedAt = elapsed()
                    _state.value = AppAuthState.Authenticated(address, user)
                    SignInResult.Authenticated
                }
            }
            is ApiResult.Failure -> if (result.error == AppError.Unauthorized) {
                forgetExpectedCredentialLocked(expectedProfileId)
                SignInResult.Revoked
            } else {
                SignInResult.Failed(result.error)
            }
        }

    suspend fun signInAs(profile: ProfileSummary): SignInResult = transitionMutex.withLock {
        if (!profiles.activate(profile.userId)) {
            gateLocked()
            return@withLock SignInResult.Revoked
        }
        val result = completeSignInLocked(
            expectedProfileId = profile.userId,
            enforcePin = true,
        )
        // A transient failure keeps the picker up so the tile can simply be retried.
        if (result == SignInResult.Revoked) {
            gateLocked(notice = revokedNotice(profile.name))
        }
        result
    }

    suspend fun onActiveSessionRevoked() {
        handleSessionRevoked(_state.value.signedInProfileId() ?: return)
    }

    private suspend fun handleSessionRevoked(expectedProfileId: Long) =
        transitionMutex.withLock {
            val current = _state.value
            // A slow 401 from an earlier profile must never remove whoever is active now.
            if (current.signedInProfileId() != expectedProfileId) return@withLock
            val activeProfileId = profiles.activeProfileId
            if (activeProfileId != null && activeProfileId != expectedProfileId) return@withLock

            val name = when (current) {
                is AppAuthState.Authenticated -> current.user.name
                is AppAuthState.NeedsPin -> current.profile.name
                else -> return@withLock
            }
            if (activeProfileId == expectedProfileId) profiles.remove(expectedProfileId)
            gateLocked(notice = revokedNotice(name))
        }

    suspend fun revalidateActive() = transitionMutex.withLock {
        val current = _state.value as? AppAuthState.Authenticated ?: return@withLock
        if (elapsed() - lastValidatedAt < REVALIDATE_INTERVAL_MILLIS) return@withLock
        // Not gated on the PIN: a PIN set mid-session must not eject this profile.
        val result = completeSignInLocked(
            expectedProfileId = current.user.id,
            enforcePin = false,
        )
        // An offline TV keeps watching; only an outright rejection ends the session.
        if (result == SignInResult.Revoked) gateLocked(notice = revokedNotice(current.user.name))
    }

    suspend fun addProfile() = transitionMutex.withLock {
        val address = serverUrl.current.value ?: return@withLock
        profiles.clearPending()
        profiles.deactivate()
        _state.value = AppAuthState.NeedsLogin(address, canCancel = true)
    }

    suspend fun cancelAddProfile() = transitionMutex.withLock {
        profiles.clearPending()
        profiles.deactivate()
        gateLocked()
    }

    /**
     * On the application scope: the credential is dropped before the gate is published, so a
     * caller torn down in between would leave the app authenticated with no token, then 401.
     */
    suspend fun switchProfile() = runDetachedTransition {
        profiles.deactivate()
        gateLocked()
    }

    /**
     * Local removal is unconditional: an undelivered revoke must not leave a live credential on a
     * shared TV. A 401 counts as success, since the token is already gone.
     */
    suspend fun logout() {
        val expectedProfileId =
            (_state.value as? AppAuthState.Authenticated)?.user?.id ?: return
        runDetachedTransition { logoutLocked(expectedProfileId) }
    }

    /**
     * UNDISPATCHED makes an uncontended cleanup begin before another UI transition can race ahead;
     * the join stays cancellable without cancelling the work.
     */
    private suspend fun runDetachedTransition(block: suspend () -> Unit) {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            transitionMutex.withLock { block() }
        }.join()
    }

    private suspend fun logoutLocked(expectedProfileId: Long) {
        val current = _state.value as? AppAuthState.Authenticated ?: return
        if (current.user.id != expectedProfileId) return
        val activeProfileId = profiles.activeProfileId
        if (activeProfileId != null && activeProfileId != expectedProfileId) return

        // NonCancellable: persistence is the security boundary and must finish before the network
        // call. The image cache goes too, as Coil keeps this profile's avatar on disk.
        val credential = withContext(NonCancellable) {
            val removed = profiles.remove(expectedProfileId)
            imageCache.clear()
            removed
        }
        val revoked = if (credential == null) {
            true
        } else {
            when (
                val result = authRepository.logout(bearerOverride = credential.token)
            ) {
                is ApiResult.Success -> true
                is ApiResult.Failure -> result.error == AppError.Unauthorized
            }
        }
        gateLocked(notice = if (revoked) null else UNDELIVERED_REVOKE_NOTICE)
    }

    fun onServerChanged(address: ServerAddress) {
        _state.value = AppAuthState.NeedsLogin(address)
    }

    fun requireServerChange() {
        _state.value = AppAuthState.NeedsServer(serverUrl.current.value?.origin.orEmpty())
    }

    private suspend fun finishOrGateLocked(revokedName: String?, expectedProfileId: Long?) {
        val result = completeSignInLocked(expectedProfileId, enforcePin = true)
        when (result) {
            SignInResult.Authenticated, SignInResult.PinRequired -> Unit
            SignInResult.Revoked -> gateLocked(notice = revokedName?.let(::revokedNotice))
            // The token survives, so the gate offers a retry rather than pairing again.
            is SignInResult.Failed -> gateLocked(restoreError = result.error)
        }
    }

    private suspend fun forgetExpectedCredentialLocked(expectedProfileId: Long?) {
        if (profiles.activeProfileId != expectedProfileId) return
        if (expectedProfileId == null) {
            profiles.clearPending()
        } else {
            profiles.remove(expectedProfileId)
        }
    }

    private suspend fun gateLocked(notice: String? = null, restoreError: AppError? = null) {
        val address = serverUrl.current.value
        if (address == null) {
            _state.value = AppAuthState.NeedsServer()
            return
        }
        val stored = profiles.load()
        _state.value = if (stored.profiles.isEmpty()) {
            AppAuthState.NeedsLogin(address, restoreError = restoreError, notice = notice)
        } else {
            AppAuthState.ChooseProfile(
                serverAddress = address,
                profiles = stored.profiles,
                initialFocusUserId = stored.lastActiveUserId,
                notice = notice,
                restoreError = restoreError,
            )
        }
    }

    private fun revokedNotice(name: String) = "$name's session has expired. Sign in again."

    private fun AppAuthState.signedInProfileId(): Long? = when (this) {
        is AppAuthState.Authenticated -> user.id
        is AppAuthState.NeedsPin -> profile.userId
        else -> null
    }

    internal companion object {
        private const val REVALIDATE_INTERVAL_MILLIS = 5 * 60 * 1000L

        const val UNDELIVERED_REVOKE_NOTICE =
            "Signed out on this TV. The server couldn't be reached, so it may still list " +
                "this TV as signed in."
    }
}
