@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.AssetDataSource
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore

// Fixtures from `fixtures/generate-subtitle-streams.sh`: track 0 is PGS, 1 SubRip, served with no
// length like the server's chunked stream. Cues sit at 1.0–2.5, 3.0–4.5, 6.0–7.0, 8.0–9.5 s.
// A direct play request gets [directFile], a whole file.
internal class SubtitleFixtureServer(private val directFile: String = "direct.mkv") {
    private val context = InstrumentationRegistry.getInstrumentation().context

    val requests: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())

    @Volatile
    var subtitleFailure: Int? = null

    /** Holds a subtitle's answer, [subtitleFailure] too, until it opens. */
    @Volatile
    var subtitleGate: CountDownLatch? = null

    /** One permit for each subtitle answered with [subtitleFailure]. */
    val subtitleRefusals = Semaphore(0)

    @Volatile
    var segmentFailure: Int? = null

    /** The answer to every segment while set, once [segmentHold] is open: the film has ended before it. */
    @Volatile
    var segmentPastEnd: Boolean = false

    val segmentHold = CountDownLatch(1)

    /** Holds the stream's own files until it opens: the player knows the playlist, but no tracks. */
    @Volatile
    var mediaGate: CountDownLatch? = null

    /** An EVENT playlist without its end tag, as while FFmpeg runs; Media3 plays it as live. */
    @Volatile
    var eventPlaylist: Boolean = false

    /** Silence after the primer, a Void every 250 ms, as the server sends before a sparse cue. */
    @Volatile
    var subtitleHoldMs: Long = 0

    val factory: DataSource.Factory = DataSource.Factory { FixtureDataSource() }

    fun subtitleRequests(trackIndex: Int): Int = requestsEndingWith("/subtitles/$trackIndex/stream.mkv")

    fun requestsEndingWith(suffix: String): Int = synchronized(requests) { requests.count { it.endsWith(suffix) } }

    private inner class FixtureDataSource : DataSource {
        private var delegate: DataSource? = null
        private var held: HeldStream? = null
        private var uri: Uri? = null

        override fun addTransferListener(transferListener: TransferListener) = Unit

        override fun open(dataSpec: DataSpec): Long {
            val path = dataSpec.uri.path.orEmpty()
            requests += path
            uri = dataSpec.uri
            val subtitle = SUBTITLE_STREAM.find(path)
            if (subtitle != null) subtitleGate?.await()
            val failure = if (subtitle != null) subtitleFailure else segmentFailure.takeIf { path.endsWith(".m4s") }
            if (path.endsWith(".mp4") || path.endsWith(".m4s")) mediaGate?.await()
            val pastEnd = segmentPastEnd && path.endsWith(".m4s")
            if (pastEnd) segmentHold.await()
            if (failure != null || pastEnd) {
                if (subtitle != null) subtitleRefusals.release()
                throw HttpDataSource.InvalidResponseCodeException(
                    failure ?: 404,
                    /* responseMessage= */ null,
                    /* cause= */ null,
                    if (pastEnd) mapOf("X-Igloo-Segment" to listOf("past-end")) else emptyMap(),
                    dataSpec,
                    ByteArray(0),
                )
            }
            val asset = when (subtitle?.groupValues?.get(1)) {
                null -> if (path.endsWith("/stream")) directFile else path.substringAfterLast('/')
                "0" -> "pgs.mkv"
                else -> "srt.mkv"
            }
            if (subtitle != null && subtitleHoldMs > 0) {
                held = HeldStream(readAsset(asset), SystemClock.uptimeMillis() + subtitleHoldMs)
                return C.LENGTH_UNSET.toLong()
            }
            if (asset == "playlist.m3u8" && eventPlaylist) {
                val playlist = String(readAsset(asset))
                    .replace("#EXT-X-PLAYLIST-TYPE:VOD", "#EXT-X-PLAYLIST-TYPE:EVENT")
                    // The server's own start tag, without which Media3 joins a live playlist
                    // near its edge.
                    .replace("#EXT-X-VERSION:7", "#EXT-X-START:TIME-OFFSET=0\n#EXT-X-VERSION:7")
                    .replace("#EXT-X-ENDLIST\n", "")
                return ByteArrayDataSource(playlist.toByteArray()).also { delegate = it }.open(dataSpec)
            }
            val source = AssetDataSource(context).also { delegate = it }
            val length = source.open(dataSpec.buildUpon().setUri(Uri.parse("asset:///subtitle-streams/$asset")).build())
            return if (subtitle != null) C.LENGTH_UNSET.toLong() else length
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            held?.read(buffer, offset, length) ?: requireNotNull(delegate).read(buffer, offset, length)

        override fun getUri(): Uri? = uri

        override fun close() {
            delegate?.close()
            delegate = null
            held = null
        }
    }

    private fun readAsset(name: String): ByteArray =
        context.assets.open("subtitle-streams/$name").use { it.readBytes() }

    private class HeldStream(private val bytes: ByteArray, private val holdUntilMs: Long) {
        private val holdAt = primerEnd(bytes)
        private var position = 0
        private var voidSent = VOID.size

        fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (voidSent < VOID.size) {
                val count = minOf(length, VOID.size - voidSent)
                VOID.copyInto(buffer, offset, voidSent, voidSent + count)
                voidSent += count
                return count
            }
            if (position == holdAt && SystemClock.uptimeMillis() < holdUntilMs) {
                // Uninterruptible, like a socket read: Media3 cancels a load by interrupting it.
                SystemClock.sleep((holdUntilMs - SystemClock.uptimeMillis()).coerceIn(0, 250))
                voidSent = 0
                return read(buffer, offset, length)
            }
            if (position == bytes.size) return C.RESULT_END_OF_INPUT
            val end = if (position < holdAt) holdAt else bytes.size
            val count = minOf(length, end - position)
            bytes.copyInto(buffer, offset, position, position + count)
            position += count
            return count
        }

        private companion object {
            val PRIMER = byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75, 0x83.toByte(), 0xE7.toByte(), 0x81.toByte(), 0x00)
            val VOID = byteArrayOf(0xEC.toByte(), 0x81.toByte(), 0x00)

            fun primerEnd(bytes: ByteArray): Int {
                val at = (0..bytes.size - PRIMER.size).first { start ->
                    PRIMER.indices.all { bytes[start + it] == PRIMER[it] }
                }
                return at + PRIMER.size
            }
        }
    }

    private companion object {
        val SUBTITLE_STREAM = Regex("/subtitles/([0-9]+)/stream\\.mkv$")
    }
}
