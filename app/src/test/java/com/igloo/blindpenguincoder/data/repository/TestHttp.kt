package com.igloo.blindpenguincoder.data.repository

import com.igloo.blindpenguincoder.core.config.DeviceIdentity
import com.igloo.blindpenguincoder.core.config.ServerAddress
import com.igloo.blindpenguincoder.core.config.ServerAddressParseResult
import com.igloo.blindpenguincoder.core.config.parseServerAddress
import com.igloo.blindpenguincoder.core.image.ImageCache
import com.igloo.blindpenguincoder.core.image.NoOpImageCache
import com.igloo.blindpenguincoder.core.network.AuthEventBus
import com.igloo.blindpenguincoder.core.network.BearerTokenProvider
import com.igloo.blindpenguincoder.core.network.NetworkAccess
import com.igloo.blindpenguincoder.core.network.ServerHealthProbe
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.UnrestrictedNetworkAccess
import com.igloo.blindpenguincoder.core.network.createIglooHttpClient
import com.igloo.blindpenguincoder.core.network.createServerProbeHttpClient
import com.igloo.blindpenguincoder.core.storage.FakeProfileStore
import com.igloo.blindpenguincoder.core.storage.InMemoryPreferencesDataStore
import com.igloo.blindpenguincoder.core.storage.ProfileVault
import com.igloo.blindpenguincoder.core.storage.ServerSettingsStore
import com.igloo.blindpenguincoder.core.storage.StoredProfile
import com.igloo.blindpenguincoder.data.api.AuthApi
import com.igloo.blindpenguincoder.data.api.MovieApi
import com.igloo.blindpenguincoder.data.api.MusicApi
import com.igloo.blindpenguincoder.data.api.SearchApi
import com.igloo.blindpenguincoder.data.api.ShowApi
import com.igloo.blindpenguincoder.data.api.VideoPlaybackApi
import com.igloo.blindpenguincoder.data.api.WatchRoomApi
import com.igloo.blindpenguincoder.feature.auth.AppAuthState
import com.igloo.blindpenguincoder.feature.auth.SessionManager
import com.igloo.blindpenguincoder.feature.auth.SignInResult
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.MockRequestHandler
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope

const val TEST_SERVER = "http://igloo.test:8080/api"

val testDeviceIdentity = DeviceIdentity(
    name = "Shield",
    platform = "android_tv",
    appVersion = "0.1.0",
)

class TestHttp(
    engineDispatcher: CoroutineDispatcher? = null,
    handler: MockRequestHandler,
) {
    val profileStore = FakeProfileStore()
    val credentials = BearerTokenProvider()
    val authEvents = AuthEventBus()

    val profiles = ProfileRepository(profileStore, credentials, clock = { 1_000L })
    val serverUrl = ServerUrlProvider().apply { set(testServerAddress()) }
    val client: HttpClient = createIglooHttpClient(
        credentials = credentials,
        authEvents = authEvents,
        engine = MockEngine(
            MockEngineConfig().apply {
                engineDispatcher?.let { dispatcher = it }
                addHandler(handler)
            },
        ),
    )
    val api = AuthApi(client, serverUrl)
    val authRepository = AuthRepository(api, profiles, testDeviceIdentity)
    val movieRepository = MovieRepository(MovieApi(client, serverUrl))
    val musicRepository = MusicRepository(MusicApi(client, serverUrl))
    val searchRepository = SearchRepository(SearchApi(client, serverUrl))
    val showRepository = ShowRepository(ShowApi(client, serverUrl))
    val videoPlaybackRepository = VideoPlaybackRepository(VideoPlaybackApi(client, serverUrl))
    val watchRoomRepository = WatchRoomRepository(WatchRoomApi(client, serverUrl))

    /** A minted token is held pending until its owner is known. */
    fun pendingToken() = profileStore.vault.pendingToken

    /** A session manager over this stack, its clock frozen unless a test passes [elapsed]. */
    fun sessionManager(
        scope: CoroutineScope,
        settings: ServerSettingsStore = ServerSettingsStore(InMemoryPreferencesDataStore()),
        imageCache: ImageCache = NoOpImageCache,
        elapsed: () -> Long = { 0L },
        networkAccess: NetworkAccess = UnrestrictedNetworkAccess,
    ) = SessionManager(
        authRepository, profiles, settings, serverUrl, authEvents, scope, imageCache, elapsed, networkAccess,
    )

    /** A session manager restored over [profiles] with [TEST_SERVER] saved: two or more is the picker. */
    suspend fun restoredSession(scope: CoroutineScope, vararg profiles: StoredProfile): SessionManager {
        val manager = sessionManager(scope, savedServerSettings())
        seedVault(*profiles)
        manager.restore()
        return manager
    }

    /** Puts profiles in the vault without going through a sign-in. */
    fun seedVault(
        vararg profiles: StoredProfile,
        activeUserId: Long? = null,
        pendingToken: String? = null,
    ) {
        profileStore.vault = ProfileVault(
            activeUserId = activeUserId,
            pendingToken = pendingToken,
            profiles = profiles.toList(),
        )
    }
}

fun testStoredProfile(
    userId: Long = 1,
    name: String = "Jose",
    token: String = "igd_$userId",
    hasPin: Boolean = false,
    lastUsedAtEpochMillis: Long = userId,
) = StoredProfile(
    userId = userId,
    token = token,
    name = name,
    avatarUrl = null,
    hasPin = hasPin,
    lastUsedAtEpochMillis = lastUsedAtEpochMillis,
)

/** A settings store with [TEST_SERVER] saved, as the server screen's connect leaves it. */
suspend fun savedServerSettings() = ServerSettingsStore(InMemoryPreferencesDataStore()).apply { save(TEST_SERVER) }

val SessionManager.picker: AppAuthState.ChooseProfile
    get() = state.value as AppAuthState.ChooseProfile

/** Picks the stored profile [userId] off the picker, as a press on its tile would. */
suspend fun SessionManager.signInAsStored(userId: Long): SignInResult =
    signInAs(picker.profiles.first { it.userId == userId })

fun testServerAddress(origin: String = "http://igloo.test:8080"): ServerAddress =
    (parseServerAddress(origin) as ServerAddressParseResult.Valid).address

/**
 * [dispatcher] must be backed by the caller's test scheduler, and the mock engine is put on it
 * too so the probe's `withTimeout` and the response it is waiting for share one clock. The
 * probe's production default is `Dispatchers.IO`, and a real thread hop escapes `runTest`: the
 * probe can resume after the test has finished and, for a caller on `Dispatchers.Main`, after
 * `resetMain()` has run — which then fails whichever unrelated test is running by then.
 */
fun testServerHealthProbe(
    handler: MockRequestHandler,
    timeoutMillis: Long = 10_000,
    dispatcher: CoroutineDispatcher,
): ServerHealthProbe = ServerHealthProbe(
    client = createServerProbeHttpClient(
        MockEngine(
            MockEngineConfig().apply {
                this.dispatcher = dispatcher
                addHandler(handler)
            },
        ),
    ),
    timeoutMillis = timeoutMillis,
    dispatcher = dispatcher,
)

/** The server's error envelope; its message, "nope", is what a failure's notice reads. */
internal const val ERROR_BODY = """{"error":true,"message":"nope"}"""

/** A 500 with [ERROR_BODY]. */
fun MockRequestHandleScope.serverError(): HttpResponseData =
    jsonResponse(ERROR_BODY, HttpStatusCode.InternalServerError)

fun MockRequestHandleScope.jsonResponse(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
): HttpResponseData = respond(
    content = body,
    status = status,
    headers = headersOf(HttpHeaders.ContentType, "application/json"),
)

/** Go `sql.NullString` wire shape; null renders the invalid wrapper, not JSON null. */
fun sqlNullStringJson(value: String?): String =
    if (value != null) """{"String":"$value","Valid":true}""" else """{"String":"","Valid":false}"""

fun sqlNullInt64Json(value: Long?): String =
    if (value != null) """{"Int64":$value,"Valid":true}""" else """{"Int64":0,"Valid":false}"""

fun sqlNullFloat64Json(value: Double?): String =
    if (value != null) """{"Float64":$value,"Valid":true}""" else """{"Float64":0,"Valid":false}"""

/** One `GET /movies/latest` list entry in the Go `sql.Null*` wire shapes. */
fun latestMovieJson(
    id: Long = 1,
    title: String = "Heat",
    posterPath: String? = "/heat.jpg",
    year: Long? = 1995,
): String = """{"id":$id,"title":"$title","poster_path":${sqlNullStringJson(posterPath)},""" +
    """"year":${sqlNullInt64Json(year)}}"""

fun latestMoviesJson(vararg movies: String): String =
    """{"error":false,"message":"latest movies","data":{"movies":[${movies.joinToString(",")}]}}"""

/** One `GET /movies/library` list entry: the latest-movie shape plus a certification. */
fun movieLibraryItemJson(
    id: Long = 1,
    title: String = "Heat",
    posterPath: String? = "/heat.jpg",
    year: Long? = 1995,
    certification: String? = "R",
): String = """{"id":$id,"title":"$title","poster_path":${sqlNullStringJson(posterPath)},""" +
    """"year":${sqlNullInt64Json(year)},""" +
    """"certification":${sqlNullStringJson(certification)}}"""

/** A `GET /movies/library` page. The paging counts are what the grid's tail is driven by. */
fun moviesLibraryJson(
    page: Long = 1,
    perPage: Long = 48,
    total: Long = 1,
    totalPages: Long = 1,
    sort: String = "asc",
    vararg movies: String,
): String = """{"error":false,"message":"movies library","data":{""" +
    """"movies":[${movies.joinToString(",")}],"total":$total,"page":$page,""" +
    """"per_page":$perPage,"total_pages":$totalPages,"sort":"$sort"}}"""

fun moviesStatsJson(totalMovies: Long = 1): String =
    """{"error":false,"message":"movie stats","data":{"total_movies":$totalMovies}}"""

/** One `GET /movies/genres` list entry. */
fun movieGenreWithCountJson(
    id: Long = 7,
    tag: String = "Action",
    movieCount: Long = 26,
    backdropPath: String? = null,
): String = """{"genre_id":$id,"genre_tag":"$tag","movie_count":$movieCount,""" +
    """"backdrop_path":${sqlNullStringJson(backdropPath)}}"""

fun moviesGenresJson(vararg genres: String): String =
    """{"error":false,"message":"movie genres","data":{"genres":[${genres.joinToString(",")}]}}"""

/** One `GET /shows/library` list entry: the show's name and premiere year plus a certification. */
fun showLibraryItemJson(
    id: Long = 40,
    name: String = "Severance",
    posterPath: String? = "/severance.jpg",
    premiereYear: Long? = 2022,
    certification: String? = "TV-MA",
): String = """{"id":$id,"name":"$name","poster_path":${sqlNullStringJson(posterPath)},""" +
    """"premiere_year":${sqlNullInt64Json(premiereYear)},""" +
    """"certification":${sqlNullStringJson(certification)}}"""

/** A `GET /shows/library` page: the movie page's shape under a `shows` key. */
fun showsLibraryJson(
    page: Long = 1,
    perPage: Long = 48,
    total: Long = 1,
    totalPages: Long = 1,
    sort: String = "asc",
    vararg shows: String,
): String = """{"error":false,"message":"shows library","data":{""" +
    """"shows":[${shows.joinToString(",")}],"total":$total,"page":$page,""" +
    """"per_page":$perPage,"total_pages":$totalPages,"sort":"$sort"}}"""

fun showsStatsJson(totalShows: Long = 1, totalSeasons: Long = 1, totalEpisodes: Long = 1): String =
    """{"error":false,"message":"show stats","data":{"total_shows":$totalShows,""" +
    """"total_seasons":$totalSeasons,"total_episodes":$totalEpisodes}}"""

/** One `GET /shows/genres` list entry. */
fun showGenreWithCountJson(
    id: Long = 7,
    tag: String = "Comedy",
    showCount: Long = 2,
    backdropPath: String? = null,
): String = """{"genre_id":$id,"genre_tag":"$tag","show_count":$showCount,""" +
    """"backdrop_path":${sqlNullStringJson(backdropPath)}}"""

fun showsGenresJson(vararg genres: String): String =
    """{"error":false,"message":"show genres","data":{"genres":[${genres.joinToString(",")}]}}"""

/** One `GET /shows/latest` entry, in the contract's full shape. */
fun latestShowJson(
    id: Long = 40,
    name: String = "Severance",
    posterPath: String? = "/severance.jpg",
    premiereYear: Long? = 2022,
): String = """{"id":$id,"name":"$name","poster_path":${sqlNullStringJson(posterPath)},""" +
    """"premiere_year":${sqlNullInt64Json(premiereYear)}}"""

fun latestShowsJson(vararg shows: String): String =
    """{"error":false,"message":"latest shows","data":{"shows":[${shows.joinToString(",")}]}}"""

/** One `ShowSeasonSummary`, in the contract's full shape. */
fun showSeasonSummaryJson(
    seasonNumber: Long,
    id: Long = seasonNumber + 100,
    availableEpisodes: Long = 9,
): String =
    """{"id":$id,"season_number":$seasonNumber,"name":"Season $seasonNumber",""" +
        """"overview":${sqlNullStringJson(null)},"air_date":${sqlNullStringJson(null)},""" +
        """"poster_path":${sqlNullStringJson(null)},"tmdb_episode_count":${sqlNullInt64Json(9)},""" +
        """"available_episode_count":$availableEpisodes}"""

/**
 * A `GET /shows/details/{id}` body. The show carries every field the contract requires, so the
 * fixture exercises `ignoreUnknownKeys` the way the live route does; the related lists default to
 * empty, and `crew` always is (the client does not read it).
 */
fun showDetailsJson(
    id: Long = 40,
    name: String = "Severance",
    originalName: String? = name,
    backdropPath: String? = "/severance-backdrop.jpg",
    posterPath: String? = "/severance.jpg",
    overview: String? = "Mark leads a team of office workers whose memories have been split.",
    tagline: String? = null,
    premiereYear: Long? = 2022,
    certification: String? = "TV-MA",
    voteAverage: Double? = 8.4,
    language: String? = "en",
    firstAirDate: String? = "2022-02-17",
    lastAirDate: String? = null,
    status: String? = "Returning Series",
    type: String? = "Scripted",
    tmdbSeasonCount: Long? = 2,
    tmdbEpisodeCount: Long? = 19,
    seasons: List<String> = listOf(showSeasonSummaryJson(1), showSeasonSummaryJson(2)),
    cast: List<String> = emptyList(),
    creators: List<String> = emptyList(),
    genres: List<String> = emptyList(),
    networks: List<String> = emptyList(),
    productionCompanies: List<String> = emptyList(),
    extraVideos: List<String> = emptyList(),
): String = """
    {"error":false,"message":"show details","data":{
      "show":{
        "id":$id,"name":"$name",
        "original_name":${sqlNullStringJson(originalName)},
        "premiere_year":${sqlNullInt64Json(premiereYear)},
        "tmdb_id":${sqlNullInt64Json(95396)},
        "overview":${sqlNullStringJson(overview)},
        "tagline":${sqlNullStringJson(tagline)},
        "language":${sqlNullStringJson(language)},
        "origin_countries":${sqlNullStringJson("US")},
        "first_air_date":${sqlNullStringJson(firstAirDate)},
        "last_air_date":${sqlNullStringJson(lastAirDate)},
        "status":${sqlNullStringJson(status)},
        "type":${sqlNullStringJson(type)},
        "poster_path":${sqlNullStringJson(posterPath)},
        "backdrop_path":${sqlNullStringJson(backdropPath)},
        "vote_average":${sqlNullFloat64Json(voteAverage)},
        "vote_count":${sqlNullInt64Json(1200)},
        "certification":${sqlNullStringJson(certification)},
        "tmdb_season_count":${sqlNullInt64Json(tmdbSeasonCount)},
        "tmdb_episode_count":${sqlNullInt64Json(tmdbEpisodeCount)}
      },
      "seasons":[${seasons.joinToString(",")}],
      "cast":[${cast.joinToString(",")}],"crew":[],
      "creators":[${creators.joinToString(",")}],
      "genres":[${genres.joinToString(",")}],
      "networks":[${networks.joinToString(",")}],
      "production_companies":[${productionCompanies.joinToString(",")}],
      "extra_videos":[${extraVideos.joinToString(",")}]
    }}
""".trimIndent()

/** One `ShowCastCredit`, in the contract's full shape. */
fun showCastCreditJson(
    artistId: Long = 3,
    artistName: String = "Adam Scott",
    character: String = "Mark Scout",
    castOrder: Long = 0,
    episodeCount: Long = 19,
    profilePath: String? = "/adam-scott.jpg",
): String = """{"credit_id":"credit-$artistId-$castOrder","artist_id":$artistId,""" +
    """"character":"$character","cast_order":$castOrder,"episode_count":$episodeCount,""" +
    """"tmdb_id":${artistId + 1000},"artist_name":"$artistName",""" +
    """"artist_profile":${sqlNullStringJson(profilePath)}}"""

/** One `ShowPerson` (a creator), in the contract's full shape. */
fun showPersonJson(id: Long = 2, name: String = "Dan Erickson"): String =
    """{"id":$id,"tmdb_id":${id + 1000},"name":"$name","profile":${sqlNullStringJson(null)}}"""

/** One `ShowNetwork`, in the contract's full shape. */
fun showNetworkJson(id: Long = 1, name: String = "Apple TV+"): String =
    """{"id":$id,"name":"$name","logo":${sqlNullStringJson("/apple.png")},""" +
        """"country":${sqlNullStringJson(null)}}"""

/** One `ShowEpisode` of a season list, in the contract's full shape. */
fun showEpisodeJson(
    id: Long = 900,
    episodeNumber: Long = 1,
    name: String = "Good News About Hell",
    overview: String? = "Mark is promoted to department chief.",
    airDate: String? = "2022-02-17",
    stillPath: String? = "/still-1.jpg",
    runtimeMinutes: Long? = 57,
    progressSec: Double? = null,
    durationSec: Double? = null,
    watched: Boolean = false,
): String = """{"id":$id,"episode_number":$episodeNumber,"name":"$name",""" +
    """"overview":${sqlNullStringJson(overview)},"air_date":${sqlNullStringJson(airDate)},""" +
    """"still_path":${sqlNullStringJson(stillPath)},"tmdb_runtime":${sqlNullInt64Json(runtimeMinutes)},""" +
    """"vote_average":${sqlNullFloat64Json(8.1)},"vote_count":${sqlNullInt64Json(120)},""" +
    """"progress_sec":${sqlNullFloat64Json(progressSec)},""" +
    """"duration_sec":${sqlNullFloat64Json(durationSec)},"watched":$watched}"""

/** A `GET /shows/{id}/seasons/{n}/episodes` body; the season summary is the one the client ignores. */
fun showSeasonEpisodesJson(seasonNumber: Long = 1, vararg episodes: String): String =
    """{"error":false,"message":"season episodes","data":{""" +
        """"season":${showSeasonSummaryJson(seasonNumber, availableEpisodes = episodes.size.toLong())},""" +
        """"episodes":[${episodes.joinToString(",")}]}}"""

/** One `GET /continue-watching` movie entry: the latest-movie shape plus a kind and progress. */
fun continueWatchingMovieJson(
    id: Long = 1,
    title: String = "Heat",
    posterPath: String? = "/heat.jpg",
    year: Long? = 1995,
    progressSec: Double = 1800.0,
    durationSec: Double = 10200.0,
    backdropPath: String? = "/heat-backdrop.jpg",
    overview: String? = "A crew of thieves and the detective on their trail.",
): String {
    val movie = latestMovieJson(id, title, posterPath, year)
    return """{"kind":"movie",""" + movie.drop(1).dropLast(1) +
        ""","backdrop_path":${sqlNullStringJson(backdropPath)},""" +
        """"overview":${sqlNullStringJson(overview)},""" +
        """"progress_sec":$progressSec,"duration_sec":$durationSec}"""
}

/** One `GET /continue-watching` episode entry; title, poster and year describe the show. */
fun continueWatchingEpisodeJson(
    id: Long = 900,
    showTitle: String = "Severance",
    showId: Long = 40,
    seasonNumber: Long = 1,
    episodeNumber: Long = 3,
    episodeName: String = "In Perpetuity",
    progressSec: Double = 600.0,
    durationSec: Double = 3300.0,
    backdropPath: String? = "/severance-backdrop.jpg",
    overview: String? = "Mark takes the team somewhere new.",
): String = """{"kind":"episode","id":$id,"title":"$showTitle",""" +
    """"poster_path":${sqlNullStringJson("/severance.jpg")},"year":${sqlNullInt64Json(2022)},""" +
    """"backdrop_path":${sqlNullStringJson(backdropPath)},"overview":${sqlNullStringJson(overview)},""" +
    """"progress_sec":$progressSec,"duration_sec":$durationSec,"show_id":$showId,""" +
    """"season_number":$seasonNumber,"episode_number":$episodeNumber,"episode_name":"$episodeName"}"""

fun continueWatchingJson(vararg items: String): String =
    """{"error":false,"message":"continue watching","data":{"items":[${items.joinToString(",")}]}}"""

/** One `GET /music/albums/latest` list entry; covers arrive as absolute Spotify URLs. */
fun simpleAlbumJson(
    id: Long = 1,
    title: String = "Help!",
    cover: String? = "https://i.scdn.co/image/help.jpg",
    musician: String? = "The Beatles",
    year: Long? = 1965,
): String = """{"id":$id,"title":"$title","cover":${sqlNullStringJson(cover)},""" +
    """"musician":${sqlNullStringJson(musician)},"year":${sqlNullInt64Json(year)}}"""

fun latestAlbumsJson(vararg albums: String): String =
    """{"error":false,"message":"latest albums","data":{"albums":[${albums.joinToString(",")}]}}"""

/** The full album row `GET /music/albums/details/{id}` returns under `album`. */
fun albumJson(
    id: Long = 1,
    title: String = "Help!",
    cover: String? = "https://i.scdn.co/image/help.jpg",
    musician: String? = "The Beatles",
    releaseDate: String? = "1965-08-06",
    year: Long? = 1965,
    totalTracks: Long? = 14,
): String = """{"id":$id,"title":"$title","sort_title":"${title.lowercase()}",""" +
    """"spotify_id":${sqlNullStringJson("spot-$id")},""" +
    """"musician":${sqlNullStringJson(musician)},""" +
    """"release_date":${sqlNullStringJson(releaseDate)},""" +
    """"year":${sqlNullInt64Json(year)},""" +
    """"total_tracks":${sqlNullInt64Json(totalTracks)},""" +
    """"cover":${sqlNullStringJson(cover)},""" +
    """"created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"}"""

/** One album-details track row (the contract's `AlbumTrack`); `duration` is milliseconds. */
fun albumTrackJson(
    id: Long = 1,
    title: String = "Yesterday",
    trackIndex: Long = 1,
    durationMs: Long = 125_000,
    disc: Long = 1,
    codec: String = "flac",
    bitRate: Long = 900_000,
    channelLayout: String = "stereo",
    albumId: Long = 1,
    musicianId: Long? = 4,
): String = """{"id":$id,"title":"$title","codec":"$codec","mime_type":"audio/flac",""" +
    """"track_index":$trackIndex,"duration":$durationMs,"disc":$disc,""" +
    """"channel_layout":"$channelLayout","bit_rate":$bitRate,""" +
    """"album_id":${sqlNullInt64Json(albumId)},"musician_id":${sqlNullInt64Json(musicianId)}}"""

/** One album-details artist: a full musician row on the wire; the model reads a subset. */
fun albumArtistJson(
    id: Long = 4,
    name: String = "The Beatles",
    thumb: String? = null,
): String = """{"id":$id,"name":"$name","sort_name":"${name.lowercase()}",""" +
    """"thumb":${sqlNullStringJson(thumb)},"spotify_id":${sqlNullStringJson("artist-$id")}}"""

fun trackGenreJson(trackId: Long = 1, genreId: Long = 12, tag: String = "Rock"): String =
    """{"track_id":$trackId,"genre_id":$genreId,"tag":"$tag"}"""

/** A `GET /music/albums/details/{id}` payload; `total_duration` is milliseconds. */
fun albumDetailsJson(
    album: String = albumJson(),
    tracks: List<String> = listOf(albumTrackJson()),
    artists: List<String> = listOf(albumArtistJson()),
    trackGenres: List<String> = listOf(trackGenreJson()),
    albumGenres: List<String> = listOf("Rock"),
    totalDurationMs: Long = 125_000L,
): String = """{"error":false,"message":"album details","data":{""" +
    """"album":$album,"tracks":[${tracks.joinToString(",")}],""" +
    """"artists":[${artists.joinToString(",")}],""" +
    """"track_genres":[${trackGenres.joinToString(",")}],""" +
    """"album_genres":[${albumGenres.joinToString(",") { "\"$it\"" }}],""" +
    """"total_duration":$totalDurationMs}}"""

/** One `GET /music/albums` page; the same `SimpleAlbum` rows as the latest-albums rail. */
fun albumsJson(
    albums: List<String>,
    total: Long = albums.size.toLong(),
    page: Long = 1,
    perPage: Long = 48,
    totalPages: Long = 1,
): String = """{"error":false,"message":"albums","data":{"albums":[${albums.joinToString(",")}],""" +
    """"total":$total,"page":$page,"per_page":$perPage,"total_pages":$totalPages}}"""

/** One `GET /music/musicians` list entry; no `sort_name` — the server sorts by it but keeps it. */
fun simpleMusicianJson(
    id: Long = 4,
    name: String = "The Beatles",
    thumb: String? = "https://i.scdn.co/image/beatles.jpg",
    albumCount: Long = 3,
    trackCount: Long = 40,
): String = """{"id":$id,"name":"$name","thumb":${sqlNullStringJson(thumb)},""" +
    """"album_count":$albumCount,"track_count":$trackCount}"""

fun musiciansJson(
    musicians: List<String>,
    total: Long = musicians.size.toLong(),
    page: Long = 1,
    perPage: Long = 48,
    totalPages: Long = 1,
): String = """{"error":false,"message":"musicians","data":{""" +
    """"musicians":[${musicians.joinToString(",")}],""" +
    """"total":$total,"page":$page,"per_page":$perPage,"total_pages":$totalPages}}"""

/** The full musician row `GET /music/musicians/{id}` returns under `musician`. */
fun musicianJson(
    id: Long = 4,
    name: String = "The Beatles",
    summary: String? = "Liverpool, 1960.",
    thumb: String? = "https://i.scdn.co/image/beatles.jpg",
): String = """{"id":$id,"name":"$name","sort_name":"${name.lowercase()}",""" +
    """"summary":${sqlNullStringJson(summary)},"spotify_id":${sqlNullStringJson("artist-$id")},""" +
    """"thumb":${sqlNullStringJson(thumb)},""" +
    """"created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"}"""

/** One discography entry of a musician-details payload. */
fun musicianAlbumJson(
    id: Long = 1,
    title: String = "Help!",
    cover: String? = "https://i.scdn.co/image/help.jpg",
    year: Long? = 1965,
    releaseDate: String? = "1965-08-06",
    trackCount: Long = 14,
): String = """{"id":$id,"title":"$title","cover":${sqlNullStringJson(cover)},""" +
    """"year":${sqlNullInt64Json(year)},"release_date":${sqlNullStringJson(releaseDate)},""" +
    """"track_count":$trackCount}"""

/** One track of a musician-details payload: its album, no musician columns; `duration` is ms. */
fun musicianTrackJson(
    id: Long = 900,
    title: String = "Yesterday",
    durationMs: Long = 125_000,
    albumId: Long? = 1,
    albumTitle: String? = "Help!",
    albumCover: String? = "https://i.scdn.co/image/help.jpg",
): String = """{"id":$id,"title":"$title","duration":$durationMs,"codec":"flac",""" +
    """"bit_rate":900000,"album_id":${sqlNullInt64Json(albumId)},""" +
    """"album_title":${sqlNullStringJson(albumTitle)},"album_cover":${sqlNullStringJson(albumCover)}}"""

/** A `GET /music/musicians/{id}` payload; `total_duration` is milliseconds. */
fun musicianDetailsJson(
    musician: String = musicianJson(),
    albums: List<String> = listOf(musicianAlbumJson()),
    tracks: List<String> = listOf(musicianTrackJson()),
    genres: List<String> = listOf("Rock", "Pop"),
    totalDurationMs: Long = 125_000L,
): String = """{"error":false,"message":"musician details","data":{""" +
    """"musician":$musician,"albums":[${albums.joinToString(",")}],""" +
    """"tracks":[${tracks.joinToString(",")}],""" +
    """"genres":[${genres.joinToString(",") { "\"$it\"" }}],""" +
    """"total_duration":$totalDurationMs}}"""

/**
 * One library track row (`GET /music/tracks`, `/music/tracks/shuffle`). `duration` is
 * milliseconds; the album and musician columns are LEFT JOINs, hence the wrappers.
 */
fun trackListItemJson(
    id: Long = 900,
    title: String = "Yesterday",
    durationMs: Long = 125_000,
    albumId: Long? = 1,
    albumTitle: String? = "Help!",
    albumCover: String? = "https://i.scdn.co/image/help.jpg",
    musicianId: Long? = 4,
    musicianName: String? = "The Beatles",
): String = """{"id":$id,"title":"$title","duration":$durationMs,"codec":"flac",""" +
    """"bit_rate":900000,"album_id":${sqlNullInt64Json(albumId)},""" +
    """"album_title":${sqlNullStringJson(albumTitle)},"album_cover":${sqlNullStringJson(albumCover)},""" +
    """"musician_id":${sqlNullInt64Json(musicianId)},""" +
    """"musician_name":${sqlNullStringJson(musicianName)}}"""

/** A `GET /music/tracks` window; `has_more` is the cursor, `total` the library count. */
fun tracksJson(
    tracks: List<String>,
    total: Long = tracks.size.toLong(),
    offset: Long = 0,
    limit: Long = 50,
    hasMore: Boolean = false,
): String = """{"error":false,"message":"tracks","data":{"tracks":[${tracks.joinToString(",")}],""" +
    """"total":$total,"offset":$offset,"limit":$limit,"has_more":$hasMore}}"""

fun shuffleTracksJson(vararg tracks: String): String =
    """{"error":false,"message":"shuffle","data":{"tracks":[${tracks.joinToString(",")}]}}"""

fun likedTrackIdsJson(vararg ids: Long): String =
    """{"error":false,"message":"liked ids","data":{"liked_track_ids":[${ids.joinToString(",")}]}}"""

fun trackLikeToggleJson(trackId: Long = 900, isLiked: Boolean = true): String =
    """{"error":false,"message":"like toggled","data":{"track_id":$trackId,"is_liked":$isLiked}}"""

fun musicStatsJson(albums: Long = 12, tracks: Long = 150, musicians: Long = 9): String =
    """{"error":false,"message":"stats","data":{"total_albums":$albums,"total_tracks":$tracks,""" +
    """"total_musicians":$musicians}}"""

/**
 * One `GET /tmdb/movies/in-theaters` list entry. TMDB fields are plain values, not `sql.Null*`
 * wrappers; every field the contract requires is emitted even though the model maps a subset.
 */
fun theaterMovieJson(
    id: Int = 1,
    title: String = "Heat 2",
    releaseDate: String = "2026-08-01",
    posterPath: String = "/heat2.jpg",
    voteAverage: Double = 7.9,
): String = """{"id":$id,"title":"$title","original_title":"$title",""" +
    """"overview":"A prequel and sequel.","release_date":"$releaseDate",""" +
    """"poster_path":"$posterPath","backdrop_path":"/heat2-backdrop.jpg",""" +
    """"popularity":100.5,"vote_average":$voteAverage,"vote_count":1000,"adult":false,""" +
    """"original_language":"en","genre_ids":[80,18],"video":false}"""

fun theaterMoviesJson(vararg movies: String): String =
    """{"error":false,"message":"movies in theaters","data":{"movies":[${movies.joinToString(",")}]}}"""

/**
 * `GET /tmdb/movies/{id}` payload — the in-theaters detail screen's one read. The server marshals
 * plain Go values rather than `sql.Null*` wrappers, so only the lists can arrive as `null` (which
 * the nullable parameters here reproduce); a string it has nothing for arrives as `""`.
 */
fun tmdbMovieJson(
    id: Int = 21,
    title: String = "Heat 2",
    overview: String = "A prequel and a sequel.",
    releaseDate: String = "2026-08-01",
    posterPath: String = "/heat2.jpg",
    backdropPath: String = "/heat2-backdrop.jpg",
    voteAverage: Double = 7.9,
    runtime: Long = 170,
    status: String = "Released",
    tagline: String = "A Los Angeles crime saga.",
    budget: Long = 60_000_000,
    revenue: Long = 187_436_818,
    originalLanguage: String = "en",
    genres: List<String>? = listOf(tmdbGenreJson(), tmdbGenreJson(id = 18, name = "Drama")),
    productionCompanies: List<String>? = listOf(tmdbProductionCompanyJson()),
    cast: List<String>? = emptyList(),
    crew: List<String>? = emptyList(),
    videos: List<String>? = emptyList(),
    releaseDates: List<String>? = listOf(tmdbCountryReleaseDatesJson()),
): String = """
    {"error":false,"message":"tmdb movie","data":{"movie":{
      "id":$id,"title":"$title","original_title":"$title",
      "overview":"$overview","release_date":"$releaseDate",
      "poster_path":"$posterPath",
      "backdrop_path":"$backdropPath",
      "popularity":1831.2,"vote_average":$voteAverage,"vote_count":1829,"adult":false,
      "original_language":"$originalLanguage","genre_ids":null,"video":false,
      "runtime":$runtime,"status":"$status","tagline":"$tagline",
      "budget":$budget,"revenue":$revenue,"homepage":"","imdb_id":"tt0113277",
      "production_companies":${jsonArrayOrNull(productionCompanies)},
      "genres":${jsonArrayOrNull(genres)},
      "credits":{"cast":${jsonArrayOrNull(cast)},"crew":${jsonArrayOrNull(crew)}},
      "videos":{"results":${jsonArrayOrNull(videos)}},
      "release_dates":{"results":${jsonArrayOrNull(releaseDates)}}
    }}}
""".trimIndent()

fun tmdbGenreJson(id: Int = 80, name: String = "Crime"): String = """{"id":$id,"name":"$name"}"""

fun tmdbProductionCompanyJson(
    id: Int = 508,
    name: String = "Regency Enterprises",
): String = """{"id":$id,"logo_path":"/regency.png","name":"$name","origin_country":"US"}"""

fun tmdbCastJson(
    id: Int = 100,
    name: String = "Al Pacino",
    character: String = "Vincent Hanna",
    profilePath: String = "/pacino.jpg",
    order: Int = 0,
): String = """{"id":$id,"name":"$name","character":"$character",""" +
    """"profile_path":"$profilePath","order":$order}"""

fun tmdbCrewJson(
    id: Int = 200,
    name: String = "Michael Mann",
    job: String = "Director",
    department: String = "Directing",
): String = """{"id":$id,"name":"$name","job":"$job","department":"$department",""" +
    """"profile_path":"/mann.jpg"}"""

fun tmdbVideoJson(
    id: String = "v1",
    key: String = "0xbkYZbdIVw",
    name: String = "Official Trailer",
    site: String = "YouTube",
    type: String = "Trailer",
): String = """{"id":"$id","key":"$key","name":"$name","site":"$site","type":"$type",""" +
    """"official":true}"""

fun tmdbCountryReleaseDatesJson(
    country: String = "US",
    certifications: List<String> = listOf("R"),
): String = """{"iso_3166_1":"$country","release_dates":[""" +
    certifications.joinToString(",") { """{"certification":"$it"}""" } +
    "]}"

private fun jsonArrayOrNull(values: List<String>?): String =
    values?.joinToString(",", prefix = "[", postfix = "]") ?: "null"

/**
 * `GET /movies/details/{id}` payload: the movie plus its related lists. The lists default empty;
 * details-screen tests pass populated entries from the builders below.
 */
fun movieDetailsJson(
    id: Long = 1,
    title: String = "Heat",
    backdropPath: String? = "/heat-backdrop.jpg",
    overview: String? = "Obsessive master thief Neil McCauley leads a top-notch crew.",
    year: Long? = 1995,
    certification: String? = "R",
    runTimeMinutes: Long? = 170,
    criticRating: Double? = 8.2,
    posterPath: String? = "/heat.jpg",
    tagLine: String? = "A Los Angeles crime saga.",
    releaseDate: String? = "1995-12-15",
    language: String? = "en",
    budget: Double? = 60000000.0,
    revenue: Double? = 187436818.0,
    cast: List<String> = emptyList(),
    crew: List<String> = emptyList(),
    genres: List<String> = emptyList(),
    productionCompanies: List<String> = emptyList(),
    extraVideos: List<String> = emptyList(),
): String = """
    {"error":false,"message":"movie details","data":{
      "movie":{
        "id":$id,"title":"$title","adult":false,
        "poster_path":${sqlNullStringJson(posterPath)},
        "backdrop_path":${sqlNullStringJson(backdropPath)},
        "overview":${sqlNullStringJson(overview)},
        "tag_line":${sqlNullStringJson(tagLine)},
        "release_date":${sqlNullStringJson(releaseDate)},
        "language":${sqlNullStringJson(language)},
        "year":${sqlNullInt64Json(year)},
        "certification":${sqlNullStringJson(certification)},
        "run_time":${sqlNullInt64Json(runTimeMinutes)},
        "critic_rating":${sqlNullFloat64Json(criticRating)},
        "budget":${sqlNullFloat64Json(budget)},
        "revenue":${sqlNullFloat64Json(revenue)}
      },
      "cast":[${cast.joinToString(",")}],
      "crew":[${crew.joinToString(",")}],
      "genres":[${genres.joinToString(",")}],
      "production_companies":[${productionCompanies.joinToString(",")}],
      "extra_videos":[${extraVideos.joinToString(",")}]
    }}
""".trimIndent()

fun castMemberJson(
    id: Long = 1,
    character: String = "Neil McCauley",
    castOrder: Long = 0,
    artistName: String = "Robert De Niro",
    artistProfile: String? = "/deniro.jpg",
): String = """{"id":$id,"character":"$character","cast_order":$castOrder,""" +
    """"artist_name":"$artistName","artist_profile":${sqlNullStringJson(artistProfile)}}"""

fun crewMemberJson(
    id: Long = 1,
    job: String = "Director",
    department: String = "Directing",
    artistName: String = "Michael Mann",
): String = """{"id":$id,"job":"$job","department":"$department","artist_name":"$artistName"}"""

fun genreJson(id: Long = 1, tag: String = "Crime"): String = """{"id":$id,"tag":"$tag"}"""

fun productionCompanyJson(
    id: Long = 1,
    name: String = "Regency Enterprises",
): String = """{"id":$id,"name":"$name"}"""

fun extraVideoJson(
    id: Long = 1,
    title: String = "Heat - Trailer",
    key: String = "0xbkYZbdIVw",
    type: String = "trailer",
    site: String = "youtube",
): String = """{"id":$id,"title":"$title","key":"$key","type":"$type","site":"$site"}"""

fun videoStreamJson(
    id: Long = 1,
    ownerKey: String = "movie_id",
    codec: String = "hevc",
    width: Long = 3840,
    height: Long = 1600,
    colorTransfer: String? = "smpte2084",
    bitDepth: Long? = 10,
): String = """{"id":$id,"$ownerKey":1,"stream_index":0,"codec":"$codec",""" +
    """"codec_profile":${sqlNullStringJson("Main 10")},"codec_level":${sqlNullInt64Json(153)},""" +
    """"bit_rate":0,"width":$width,"height":$height,""" +
    """"coded_width":${sqlNullInt64Json(width)},"coded_height":${sqlNullInt64Json(height)},""" +
    """"aspect_ratio":${sqlNullStringJson("12:5")},"frame_rate":23.976,""" +
    """"avg_frame_rate":${sqlNullStringJson("24000/1001")},""" +
    """"bit_depth":${sqlNullInt64Json(bitDepth)},"pixel_format":${sqlNullStringJson("yuv420p10le")},""" +
    """"color_range":${sqlNullStringJson("tv")},"color_space":${sqlNullStringJson("bt2020nc")},""" +
    """"color_primaries":${sqlNullStringJson("bt2020")},""" +
    """"color_transfer":${sqlNullStringJson(colorTransfer)},""" +
    """"field_order":${sqlNullStringJson(null)},"rotation":${sqlNullInt64Json(null)},""" +
    """"language":${sqlNullStringJson(null)},"title":${sqlNullStringJson(null)}}"""

fun audioStreamJson(
    id: Long = 1,
    ownerKey: String = "movie_id",
    codec: String = "dts",
    channels: Long = 6,
    channelLayout: String? = "5.1(side)",
    language: String? = "eng",
    isDefault: Boolean = true,
): String = """{"id":$id,"$ownerKey":1,"stream_index":1,"codec":"$codec",""" +
    """"codec_profile":${sqlNullStringJson("DTS-HD MA")},"bit_rate":0,""" +
    """"sample_rate":${sqlNullInt64Json(48000)},"channels":$channels,""" +
    """"channel_layout":${sqlNullStringJson(channelLayout)},""" +
    """"language":${sqlNullStringJson(language)},"title":${sqlNullStringJson(null)},""" +
    """"is_default":$isDefault}"""

fun subtitleJson(
    id: Long = 1,
    ownerKey: String = "movie_id",
    codec: String = "subrip",
    language: String? = "eng",
    isForced: Boolean = false,
    isDefault: Boolean = false,
): String = """{"id":$id,"$ownerKey":1,"stream_index":2,"codec":"$codec",""" +
    """"language":${sqlNullStringJson(language)},"title":${sqlNullStringJson(null)},""" +
    """"is_forced":$isForced,"is_default":$isDefault}"""

fun chapterJson(
    id: Long = 1,
    title: String = "00:03:13.026",
    startTimeSec: Long = 193,
    ownerKey: String = "movie_id",
): String = """{"id":$id,"title":"$title","start_time":$startTimeSec,"$ownerKey":1}"""

/** `GET /movies/{id}/technical-details` payload; `movie` is the file's playback subset. */
fun technicalDetailsJson(
    mimeType: String = "video/x-matroska",
    videoStreams: List<String> = listOf(videoStreamJson()),
    audioStreams: List<String> = listOf(audioStreamJson()),
    subtitles: List<String> = listOf(subtitleJson()),
    chapters: List<String> = emptyList(),
): String = """
    {"error":false,"message":"technical details","data":{
      "movie":{"file_name":"heat.mkv","size":4000000000,"container":"mkv","mime_type":"$mimeType",
        "run_time":${sqlNullInt64Json(170)},"duration":${sqlNullFloat64Json(10200.0)}},
      "video_streams":[${videoStreams.joinToString(",")}],
      "audio_streams":[${audioStreams.joinToString(",")}],
      "subtitles":[${subtitles.joinToString(",")}],
      "chapters":[${chapters.joinToString(",")}]
    }}
""".trimIndent()

/** `GET /shows/episodes/{id}/technical-details` payload; stream rows carry `file_id`, not `movie_id`. */
fun episodeTechnicalDetailsJson(
    mimeType: String = "video/x-matroska",
    durationSec: Double? = 3300.0,
    videoStreams: List<String> = listOf(videoStreamJson(ownerKey = "file_id")),
    audioStreams: List<String> = listOf(audioStreamJson(ownerKey = "file_id")),
    subtitles: List<String> = listOf(subtitleJson(ownerKey = "file_id")),
    chapters: List<String> = emptyList(),
): String = """
    {"error":false,"message":"technical details","data":{
      "file":{"file_name":"s01e03.mkv","size":2000000000,"container":"mkv","mime_type":"$mimeType",
        "duration":${sqlNullFloat64Json(durationSec)}},
      "video_streams":[${videoStreams.joinToString(",")}],
      "audio_streams":[${audioStreams.joinToString(",")}],
      "subtitles":[${subtitles.joinToString(",")}],
      "chapters":[${chapters.joinToString(",")}]
    }}
""".trimIndent()

/** `GET /shows/episodes/{id}` payload: the episode player's header. */
fun episodePlaybackJson(
    episodeId: Long = 900,
    showId: Long = 40,
    showName: String = "Severance",
    posterPath: String? = "/severance.jpg",
    seasonNumber: Long = 1,
    episodeNumber: Long = 3,
    episodeName: String = "In Perpetuity",
    nextEpisode: String = "null",
): String = """
    {"error":false,"message":"episode","data":{
      "show":{"id":$showId,"name":"$showName","poster_path":${sqlNullStringJson(posterPath)},
        "backdrop_path":${sqlNullStringJson("/severance-backdrop.jpg")}},
      "season":{"season_number":$seasonNumber,"name":"Season $seasonNumber"},
      "episode":{"id":$episodeId,"episode_number":$episodeNumber,"name":"$episodeName",
        "overview":${sqlNullStringJson("Helly's training continues.")},
        "air_date":${sqlNullStringJson("2022-02-25")},"still_path":${sqlNullStringJson("/still.jpg")},
        "tmdb_runtime":${sqlNullInt64Json(55)},"vote_average":${sqlNullFloat64Json(8.1)},
        "vote_count":${sqlNullInt64Json(400)}},
      "next_episode":$nextEpisode
    }}
""".trimIndent()

/** A populated `next_episode`: the episode the player offers and advances to. */
fun upNextEpisodeJson(
    id: Long = 901,
    seasonNumber: Long = 1,
    episodeNumber: Long = 4,
    name: String = "The You You Are",
    stillPath: String? = "/next.jpg",
    progressSec: Double? = null,
    durationSec: Double? = null,
    watched: Boolean = false,
): String = """{"id":$id,"season_number":$seasonNumber,"episode_number":$episodeNumber,""" +
    """"name":"$name","still_path":${sqlNullStringJson(stillPath)},""" +
    """"progress_sec":${sqlNullFloat64Json(progressSec)},"duration_sec":${sqlNullFloat64Json(durationSec)},""" +
    """"watched":$watched}"""

/** `GET …/watch-progress` payload — plain JSON nulls, not `sql.Null*` wrappers. */
fun watchProgressJson(
    progressSec: Double? = null,
    durationSec: Double? = null,
    watched: Boolean = false,
    updatedAt: String? = null,
): String = """{"error":false,"message":"watch progress","data":{""" +
    """"progress_sec":${progressSec ?: "null"},"duration_sec":${durationSec ?: "null"},""" +
    """"watched":$watched,"updated_at":${updatedAt?.let { "\"$it\"" } ?: "null"}}}"""

fun likeStatusJson(isLiked: Boolean = false): String =
    """{"error":false,"message":"like status","data":{"is_liked":$isLiked}}"""

fun likeToggleJson(movieId: Long = 1, isLiked: Boolean = true): String =
    """{"error":false,"message":"like toggled","data":{"movie_id":$movieId,"is_liked":$isLiked}}"""

fun watchedUpdateJson(movieId: Long = 1, watched: Boolean = true): String =
    """{"error":false,"message":"watched updated","data":{"movie_id":$movieId,"watched":$watched}}"""

fun episodeWatchedJson(episodeId: Long = 900, watched: Boolean = true): String =
    """{"error":false,"message":"watched updated","data":{"episode_id":$episodeId,"watched":$watched}}"""

/** `GET /auth/user` payload; `has_pin` is required by the contract. */
/** A minted device token, as login sends it; [status] is the field quick-connect's redeem adds. */
fun deviceTokenJson(token: String = "igd_test", status: String? = null): String = """
    {"error":false,"data":{${status?.let { "\"status\":\"$it\"," }.orEmpty()}"token":"$token","device":{
        "id":9,"name":"Shield","platform":"android_tv","app_version":"0.1.0",
        "created_at":"2026-07-01T00:00:00Z",
        "last_used_at":"2026-07-01T00:01:00Z"
    }}}
""".trimIndent()

fun authUserJson(
    id: Long = 1,
    name: String = "Jose",
    hasPin: Boolean = false,
): String = """
    {"error":false,"message":"user found","data":{"user":{
        "id":$id,"name":"$name","email":"${name.lowercase()}@example.com","is_admin":false,
        "avatar":null,"has_pin":$hasPin,
        "created_at":"2026-01-01T00:00:00Z","updated_at":"2026-01-01T00:00:00Z"
    }}}
""".trimIndent()

/** One category of `GET /search`: its top rows and its full match count. */
fun searchSectionJson(results: List<String>, total: Long = results.size.toLong()): String =
    """{"results":[${results.joinToString(",")}],"total":$total}"""

/** `GET /search`; every category present, empty ones as `{"results":[],"total":0}`. */
fun searchAllJson(
    query: String = "help",
    movies: String = searchSectionJson(emptyList()),
    shows: String = searchSectionJson(emptyList()),
    albums: String = searchSectionJson(emptyList()),
    musicians: String = searchSectionJson(emptyList()),
    tracks: String = searchSectionJson(emptyList()),
): String = """{"error":false,"message":"search","data":{"query":"$query","movies":$movies,""" +
    """"shows":$shows,"albums":$albums,"musicians":$musicians,"tracks":$tracks}}"""

/** One `GET /search/{category}` page; the rows are whatever that category's list route sends. */
fun searchPageJson(
    results: List<String>,
    query: String = "help",
    total: Long = results.size.toLong(),
    page: Long = 1,
    perPage: Long = 48,
    totalPages: Long = 1,
): String = """{"error":false,"message":"search","data":{"query":"$query",""" +
    """"results":[${results.joinToString(",")}],"total":$total,"page":$page,""" +
    """"per_page":$perPage,"total_pages":$totalPages}}"""

/** A `UserSummary`: a room's owner or one of its members. */
fun userSummaryJson(id: Long = 1, name: String = "Maria", avatar: String? = null): String =
    """{"id":$id,"name":"$name","avatar":${avatar?.let { "\"$it\"" }}}"""

/** One `GET /watch-rooms` entry, with the fields the client leaves undecoded. */
fun watchRoomJson(
    id: Long = 1,
    movieTitle: String = "Heat",
    moviePoster: String? = "/heat.jpg",
    owner: String = userSummaryJson(),
    members: List<String> = listOf(owner),
    isOwner: Boolean = true,
): String = """{"id":$id,"movie_id":${id + 100},"movie_title":"$movieTitle",""" +
    """"movie_poster":${moviePoster?.let { "\"$it\"" }},"owner":$owner,""" +
    """"members":[${members.joinToString(",")}],"playback_mode":"direct","is_owner":$isOwner,""" +
    """"created_at":"2026-11-12 18:30:00"}"""

/** `GET /watch-rooms/{id}`: the list item's fields plus the room's fixed tracks. */
fun watchRoomDetailJson(
    id: Long = 1,
    movieId: Long = 101,
    movieTitle: String = "Heat",
    owner: String = userSummaryJson(),
    members: List<String> = listOf(owner),
    playbackMode: String = "remux",
    isOwner: Boolean = true,
    audioTrack: Long = 0,
    subtitleTrack: Long? = null,
): String = """{"error":false,"message":"watch room","data":{"room":{"id":$id,"movie_id":$movieId,""" +
    """"movie_title":"$movieTitle","movie_poster":"/heat.jpg","owner":$owner,""" +
    """"members":[${members.joinToString(",")}],"playback_mode":"$playbackMode",""" +
    """"is_owner":$isOwner,"created_at":"2026-11-12 18:30:00","audio_track":$audioTrack,""" +
    """"subtitle_track":$subtitleTrack}}}"""

fun watchRoomsJson(vararg rooms: String): String =
    """{"error":false,"message":"watch rooms","data":{"rooms":[${rooms.joinToString(",")}]}}"""

/** `POST /watch-rooms`'s answer: the new room's id. */
fun createWatchRoomJson(roomId: Long = 12): String = """{"error":false,"data":{"room_id":$roomId}}"""

/** `GET /users`: everyone a room can invite, as [userSummaryJson]-shaped entries with an email. */
fun inviteUsersJson(vararg users: String): String =
    """{"error":false,"data":{"users":[${users.joinToString(",")}]}}"""
