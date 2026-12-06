package com.igloo.blindpenguincoder.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ShowLibraryItem(
    val id: Long,
    val name: String,
    @SerialName("poster_path") val posterPath: SqlNullString,
    @SerialName("premiere_year") val premiereYear: SqlNullInt64,
)

@Serializable
data class ShowsLibraryData(
    val shows: List<ShowLibraryItem>,
    val total: Long,
    @SerialName("total_pages") val totalPages: Long,
)

@Serializable
data class ShowGenreWithCount(
    @SerialName("genre_id") val genreId: Long,
    @SerialName("genre_tag") val genreTag: String,
    @SerialName("show_count") val showCount: Long,
    @SerialName("backdrop_path") val backdropPath: SqlNullString,
)

@Serializable
data class ShowGenresData(
    val genres: List<ShowGenreWithCount>,
)

@Serializable
data class ShowsStatsData(
    @SerialName("total_shows") val totalShows: Long,
)

@Serializable
data class ShowEpisodePlaybackData(
    val show: ShowEpisodePlaybackShow,
    val season: ShowEpisodePlaybackSeason,
    val episode: ShowEpisodePlaybackEpisode,
    /** Null after the show's last playable episode. */
    @SerialName("next_episode") val nextEpisode: ShowEpisodeUpNext?,
)

@Serializable
data class ShowEpisodePlaybackShow(
    val name: String,
    @SerialName("poster_path") val posterPath: SqlNullString,
)

@Serializable
data class ShowEpisodePlaybackSeason(
    @SerialName("season_number") val seasonNumber: Long,
)

@Serializable
data class ShowEpisodePlaybackEpisode(
    @SerialName("episode_number") val episodeNumber: Long,
    val name: String,
)

/** The next in listing order (specials last) backed by a file other than the one that played. */
@Serializable
data class ShowEpisodeUpNext(
    val id: Long,
    @SerialName("season_number") val seasonNumber: Long,
    @SerialName("episode_number") val episodeNumber: Long,
    val name: String,
    @SerialName("still_path") val stillPath: SqlNullString,
    @SerialName("progress_sec") val progressSec: SqlNullFloat64,
    @SerialName("duration_sec") val durationSec: SqlNullFloat64,
    val watched: Boolean,
)

@Serializable
data class ShowEpisodeTechnicalDetailsData(
    val file: ShowTechnicalFile,
    @SerialName("video_streams") val videoStreams: List<VideoStream>,
    @SerialName("audio_streams") val audioStreams: List<AudioStream>,
    val subtitles: List<Subtitle>,
    val chapters: List<Chapter>,
)

@Serializable
data class ShowTechnicalFile(
    @SerialName("mime_type") val mimeType: String,
    val duration: SqlNullFloat64,
)

@Serializable
data class LatestShowsData(
    val shows: List<ShowLibraryItem>,
)

@Serializable
data class ShowDetailsData(
    val show: Show,
    val seasons: List<ShowSeasonSummary>,
    val cast: List<ShowCastCredit>,
    val creators: List<ShowPerson>,
    val genres: List<Genre>,
    val networks: List<ShowNetwork>,
    @SerialName("production_companies") val productionCompanies: List<ProductionCompany>,
    @SerialName("extra_videos") val extraVideos: List<ExtraVideo>,
)

/** The scraper writes TMDB's "no data" as zero, so guard numbers against zero as well as null. */
@Serializable
data class Show(
    val id: Long,
    val name: String,
    @SerialName("original_name") val originalName: SqlNullString,
    @SerialName("premiere_year") val premiereYear: SqlNullInt64,
    val overview: SqlNullString,
    val tagline: SqlNullString,
    val language: SqlNullString,
    @SerialName("first_air_date") val firstAirDate: SqlNullString,
    @SerialName("last_air_date") val lastAirDate: SqlNullString,
    val status: SqlNullString,
    val type: SqlNullString,
    @SerialName("poster_path") val posterPath: SqlNullString,
    @SerialName("backdrop_path") val backdropPath: SqlNullString,
    @SerialName("vote_average") val voteAverage: SqlNullFloat64,
    val certification: SqlNullString,
    @SerialName("tmdb_season_count") val tmdbSeasonCount: SqlNullInt64,
    @SerialName("tmdb_episode_count") val tmdbEpisodeCount: SqlNullInt64,
)

/** Server order: by number, specials (season 0) last; specials don't count as a season. */
@Serializable
data class ShowSeasonSummary(
    @SerialName("season_number") val seasonNumber: Long,
    @SerialName("available_episode_count") val availableEpisodeCount: Long,
)

/** One artist can hold several roles, so no id is the card's identity. */
@Serializable
data class ShowCastCredit(
    val character: String,
    @SerialName("cast_order") val castOrder: Long,
    @SerialName("episode_count") val episodeCount: Long,
    @SerialName("artist_name") val artistName: String,
    @SerialName("artist_profile") val artistProfile: SqlNullString,
)

@Serializable
data class ShowPerson(
    val name: String,
)

@Serializable
data class ShowNetwork(
    val name: String,
)

@Serializable
data class ShowSeasonEpisodesData(
    val episodes: List<ShowEpisode>,
)

/** Marking watched (or a save at 95% or more) sets [watched] and resets the position. */
@Serializable
data class ShowEpisode(
    val id: Long,
    @SerialName("episode_number") val episodeNumber: Long,
    val name: String,
    val overview: SqlNullString,
    @SerialName("air_date") val airDate: SqlNullString,
    @SerialName("still_path") val stillPath: SqlNullString,
    /** Minutes, from TMDB. */
    @SerialName("tmdb_runtime") val tmdbRuntime: SqlNullInt64,
    @SerialName("progress_sec") val progressSec: SqlNullFloat64,
    @SerialName("duration_sec") val durationSec: SqlNullFloat64,
    val watched: Boolean,
)
