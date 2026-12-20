package com.igloo.blindpenguincoder

import java.io.BufferedInputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

sealed interface QuickConnectInitiate {
    /** Holds the connection open so the pairing phase rests at `RequestingCode`. */
    data object Hang : QuickConnectInitiate

    /** Answers 500, which the pairing loop treats as non-retryable: `Failed` immediately. */
    data object Fail : QuickConnectInitiate

    data class Code(val code: String) : QuickConnectInitiate
}

// The PIN gate and the Quick Connect phase come from the server, so seeding alone can't reach
// them. One thread per connection, so a hanging route never stalls the requests behind it.
class LocalApiServer(private val hasPin: Boolean = true) {

    private val socket = ServerSocket(0)
    private val closed = CountDownLatch(1)

    @Volatile
    var pinValid: Boolean = false

    /** Holds each verify open this long, so a test can look at the keypad mid-request. */
    @Volatile
    var pinVerifyDelayMillis: Long = 0

    @Volatile
    var quickConnectInitiate: QuickConnectInitiate = QuickConnectInitiate.Hang

    @Volatile
    var quickConnectRedeemApproved: Boolean = false

    val apiBaseUrl: String get() = "http://127.0.0.1:${socket.localPort}/api"

    private val requested = ConcurrentLinkedQueue<String>()

    val requestedPaths: List<String> get() = requested.toList()

    fun clearRequestLog() = requested.clear()

    init {
        thread(isDaemon = true, name = "LocalApiServer") {
            while (!socket.isClosed) {
                val client = try {
                    socket.accept()
                } catch (_: Exception) {
                    return@thread
                }
                thread(isDaemon = true, name = "LocalApiServer-connection") {
                    client.use(::respond)
                }
            }
        }
    }

    fun close() {
        closed.countDown()
        socket.close()
    }

    private fun respond(client: Socket) {
        val input = BufferedInputStream(client.getInputStream())
        val path = readRequest(input)
        requested += path
        val body = when {
            path.endsWith("/auth/user") -> authUserJson()
            path.endsWith("/user/pin/verify") -> {
                Thread.sleep(pinVerifyDelayMillis)
                """{"error":false,"data":{"valid":$pinValid}}"""
            }
            path.endsWith("/quick-connect/initiate") -> when (val behavior = quickConnectInitiate) {
                QuickConnectInitiate.Hang -> {
                    closed.await()
                    return
                }
                QuickConnectInitiate.Fail -> {
                    respondWith(client, "500 Internal Server Error", """{"error":true,"message":"initiate failed"}""")
                    return
                }
                is QuickConnectInitiate.Code -> """{"error":false,"data":{
                    "code":"${behavior.code}","secret":"igqc_test_secret",
                    "expires_in_seconds":600,"poll_interval_seconds":1}}"""
            }
            path.endsWith("/quick-connect/redeem") -> if (quickConnectRedeemApproved) {
                """{"error":false,"data":{"status":"approved","token":"igd_quick_connect"}}"""
            } else {
                """{"error":false,"data":{"status":"pending"}}"""
            }
            // The home rails load behind every authenticated gate.
            path.endsWith("/movies/latest") -> """{"error":false,"data":{"movies":[]}}"""
            path.endsWith("/continue-watching") -> """{"error":false,"data":{"items":[]}}"""
            path.endsWith("/tmdb/movies/in-theaters") -> """{"error":false,"data":{"movies":[]}}"""
            path.endsWith("/music/albums/latest") -> """{"error":false,"data":{"albums":[]}}"""
            else -> null
        }
        val status = if (body == null) "404 Not Found" else "200 OK"
        val payload = body ?: """{"error":true,"message":"no test route for $path"}"""
        respondWith(client, status, payload)
    }

    private fun respondWith(client: Socket, status: String, payload: String) {
        client.getOutputStream().apply {
            write(
                (
                    "HTTP/1.1 $status\r\n" +
                        "Content-Type: application/json\r\n" +
                        "Content-Length: ${payload.toByteArray().size}\r\n" +
                        "Connection: close\r\n\r\n" +
                        payload
                    ).toByteArray(),
            )
            flush()
        }
    }

    // The body must be read: left in the socket, the close looks like a reset to the client.
    private fun readRequest(input: InputStream): String {
        val requestLine = input.readLine()
        var contentLength = 0
        while (true) {
            val header = input.readLine()
            if (header.isEmpty()) break
            if (header.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = header.substringAfter(':').trim().toIntOrNull() ?: 0
            }
        }
        repeat(contentLength) { input.read() }
        return requestLine.split(' ').getOrElse(1) { "" }
    }

    private fun InputStream.readLine(): String {
        val line = StringBuilder()
        while (true) {
            val byte = read()
            if (byte == -1 || byte == '\n'.code) break
            if (byte != '\r'.code) line.append(byte.toChar())
        }
        return line.toString()
    }

    // A relative avatar path, as the server stores it, which `serverImageUrl` has to resolve.
    private fun authUserJson() = """
        {"error":false,"data":{"user":{
            "id":1,"name":"Jose","email":"jose@example.com","is_admin":false,
            "avatar":"/api/static/avatars/1-1735689600.jpg","has_pin":$hasPin,
            "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"
        }}}
    """.trimIndent()
}
