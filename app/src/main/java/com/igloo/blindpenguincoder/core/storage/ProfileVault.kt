package com.igloo.blindpenguincoder.core.storage

import kotlinx.serialization.Serializable

/** [token] is secret: never log it or let it leave the storage and repository layers. */
@Serializable
data class StoredProfile(
    val userId: Long,
    val token: String,
    val name: String,
    val avatarUrl: String? = null,
    val hasPin: Boolean = false,
    val lastUsedAtEpochMillis: Long = 0L,
)

/** One encrypted blob, so adding a profile is one atomic write and names are protected too. */
@Serializable
data class ProfileVault(
    /** Set only once a sign-in completes, so a kill mid-PIN returns to the picker. */
    val activeUserId: Long? = null,
    val pendingToken: String? = null,
    val profiles: List<StoredProfile> = emptyList(),
)
