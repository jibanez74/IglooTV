@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import com.igloo.blindpenguincoder.core.network.DeviceCredentialSource
import com.igloo.blindpenguincoder.core.network.NetworkAccess
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.UnrestrictedNetworkAccess
import com.igloo.blindpenguincoder.core.network.isIglooServerUrl
import kotlinx.coroutines.runBlocking

/**
 * Media3 bypasses Ktor, so streams get their bearer here (§11.8), same-origin only. [runBlocking]
 * is
 * fine: Media3 resolves on its loading thread, never main, and the credential mutex is uncontended.
 */
private class BearerResolver(
    private val credentials: DeviceCredentialSource,
    private val serverUrl: ServerUrlProvider,
    private val networkAccess: NetworkAccess,
) : ResolvingDataSource.Resolver {

    @Volatile
    var attachedProfileId: Long? = null

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        networkAccess.checkAccess(dataSpec.uri.toString())
        val origin = serverUrl.current.value?.origin
        if (!isIglooServerUrl(dataSpec.uri.toString(), origin)) return dataSpec
        val credential = runBlocking { credentials.current() } ?: return dataSpec
        attachedProfileId = credential.profileId
        return dataSpec.buildUpon()
            .setHttpRequestHeaders(
                dataSpec.httpRequestHeaders + ("Authorization" to "Bearer ${credential.token}"),
            )
            .build()
    }
}

/**
 * A stream 401 never reaches the Ktor pipeline, so it is bridged to the session state machine here.
 */
private class UnauthorizedReportingDataSource(
    private val delegate: DataSource,
    private val onUnauthorized: () -> Unit,
) : DataSource by delegate {
    override fun open(dataSpec: DataSpec): Long = try {
        delegate.open(dataSpec)
    } catch (exception: HttpDataSource.InvalidResponseCodeException) {
        if (exception.responseCode == 401) onUnauthorized()
        throw exception
    }
}

/**
 * [onUnauthorized] is called from the loader thread. [readTimeoutMs] must outlast the server's 120s
 * HLS segment long-poll or every wait "fails".
 */
fun bearerStreamDataSourceFactory(
    credentials: DeviceCredentialSource,
    serverUrl: ServerUrlProvider,
    onUnauthorized: (Long?) -> Unit,
    readTimeoutMs: Int = DefaultHttpDataSource.DEFAULT_READ_TIMEOUT_MILLIS,
    networkAccess: NetworkAccess = UnrestrictedNetworkAccess,
): DataSource.Factory {
    val resolver = BearerResolver(credentials, serverUrl, networkAccess)
    val resolving = ResolvingDataSource.Factory(
        DefaultHttpDataSource.Factory().setReadTimeoutMs(readTimeoutMs),
        resolver,
    )
    return DataSource.Factory {
        UnauthorizedReportingDataSource(resolving.createDataSource()) {
            onUnauthorized(resolver.attachedProfileId)
        }
    }
}

/** Separate from the stream factory so a failed cover never reports a revoked session. */
fun bearerArtworkDataSourceFactory(
    credentials: DeviceCredentialSource,
    serverUrl: ServerUrlProvider,
    networkAccess: NetworkAccess = UnrestrictedNetworkAccess,
): DataSource.Factory = ResolvingDataSource.Factory(
    DefaultHttpDataSource.Factory(),
    BearerResolver(credentials, serverUrl, networkAccess),
)
