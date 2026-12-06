package com.igloo.blindpenguincoder.core.network

import com.igloo.blindpenguincoder.core.config.ServerAddress
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.error.flatMap
import com.igloo.blindpenguincoder.core.error.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ServerUrlProvider {
    private val state = MutableStateFlow<ServerAddress?>(null)
    val current: StateFlow<ServerAddress?> = state.asStateFlow()

    fun set(address: ServerAddress?) {
        state.value = address
    }

    fun require(): ServerAddress =
        checkNotNull(state.value) { "Server address requested before setup completed" }
}

/** The image loader and player bypass Ktor, and avatars can be any URL: a token goes only here. */
internal fun isIglooServerUrl(url: String?, origin: String?): Boolean =
    url != null && origin != null && url.startsWith("$origin/")

/** A sign-out can clear the address mid-mapping; that reads as a failed load, not a crash. */
fun <T> ApiResult<T>.withServerAddress(
    serverUrl: ServerUrlProvider,
): ApiResult<Pair<T, ServerAddress>> =
    flatMap { value ->
        serverUrl.current.value?.let { ApiResult.Success(value to it) }
            ?: ApiResult.Failure(AppError.Unexpected("Server address cleared mid-load"))
    }

fun <T> ApiResult<T>.withApiBaseUrl(serverUrl: ServerUrlProvider): ApiResult<Pair<T, String>> =
    withServerAddress(serverUrl).map { (value, address) -> value to address.apiBaseUrl }
