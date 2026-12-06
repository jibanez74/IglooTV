package com.igloo.blindpenguincoder.core.network

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** [profileId] is null while the token is pending: minted, not yet exchanged for a user id. */
data class ActiveCredential(
    val profileId: Long?,
    val token: String,
)

fun interface DeviceCredentialSource {
    suspend fun current(): ActiveCredential?
}

class BearerTokenProvider : DeviceCredentialSource {

    private val mutex = Mutex()
    private var active: ActiveCredential? = null

    override suspend fun current(): ActiveCredential? = mutex.withLock { active }

    suspend fun set(credential: ActiveCredential?) = mutex.withLock { active = credential }
}
