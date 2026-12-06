package com.igloo.blindpenguincoder.feature.shows

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.flatMap
import com.igloo.blindpenguincoder.core.error.map
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.withApiBaseUrl
import com.igloo.blindpenguincoder.core.ui.formatEpisodeCode
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.ShowEpisodePlaybackData
import com.igloo.blindpenguincoder.data.model.ShowEpisodeTechnicalDetailsData
import com.igloo.blindpenguincoder.data.model.WatchProgress
import com.igloo.blindpenguincoder.data.repository.ShowRepository
import com.igloo.blindpenguincoder.feature.movies.PlaybackSelection
import com.igloo.blindpenguincoder.feature.movies.buildVideoPlayRequest
import com.igloo.blindpenguincoder.feature.movies.resumePositionSec
import com.igloo.blindpenguincoder.images.TmdbImageSize
import com.igloo.blindpenguincoder.images.tmdbImageUrl
import com.igloo.blindpenguincoder.playback.model.EpisodeContext
import com.igloo.blindpenguincoder.playback.model.PlaybackGateResult
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.UpNextEpisode
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.evaluatePlaybackGate
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope

// No surface here has Playback Settings, so a Direct play the capability gate refuses falls back
// to Remux (the server transcodes what it cannot copy).
class EpisodePlayPreparer(
    private val shows: ShowRepository,
    private val serverUrl: ServerUrlProvider,
    private val canPlayVideoMime: (mimeType: String) -> Boolean,
    private val canPlayAudioMime: (mimeType: String, channels: Int?) -> Boolean,
) {
    suspend fun prepare(episodeId: Long, promptForResume: Boolean): ApiResult<VideoPlayRequest> =
        coroutineScope {
            val playback = async { shows.episodePlayback(episodeId) }
            val technical = async { shows.episodeTechnicalDetails(episodeId) }
            val progress = async { shows.episodeWatchProgress(episodeId) }
            playback.await().flatMap { header ->
                technical.await().flatMap { file ->
                    progress.await().withApiBaseUrl(serverUrl).map { (saved, apiBaseUrl) ->
                        toPlayRequest(episodeId, header, file, saved, apiBaseUrl, promptForResume)
                    }
                }
            }.also { prepared ->
                if (prepared is ApiResult.Failure) coroutineContext.cancelChildren()
            }
        }

    private fun toPlayRequest(
        episodeId: Long,
        header: ShowEpisodePlaybackData,
        file: ShowEpisodeTechnicalDetailsData,
        saved: WatchProgress,
        apiBaseUrl: String,
        promptForResume: Boolean,
    ): VideoPlayRequest {
        val title = listOf(
            header.show.name,
            formatEpisodeCode(header.season.seasonNumber, header.episode.episodeNumber),
            header.episode.name,
        ).joinToString(" · ")
        val posterUrl = tmdbImageUrl(
            apiBaseUrl,
            TmdbImageSize.W500,
            header.show.posterPath.orNull(),
        )
        val build = { selection: PlaybackSelection ->
            buildVideoPlayRequest(
                media = PlaybackMediaRef.Episode(episodeId),
                title = title,
                posterUrl = posterUrl,
                mimeType = file.file.mimeType,
                videoStreams = file.videoStreams,
                audioStreams = file.audioStreams,
                subtitles = file.subtitles,
                chapters = file.chapters,
                progress = saved,
                fileDurationSec = file.file.duration.orNull(),
                selection = selection,
            )
        }
        val request = build(PlaybackSelection())
        val gated = when (evaluatePlaybackGate(request, canPlayVideoMime, canPlayAudioMime)) {
            PlaybackGateResult.Proceed -> request
            is PlaybackGateResult.Blocked -> build(PlaybackSelection(mode = PlaybackMode.Remux))
        }
        return gated.copy(
            episode = header.toEpisodeContext(apiBaseUrl),
            promptForResume = promptForResume,
        )
    }
}

private fun ShowEpisodePlaybackData.toEpisodeContext(apiBaseUrl: String): EpisodeContext =
    EpisodeContext(
        seasonNumber = season.seasonNumber,
        upNext = nextEpisode?.let { next ->
            UpNextEpisode(
                id = next.id,
                seasonNumber = next.seasonNumber,
                episodeNumber = next.episodeNumber,
                name = next.name,
                stillUrl = tmdbImageUrl(apiBaseUrl, TmdbImageSize.W500, next.stillPath.orNull()),
                // The card's verb only; the hand-off re-reads the position when it prepares.
                resumable = !next.watched &&
                    resumePositionSec(next.progressSec.orNull(), next.durationSec.orNull()) != null,
            )
        },
    )
