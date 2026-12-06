package com.igloo.blindpenguincoder.core.network

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class AuthEventBus {

    private val _unauthorized = MutableSharedFlow<Long?>(
        replay = 0,
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Null when a pending token was rejected. */
    val unauthorized: SharedFlow<Long?> = _unauthorized.asSharedFlow()

    /** Never suspends: this runs inside the Ktor pipeline. */
    fun signalUnauthorized(profileId: Long?) {
        _unauthorized.tryEmit(profileId)
    }
}
