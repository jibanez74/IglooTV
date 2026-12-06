package com.igloo.blindpenguincoder.core.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.SendingRequest
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.AttributeKey
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json

val IglooJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}

private val NoDeviceAuthAttribute = AttributeKey<Unit>("IglooNoDeviceAuth")

private val BearerOverrideAttribute = AttributeKey<String>("IglooBearerOverride")

/** A request discarding the credential it carries: its 401 is the outcome, not a lost session. */
val ExpectedUnauthorizedAttribute = AttributeKey<Unit>("IglooExpectedUnauthorized")

private val AttachedCredentialAttribute = AttributeKey<ActiveCredential>("IglooAttachedCredential")

fun HttpRequestBuilder.withoutDeviceAuth() {
    attributes.put(NoDeviceAuthAttribute, Unit)
}

fun HttpRequestBuilder.withBearerOverride(token: String) {
    attributes.put(BearerOverrideAttribute, token)
}

fun HttpRequestBuilder.expectingUnauthorized() {
    attributes.put(ExpectedUnauthorizedAttribute, Unit)
}

/** Reports any endpoint's 401, not just the auth ones, so the user returns to sign-in. */
fun deviceTokenAuth(credentials: DeviceCredentialSource, events: AuthEventBus) =
    createClientPlugin("DeviceTokenAuth") {
        onRequest { request, _ ->
            if (request.attributes.contains(NoDeviceAuthAttribute)) return@onRequest
            val credential = request.attributes.getOrNull(BearerOverrideAttribute)
                ?.let { ActiveCredential(profileId = null, token = it) }
                ?: credentials.current()
                ?: return@onRequest
            request.attributes.put(AttachedCredentialAttribute, credential)
            request.headers.append(HttpHeaders.Authorization, "Bearer ${credential.token}")
        }
        onResponse { response ->
            if (response.status != HttpStatusCode.Unauthorized) return@onResponse
            val attributes = response.call.request.attributes
            // Suppressed at the source: the event bus keeps one slot and drops the oldest, so a
            // spurious signal would evict a genuine 401 from a concurrent request.
            if (attributes.contains(ExpectedUnauthorizedAttribute)) return@onResponse
            val attached = attributes.getOrNull(AttachedCredentialAttribute) ?: return@onResponse
            events.signalUnauthorized(attached.profileId)
        }
    }

fun createIglooHttpClient(
    credentials: DeviceCredentialSource,
    authEvents: AuthEventBus,
    engine: HttpClientEngine = OkHttp.create {
        // A watch room's server never sends Close, so without OkHttp's own pings a silently dead
        // link would look open forever. Ktor's WebSockets plugin only reports the interval.
        config { pingInterval(SOCKET_PING_INTERVAL_SEC, TimeUnit.SECONDS) }
    },
    networkAccess: NetworkAccess = UnrestrictedNetworkAccess,
): HttpClient = HttpClient(engine) {
    expectSuccess = false
    gateLocalNetwork(networkAccess)
    install(ContentNegotiation) {
        json(IglooJson)
    }
        // HttpTimeout leaves WebSocket upgrades alone.
    install(WebSockets)
    install(deviceTokenAuth(credentials, authEvents))
    install(HttpTimeout) {
        connectTimeoutMillis = 10_000
        requestTimeoutMillis = 30_000
        socketTimeoutMillis = 30_000
    }
}

fun createServerProbeHttpClient(
    engine: HttpClientEngine = OkHttp.create {
        config {
            followRedirects(false)
            followSslRedirects(false)
        }
    },
    networkAccess: NetworkAccess = UnrestrictedNetworkAccess,
): HttpClient = HttpClient(engine) {
    expectSuccess = false
    gateLocalNetwork(networkAccess)
    followRedirects = false
    install(HttpTimeout) {
        connectTimeoutMillis = SERVER_PROBE_TIMEOUT_MILLIS
        requestTimeoutMillis = SERVER_PROBE_TIMEOUT_MILLIS
        socketTimeoutMillis = SERVER_PROBE_TIMEOUT_MILLIS
    }
}

const val SERVER_PROBE_TIMEOUT_MILLIS = 10_000L

private const val SOCKET_PING_INTERVAL_SEC = 25L

private fun HttpClientConfig<*>.gateLocalNetwork(networkAccess: NetworkAccess) =
    install(createClientPlugin("LocalNetworkAccess") {
        onRequest { request, _ -> networkAccess.awaitAccess(request.url.toString()) }
        on(SendingRequest) { request, _ -> networkAccess.awaitAccess(request.url.toString()) }
    })
