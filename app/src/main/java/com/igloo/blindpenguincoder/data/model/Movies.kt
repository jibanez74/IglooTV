package com.igloo.blindpenguincoder.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MovieLibraryItem(
    val id: Long,
    val title: String,
    @SerialName("poster_path") val posterPath: SqlNullString,
    val year: SqlNullInt64,
)

@Serializable
data class MoviesLibraryData(
    val movies: List<MovieLibraryItem>,
    val total: Long,
    @SerialName("total_pages") val totalPages: Long,
)

@Serializable
data class LatestMoviesData(
    val movies: List<MovieLibraryItem>,
)

/**
 * Decoded flat, not as the spec's `oneOf` (that needs an experimental serializer). On an episode
 * [id] is the episode's while [title], [posterPath] and [year] describe the show.
 */
@Serializable
data class ContinueWatchingItem(
    val kind: String,
    val id: Long,
    val title: String,
    @SerialName("poster_path") val posterPath: SqlNullString,
    @SerialName("backdrop_path") val backdropPath: SqlNullString,
    val overview: SqlNullString,
    val year: SqlNullInt64,
    @SerialName("progress_sec") val progressSec: Double,
    @SerialName("duration_sec") val durationSec: Double,
    @SerialName("season_number") val seasonNumber: Long? = null,
    @SerialName("episode_number") val episodeNumber: Long? = null,
    @SerialName("episode_name") val episodeName: String? = null,
) {
    val isMovie: Boolean get() = kind == KIND_MOVIE
    val isEpisode: Boolean get() = kind == KIND_EPISODE

    companion object {
        const val KIND_MOVIE = "movie"
        const val KIND_EPISODE = "episode"
    }
}

@Serializable
data class ContinueWatchingData(
    val items: List<ContinueWatchingItem>,
)

@Serializable
data class MoviesStatsData(
    @SerialName("total_movies") val totalMovies: Long,
)

@Serializable
data class MovieGenreWithCount(
    @SerialName("genre_id") val genreId: Long,
    @SerialName("genre_tag") val genreTag: String,
    @SerialName("movie_count") val movieCount: Long,
    @SerialName("backdrop_path") val backdropPath: SqlNullString,
)

@Serializable
data class MovieGenresData(
    val genres: List<MovieGenreWithCount>,
)

@Serializable
data class Movie(
    val id: Long,
    val title: String,
    @SerialName("poster_path") val posterPath: SqlNullString? = null,
    @SerialName("backdrop_path") val backdropPath: SqlNullString? = null,
    val language: SqlNullString? = null,
    val year: SqlNullInt64? = null,
    @SerialName("release_date") val releaseDate: SqlNullString? = null,
    val overview: SqlNullString? = null,
    @SerialName("tag_line") val tagLine: SqlNullString? = null,
    val certification: SqlNullString? = null,
    @SerialName("critic_rating") val criticRating: SqlNullFloat64? = null,
    val revenue: SqlNullFloat64? = null,
    val budget: SqlNullFloat64? = null,
    @SerialName("run_time") val runTime: SqlNullInt64? = null,
    val duration: SqlNullFloat64? = null,
)

@Serializable
data class MovieDetailsData(
    val movie: Movie,
    val cast: List<MovieCastMember>,
    val crew: List<MovieCrewMember>,
    val genres: List<Genre>,
    @SerialName("production_companies") val productionCompanies: List<ProductionCompany>,
    @SerialName("extra_videos") val extraVideos: List<ExtraVideo>,
)

@Serializable
data class MovieCastMember(
    val id: Long,
    val character: String,
    @SerialName("cast_order") val castOrder: Long,
    @SerialName("artist_name") val artistName: String,
    @SerialName("artist_profile") val artistProfile: SqlNullString? = null,
)

@Serializable
data class MovieCrewMember(
    val job: String,
    val department: String,
    @SerialName("artist_name") val artistName: String,
)

@Serializable
data class MovieTechnicalDetailsData(
    val movie: MovieTechnicalFile,
    @SerialName("video_streams") val videoStreams: List<VideoStream>,
    @SerialName("audio_streams") val audioStreams: List<AudioStream>,
    val subtitles: List<Subtitle>,
    val chapters: List<Chapter>,
)

@Serializable
data class MovieTechnicalFile(
    @SerialName("mime_type") val mimeType: String,
    val duration: SqlNullFloat64? = null,
)

@Serializable
data class VideoStream(
    val codec: String,
    val width: Long,
    val height: Long,
    @SerialName("color_transfer") val colorTransfer: SqlNullString? = null,
    // The four the server's direct-room rule reads (WatchRoomPresetsMapping).
    @SerialName("codec_profile") val codecProfile: SqlNullString? = null,
    @SerialName("bit_depth") val bitDepth: SqlNullInt64? = null,
    @SerialName("pixel_format") val pixelFormat: SqlNullString? = null,
    @SerialName("field_order") val fieldOrder: SqlNullString? = null,
)

@Serializable
data class AudioStream(
    val id: Long,
    @SerialName("stream_index") val streamIndex: Long,
    val codec: String,
    @SerialName("codec_profile") val codecProfile: SqlNullString? = null,
    val channels: Long,
    @SerialName("channel_layout") val channelLayout: SqlNullString? = null,
    val language: SqlNullString? = null,
    @SerialName("is_default") val isDefault: Boolean,
)

@Serializable
data class Subtitle(
    val id: Long,
    @SerialName("stream_index") val streamIndex: Long,
    val codec: String,
    val language: SqlNullString? = null,
    val title: SqlNullString? = null,
    @SerialName("is_forced") val isForced: Boolean,
    @SerialName("is_default") val isDefault: Boolean,
)

@Serializable
data class Chapter(
    val title: String,
    /** Seconds from the start of the file. */
    @SerialName("start_time") val startTime: Long,
)

@Serializable
data class UpdateWatchProgressRequest(
    @SerialName("progress_sec") val progressSec: Double,
    @SerialName("duration_sec") val durationSec: Double,
    // The backend rejects out-of-order saves: the session id is a UUID minted once per
    // playback, and the sequence counts up from 1 across that session's saves.
    @SerialName("save_session_id") val saveSessionId: String,
    @SerialName("save_sequence") val saveSequence: Long,
)

/** [title] is the advertised movie's; [youtubeKey] a YouTube video id. */
@Serializable
data class PrerollTrailer(
    val title: String,
    @SerialName("youtube_key") val youtubeKey: String,
)

@Serializable
data class MoviePrerollData(
    val trailers: List<PrerollTrailer>,
)

@Serializable
data class SetWatchedRequest(
    val watched: Boolean,
)

@Serializable
data class WatchProgress(
    @SerialName("progress_sec") val progressSec: Double?,
    @SerialName("duration_sec") val durationSec: Double?,
    val watched: Boolean,
)


