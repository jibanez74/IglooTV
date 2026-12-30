package com.igloo.blindpenguincoder.feature.movies

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.repository.TestHttp
import com.igloo.blindpenguincoder.data.repository.audioStreamJson
import com.igloo.blindpenguincoder.data.repository.episodeTechnicalDetailsJson
import com.igloo.blindpenguincoder.data.repository.jsonResponse
import com.igloo.blindpenguincoder.data.repository.subtitleJson
import com.igloo.blindpenguincoder.data.repository.technicalDetailsJson
import com.igloo.blindpenguincoder.playback.model.EpisodeContext
import com.igloo.blindpenguincoder.playback.model.PlayableAudioTrack
import com.igloo.blindpenguincoder.playback.model.PlayableSubtitleTrack
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RereadFileTest {

    private val english = audioStreamJson(id = 11, language = "eng", isDefault = true)
    private val spanish = audioStreamJson(id = 12, language = "spa", isDefault = false)
    private val french = audioStreamJson(id = 13, language = "fre", isDefault = false)

    private val englishText = subtitleJson(id = 21, language = "eng")
    private val spanishText = subtitleJson(id = 22, language = "spa")

    @Test
    fun `a chosen track is kept at its new place in the new file`() = runTest {
        val read = reread(
            playing(audio = 1, subtitle = 0),
            technicalDetailsJson(
                mimeType = "video/mp4",
                audioStreams = listOf(english, french, spanish),
                subtitles = listOf(spanishText, englishText),
            ),
        )

        assertEquals(2, read.audioTypeIndex)
        assertEquals(1, read.subtitleTypeIndex)
        assertEquals(3, read.audioTracks.size)
        assertEquals("video/mp4", read.mimeType)
        assertEquals(10_200.0, read.durationSec)
    }

    @Test
    fun `a chosen track that the new file lacks gives way to that file's default`() = runTest {
        val read = reread(
            playing(audio = 1, subtitle = 0),
            technicalDetailsJson(audioStreams = listOf(english, french), subtitles = listOf(spanishText)),
        )

        assertEquals(0, read.audioTypeIndex)
        assertNull("no subtitle is flagged as default", read.subtitleTypeIndex)
    }

    @Test
    fun `the track that played by default goes on in a file with another default`() = runTest {
        val read = reread(
            playing(audio = null, subtitle = null),
            technicalDetailsJson(
                audioStreams = listOf(
                    audioStreamJson(id = 15, language = "fre", isDefault = true),
                    audioStreamJson(id = 16, language = "eng", isDefault = false),
                ),
                subtitles = emptyList(),
            ),
        )

        assertEquals(1, read.audioTypeIndex)
    }

    @Test
    fun `subtitles that were off stay off`() = runTest {
        val read = reread(
            playing(audio = 0, subtitle = null),
            technicalDetailsJson(
                audioStreams = listOf(english),
                subtitles = listOf(subtitleJson(id = 23, language = "spa", isDefault = true)),
            ),
        )

        assertNull(read.subtitleTypeIndex)
    }

    @Test
    fun `of two tracks with one label the one at the old place is kept`() = runTest {
        val twice = playing(audio = 1, subtitle = null)
            .copy(audioTracks = List(2) { PlayableAudioTrack(label = ENGLISH_LABEL, codec = "dts") })
        val commentary = audioStreamJson(id = 14, language = "eng", isDefault = false)

        val read = reread(twice, technicalDetailsJson(audioStreams = listOf(english, commentary), subtitles = emptyList()))

        assertEquals(1, read.audioTypeIndex)
    }

    @Test
    fun `an episode keeps everything that is not its file's`() = runTest {
        val before = playing(audio = 0, subtitle = null).copy(
            media = PlaybackMediaRef.Episode(900),
            resumeAtSec = 600.0,
            promptForResume = false,
            episode = EpisodeContext(seasonNumber = 1),
        )
        var asked = ""
        val http = TestHttp { request ->
            asked = request.url.encodedPath
            jsonResponse(episodeTechnicalDetailsJson(durationSec = 3_000.0, subtitles = emptyList()))
        }

        val read = (before.rereadFile(http.movieRepository, http.showRepository) as ApiResult.Success).value

        assertTrue(asked, asked.contains("/episodes/900/"))
        assertEquals(PlaybackMode.Remux, read.mode)
        assertEquals(
            listOf(before.media, before.title, before.resumeAtSec, before.promptForResume, before.episode),
            listOf(read.media, read.title, read.resumeAtSec, read.promptForResume, read.episode),
        )
        assertEquals(3_000.0, read.durationSec)
        assertTrue(read.subtitleTracks.isEmpty())
    }

    @Test
    fun `a failed read is reported`() = runTest {
        val http = TestHttp { jsonResponse("""{"error":true,"message":"no"}""", HttpStatusCode.InternalServerError) }

        assertTrue(playing(0, null).rereadFile(http.movieRepository, http.showRepository) is ApiResult.Failure)
    }

    private suspend fun reread(request: VideoPlayRequest, technical: String): VideoPlayRequest {
        val http = TestHttp { jsonResponse(technical) }
        return (request.rereadFile(http.movieRepository, http.showRepository) as ApiResult.Success).value
    }

    private fun playing(audio: Int?, subtitle: Int?) = VideoPlayRequest(
        media = PlaybackMediaRef.Movie(7),
        title = "Heat",
        posterUrl = null,
        mimeType = "video/x-matroska",
        mode = PlaybackMode.Remux,
        audioTypeIndex = audio,
        subtitleTypeIndex = subtitle,
        audioTracks = listOf(ENGLISH_LABEL, SPANISH_LABEL).map { PlayableAudioTrack(label = it, codec = "dts") },
        subtitleTracks = listOf(PlayableSubtitleTrack(label = "English")),
        resumeAtSec = null,
        durationSec = 7_200.0,
    )

    private companion object {
        const val ENGLISH_LABEL = "English · 5.1 surround"
        const val SPANISH_LABEL = "Spanish · 5.1 surround"
    }
}
