package com.igloo.blindpenguincoder.core.image

import android.content.Context
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageResult
import com.igloo.blindpenguincoder.core.network.DeviceCredentialSource
import com.igloo.blindpenguincoder.core.network.NetworkAccess
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.UnrestrictedNetworkAccess
import com.igloo.blindpenguincoder.core.network.isIglooServerUrl
import com.igloo.blindpenguincoder.images.serverImageUrl

/**
 * A Coil interceptor, not OkHttp: the credential source suspends. These requests bypass Ktor, so
 * an image 401 renders a placeholder and never signs a profile out.
 */
private class BearerImageInterceptor(
    private val credentials: DeviceCredentialSource,
    private val serverUrl: ServerUrlProvider,
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val url = chain.request.data as? String
        if (!isIglooServerUrl(url, serverUrl.current.value?.origin)) return chain.proceed()
        val token = credentials.current()?.token ?: return chain.proceed()
        val request = chain.request.newBuilder()
            .httpHeaders(NetworkHeaders.Builder().set("Authorization", "Bearer $token").build())
            .build()
        return chain.withRequest(request).proceed()
    }
}

/** Album covers can be the server's own `/api/static/...` copy; runs before the token is added. */
private class ServerPathInterceptor(
    private val serverUrl: ServerUrlProvider,
) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val url = resolveServerPath(chain.request.data, serverUrl.current.value?.origin)
            ?: return chain.proceed()
        return chain.withRequest(chain.request.newBuilder().data(url).build()).proceed()
    }
}

internal fun resolveServerPath(data: Any?, origin: String?): String? {
    val path = data as? String ?: return null
    if (origin == null || !path.startsWith("/")) return null
    return serverImageUrl(origin, path)
}

fun createIglooImageLoader(
    context: Context,
    credentials: DeviceCredentialSource,
    serverUrl: ServerUrlProvider,
    networkAccess: NetworkAccess = UnrestrictedNetworkAccess,
): ImageLoader = ImageLoader.Builder(context)
    .components {
        add(ServerPathInterceptor(serverUrl))
        add(Interceptor { chain ->
            (chain.request.data as? String)?.let { networkAccess.awaitAccess(it) }
            chain.proceed()
        })
        add(BearerImageInterceptor(credentials, serverUrl))
    }
    .build()
