package com.igloo.blindpenguincoder.data.repository

import com.igloo.blindpenguincoder.core.network.ActiveCredential
import com.igloo.blindpenguincoder.core.network.BearerTokenProvider
import com.igloo.blindpenguincoder.core.storage.ProfileStore
import com.igloo.blindpenguincoder.core.storage.ProfileVault
import com.igloo.blindpenguincoder.core.storage.StoredProfile
import com.igloo.blindpenguincoder.data.model.AuthUser
import com.igloo.blindpenguincoder.data.model.ProfileSummary
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ProfileState(
    val profiles: List<ProfileSummary>,
    val hasPendingToken: Boolean,
    val lastActiveUserId: Long?,
)

data class CommitResult(val replacedToken: String?)

/** The only writer of the vault and the only place a stored token is read. */
class ProfileRepository(
    private val store: ProfileStore,
    private val tokens: BearerTokenProvider,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    /** Non-suspending so a 401 arriving from the HTTP pipeline can be attributed instantly. */
    @Volatile
    var activeProfileId: Long? = null
        private set

    suspend fun load(): ProfileState = mutex.withLock {
        store.read().toState()
    }

    suspend fun activate(userId: Long): Boolean = mutex.withLock {
        val profile = store.read().profiles.firstOrNull { it.userId == userId } ?: return false
        setCredential(ActiveCredential(userId, profile.token))
        true
    }

    suspend fun activatePending(): Boolean = mutex.withLock {
        val token = store.read().pendingToken ?: return false
        setCredential(ActiveCredential(profileId = null, token = token))
        true
    }

    suspend fun setPending(token: String) = mutex.withLock {
        store.update { it.copy(pendingToken = token) }
        setCredential(ActiveCredential(profileId = null, token = token))
    }

    suspend fun commitSignIn(user: AuthUser): CommitResult = mutex.withLock {
        var replaced: String? = null
        var committed: String? = null
        store.update { vault ->
            replaced = null
            val existing = vault.profiles.firstOrNull { it.userId == user.id }
            val token = vault.pendingToken ?: existing?.token ?: return@update vault
            if (vault.pendingToken != null && existing != null && existing.token != token) {
                replaced = existing.token
            }
            committed = token
            val profile = StoredProfile(
                userId = user.id,
                token = token,
                name = user.name,
                // Stored raw: resolution is against the current origin, which can change.
                avatarUrl = user.avatar,
                hasPin = user.hasPin,
                lastUsedAtEpochMillis = clock(),
            )
            vault.copy(
                activeUserId = user.id,
                pendingToken = null,
                profiles = vault.profiles.filterNot { it.userId == user.id } + profile,
            )
        }
        committed?.let { setCredential(ActiveCredential(user.id, it)) }
        CommitResult(replacedToken = replaced)
    }

    suspend fun clearPending() = mutex.withLock {
        store.update { it.copy(pendingToken = null) }
        if (activeProfileId == null) setCredential(null)
    }

    /** The returned token is used only as an explicit bearer for the best-effort server revoke. */
    suspend fun remove(profileId: Long): ActiveCredential? = mutex.withLock {
        removeLocked(profileId)
    }

    private suspend fun removeLocked(profileId: Long): ActiveCredential? {
        var removed: ActiveCredential? = null
        store.update { vault ->
            val profile = vault.profiles.firstOrNull { it.userId == profileId }
            removed = profile?.let { ActiveCredential(it.userId, it.token) }
            vault.copy(
                activeUserId = vault.activeUserId?.takeIf { it != profileId },
                profiles = vault.profiles.filterNot { it.userId == profileId },
            )
        }
        if (activeProfileId == profileId) setCredential(null)
        return removed
    }

    suspend fun deactivate() = mutex.withLock {
        setCredential(null)
    }

    /** Tokens belong to one server and mean nothing on another. */
    suspend fun clearAll() = mutex.withLock {
        store.update { ProfileVault() }
        setCredential(null)
    }

    private suspend fun setCredential(credential: ActiveCredential?) {
        activeProfileId = credential?.profileId
        tokens.set(credential)
    }

    private fun ProfileVault.toState() = ProfileState(
        profiles = profiles
            .sortedByDescending { it.lastUsedAtEpochMillis }
            .map { ProfileSummary(it.userId, it.name, it.avatarUrl, it.hasPin) },
        hasPendingToken = pendingToken != null,
        lastActiveUserId = activeUserId,
    )

    companion object {
        /** Keeps the picker to a single row that never scrolls at any UI scale. */
        const val MAX_PROFILES = 6
    }
}
