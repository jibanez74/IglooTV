package com.igloo.blindpenguincoder.feature.auth

import com.igloo.blindpenguincoder.core.config.ServerAddress
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.data.model.AuthUser
import com.igloo.blindpenguincoder.data.model.ProfileSummary

sealed interface AppAuthState {
    data object Loading : AppAuthState

    /** False for a corrupted store or the gate's fallback: they want reconnect, not welcome. */
    data class NeedsServer(
        val initialOrigin: String = "",
        val firstRun: Boolean = false,
    ) : AppAuthState

    data class ChooseProfile(
        val serverAddress: ServerAddress,
        val profiles: List<ProfileSummary>,
        val initialFocusUserId: Long?,
        val notice: String? = null,
        val restoreError: AppError? = null,
    ) : AppAuthState

    data class NeedsPin(
        val serverAddress: ServerAddress,
        val profile: ProfileSummary,
    ) : AppAuthState

    data class NeedsLogin(
        val serverAddress: ServerAddress,
        val restoreError: AppError? = null,
        val canCancel: Boolean = false,
        val notice: String? = null,
    ) : AppAuthState

    data class Authenticated(
        val serverAddress: ServerAddress,
        val user: AuthUser,
    ) : AppAuthState
}
