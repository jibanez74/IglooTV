package com.igloo.blindpenguincoder.data.model

/** Carries no token on purpose, so a credential cannot reach a composable or saved state. */
data class ProfileSummary(
    val userId: Long,
    val name: String,
    val avatarUrl: String?,
    val hasPin: Boolean,
)
