package com.igloo.blindpenguincoder.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.map
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.withApiBaseUrl
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.RatingBadgeSpec
import com.igloo.blindpenguincoder.core.ui.formatEpisodeCode
import com.igloo.blindpenguincoder.core.ui.formatRemainingTime
import com.igloo.blindpenguincoder.core.ui.formatRuntime
import com.igloo.blindpenguincoder.core.ui.formatSpokenRemainingTime
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.core.ui.joinedLine
import com.igloo.blindpenguincoder.core.ui.orKeepContent
import com.igloo.blindpenguincoder.core.ui.progressFraction
import com.igloo.blindpenguincoder.core.ui.ratingBadgeSpecOrNull
import com.igloo.blindpenguincoder.core.ui.spoken
import com.igloo.blindpenguincoder.core.ui.yearOf
import com.igloo.blindpenguincoder.core.ui.yearText
import com.igloo.blindpenguincoder.data.model.ContinueWatchingItem
import com.igloo.blindpenguincoder.data.model.Movie
import com.igloo.blindpenguincoder.data.model.ShowDetailsData
import com.igloo.blindpenguincoder.data.repository.MovieRepository
import com.igloo.blindpenguincoder.data.repository.MusicRepository
import com.igloo.blindpenguincoder.data.repository.ShowRepository
import com.igloo.blindpenguincoder.feature.auth.toLibraryDisplayMessage
import com.igloo.blindpenguincoder.feature.movies.toPosterItem
import com.igloo.blindpenguincoder.feature.music.AlbumCardUi
import com.igloo.blindpenguincoder.feature.music.toCardUi
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.feature.shared.posterItem
import com.igloo.blindpenguincoder.feature.shows.EpisodePlayLauncher
import com.igloo.blindpenguincoder.feature.shows.EpisodePlayPreparer
import com.igloo.blindpenguincoder.feature.shows.formatSeasonCount
import com.igloo.blindpenguincoder.feature.shows.formatSpokenSeasonCount
import com.igloo.blindpenguincoder.feature.shows.numberedSeasons
import com.igloo.blindpenguincoder.feature.shows.toPosterItem
import com.igloo.blindpenguincoder.images.TmdbImageSize
import com.igloo.blindpenguincoder.images.tmdbImageUrl
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface HomeContinueItem {
    /** A movie id and an episode id can collide, so the kind rides in the low bit. */
    val railKey: Long
    val progressFraction: Float
    val progressDescription: String

    data class Movie(
        val movie: PosterItem,
        override val progressFraction: Float,
        override val progressDescription: String,
    ) : HomeContinueItem {
        override val railKey: Long get() = movie.id * 2
    }

    data class Episode(
        val episodeId: Long,
        val showTitle: String,
        val episodeCode: String,
        val episodeName: String,
        val posterUrl: String?,
        override val progressFraction: Float,
        override val progressDescription: String,
    ) : HomeContinueItem {
        override val railKey: Long get() = episodeId * 2 + 1
        val subtitle: String get() = "$episodeCode · $episodeName"
    }
}

/** §11.3.2: TMDB content, not library content. */
data class HomeTheaterMovie(
    val id: Long,
    val title: String,
    val year: String?,
    val posterUrl: String?,
    val rating: Double?,
)

/** In render order (§11.3). */
enum class HomeRail { ContinueWatching, LatestMovies, LatestShows, LatestAlbums, InTheaters }

/** In page order (§11.3.1). */
enum class HomeHeroKind { Continue, Movie, Show }

/**
 * §11.3.1. [metadataDescription] is composed here so the chips never reach TalkBack one by one;
 * [resumeLabel] is set only for an episode in progress, and [id] is then the episode's.
 */
data class HomeHero(
    val kind: HomeHeroKind,
    val id: Long,
    val title: String,
    val backdropUrl: String?,
    val overview: String?,
    val year: String?,
    val certification: String?,
    val ratingBadge: RatingBadgeSpec?,
    val extent: String?,
    val metadataDescription: String?,
    val posterUrl: String? = null,
    val progressFraction: Float? = null,
    val resumeLabel: String? = null,
)

/** No Error member: a failed page hides. Stays [Loading] until every feature has settled. */
sealed interface HomeHeroState {
    data object Loading : HomeHeroState
    data object Hidden : HomeHeroState
    data class Loaded(val pages: List<HomeHero>) : HomeHeroState
}

data class HomeUiState(
    val hero: HomeHeroState = HomeHeroState.Loading,
    val continueWatching: IglooRailState<HomeContinueItem> = IglooRailState.Loading,
    val latestMovies: IglooRailState<PosterItem> = IglooRailState.Loading,
    val latestShows: IglooRailState<PosterItem> = IglooRailState.Loading,
    val latestAlbums: IglooRailState<AlbumCardUi> = IglooRailState.Loading,
    val inTheaters: IglooRailState<HomeTheaterMovie> = IglooRailState.Loading,
    val playbackNotice: String? = null,
)

class HomeViewModel(
    private val movies: MovieRepository,
    private val shows: ShowRepository,
    private val music: MusicRepository,
    private val serverUrl: ServerUrlProvider,
    episodePreparer: EpisodePlayPreparer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val loads = mutableMapOf<HomeRail, Job>()

    private val features: MutableMap<HomeHeroKind, Feature> =
        HomeHeroKind.entries.associateWithTo(mutableMapOf()) { Feature.Loading }

    private val episodeLauncher = EpisodePlayLauncher(
        scope = viewModelScope,
        preparer = episodePreparer,
        onNotice = { notice -> _uiState.update { it.copy(playbackNotice = notice) } },
    )

    val playRequests: Flow<VideoPlayRequest> get() = episodeLauncher.playRequests

    /** Driven by the host's start effect, not `init`, so a TV woken days later re-reads. */
    fun refresh() {
        // A stale preparation must not post a notice or open a player behind the cleared state.
        episodeLauncher.reset()
        HomeRail.entries.forEach { load(it, userInitiated = false) }
    }

    fun refreshContinueWatching() {
        loadContinueWatching(userInitiated = false)
    }

    fun retry(rail: HomeRail) = load(rail, userInitiated = true)

    private fun load(rail: HomeRail, userInitiated: Boolean) = when (rail) {
        HomeRail.ContinueWatching -> loadContinueWatching(userInitiated)
        HomeRail.LatestMovies -> loadLatestMovies(userInitiated)
        HomeRail.LatestShows -> loadLatestShows(userInitiated)
        HomeRail.LatestAlbums -> loadLatestAlbums(userInitiated)
        HomeRail.InTheaters -> loadInTheaters(userInitiated)
    }

    private fun loadContinueWatching(userInitiated: Boolean) {
        if (userInitiated) {
            _uiState.update { it.copy(continueWatching = IglooRailState.Loading) }
            setFeature(HomeHeroKind.Continue, Feature.Loading)
        }
        launchLoad(HomeRail.ContinueWatching) {
            // Server order is the contract (most recently watched first); do not re-sort.
            val result = movies.continueWatching().withApiBaseUrl(serverUrl)
            val next = result.toRailState { (inProgress, apiBaseUrl) ->
                inProgress.mapNotNull { item -> toContinueItem(item, apiBaseUrl) }
            }
            _uiState.update {
                it.copy(
                    continueWatching = next.orKeepContent(
                        it.continueWatching,
                        keep = !userInitiated,
                    ),
                )
            }
            // §11.3.1: lead page and rail share one response, so they never name different titles.
            when (result) {
                is ApiResult.Failure -> hideFeatureOrKeep(HomeHeroKind.Continue, userInitiated)
                is ApiResult.Success -> {
                    val (inProgress, apiBaseUrl) = result.value
                    val lead = inProgress.firstNotNullOfOrNull { item ->
                        toContinueItem(item, apiBaseUrl)
                            ?.let { card -> toContinueHero(item, card, apiBaseUrl) }
                    }
                    setFeature(HomeHeroKind.Continue, lead?.let(Feature::Loaded) ?: Feature.Hidden)
                }
            }
        }
    }

    private fun toContinueHero(
        item: ContinueWatchingItem,
        card: HomeContinueItem,
        apiBaseUrl: String,
    ): HomeHero {
        val remaining = formatRemainingTime(item.progressSec, item.durationSec)
        val year = yearText((card as? HomeContinueItem.Movie)?.movie?.year)
        val episode = card as? HomeContinueItem.Episode
        return HomeHero(
            kind = HomeHeroKind.Continue,
            id = item.id,
            title = item.title,
            backdropUrl = heroBackdropUrl(apiBaseUrl, item.backdropPath.orNull()),
            overview = item.overview.orNullIfBlank(),
            year = year,
            certification = null,
            ratingBadge = null,
            extent = joinedLine(listOfNotNull(episode?.subtitle, remaining), " · "),
            metadataDescription = listOfNotNull(
                year,
                episode?.episodeCode,
                episode?.episodeName,
                card.progressDescription,
            ).joinToString(", "),
            posterUrl = heroPosterUrl(apiBaseUrl, item.posterPath.orNull()),
            progressFraction = card.progressFraction,
            resumeLabel = episode?.let { continueEpisodeActionLabel(it) },
        )
    }

    private fun toContinueItem(item: ContinueWatchingItem, apiBaseUrl: String): HomeContinueItem? {
        val fraction = progressFraction(item.progressSec, item.durationSec)
        val description = formatSpokenRemainingTime(item.progressSec, item.durationSec)
        return when {
            item.isMovie -> HomeContinueItem.Movie(
                movie = posterItem(
                    id = item.id,
                    title = item.title,
                    posterPath = item.posterPath,
                    year = item.year,
                    apiBaseUrl = apiBaseUrl,
                ),
                progressFraction = fraction,
                progressDescription = description,
            )
            item.isEpisode -> HomeContinueItem.Episode(
                episodeId = item.id,
                showTitle = item.title,
                // A row missing one cannot be named honestly, so it is dropped.
                episodeCode = formatEpisodeCode(
                    seasonNumber = item.seasonNumber ?: return null,
                    episodeNumber = item.episodeNumber ?: return null,
                ),
                episodeName = item.episodeName ?: return null,
                posterUrl = tmdbImageUrl(apiBaseUrl, TmdbImageSize.W500, item.posterPath.orNull()),
                progressFraction = fraction,
                progressDescription = description,
            )
            else -> null
        }
    }

    /** The card shows progress under a resume rail, so the player resumes without asking. */
    fun resumeEpisode(episodeId: Long) = episodeLauncher.launch(episodeId, promptForResume = false)

    private fun loadLatestMovies(userInitiated: Boolean) {
        if (userInitiated) {
            _uiState.update { it.copy(latestMovies = IglooRailState.Loading) }
            setFeature(HomeHeroKind.Movie, Feature.Loading)
        }
        launchLoad(HomeRail.LatestMovies) {
            val result = movies.latestMovies()
            val next = result.withApiBaseUrl(serverUrl).toRailState { (latest, apiBaseUrl) ->
                latest.map { it.toPosterItem(apiBaseUrl) }
            }
            // Rail first, so the list is on screen while the hero's details request runs.
            _uiState.update {
                it.copy(latestMovies = next.orKeepContent(it.latestMovies, keep = !userInitiated))
            }
            loadFeature(HomeHeroKind.Movie, result, userInitiated) { newest ->
                movies.movieDetails(newest.id).withApiBaseUrl(serverUrl)
                    .map { (details, apiBaseUrl) -> toMovieHero(details.movie, apiBaseUrl) }
            }
        }
    }

    private fun loadLatestShows(userInitiated: Boolean) {
        if (userInitiated) {
            _uiState.update { it.copy(latestShows = IglooRailState.Loading) }
            setFeature(HomeHeroKind.Show, Feature.Loading)
        }
        launchLoad(HomeRail.LatestShows) {
            val result = shows.latestShows()
            val next = result.withApiBaseUrl(serverUrl).toRailState { (latest, apiBaseUrl) ->
                // Server order (newest first, capped at 12) is the contract.
                latest.map { it.toPosterItem(apiBaseUrl) }
            }
            _uiState.update {
                it.copy(latestShows = next.orKeepContent(it.latestShows, keep = !userInitiated))
            }
            loadFeature(HomeHeroKind.Show, result, userInitiated) { newest ->
                shows.showDetails(newest.id).withApiBaseUrl(serverUrl)
                    .map { (details, apiBaseUrl) -> toShowHero(details, apiBaseUrl) }
            }
        }
    }

    private fun loadLatestAlbums(userInitiated: Boolean) {
        if (userInitiated) {
            _uiState.update { it.copy(latestAlbums = IglooRailState.Loading) }
        }
        launchLoad(HomeRail.LatestAlbums) {
            // Server order is the contract: SimpleAlbum has no timestamp to sort by.
            val next = music.latestAlbums().toRailState { albums -> albums.map { it.toCardUi() } }
            _uiState.update {
                it.copy(latestAlbums = next.orKeepContent(it.latestAlbums, keep = !userInitiated))
            }
        }
    }

    private fun loadInTheaters(userInitiated: Boolean) {
        if (userInitiated) {
            _uiState.update { it.copy(inTheaters = IglooRailState.Loading) }
        }
        launchLoad(HomeRail.InTheaters) {
            val next = movies.moviesInTheaters().withApiBaseUrl(serverUrl)
                .toRailState { (theater, apiBaseUrl) ->
                    theater
                        // TMDB's order is no contract: newest first, like the web.
                        .sortedByDescending { it.releaseDate }
                        .map { movie ->
                            HomeTheaterMovie(
                                id = movie.id.toLong(),
                                title = movie.title,
                                year = yearOf(movie.releaseDate),
                                posterUrl = tmdbImageUrl(
                                    apiBaseUrl = apiBaseUrl,
                                    size = TmdbImageSize.W500,
                                    path = movie.posterPath,
                                ),
                                // TMDB sends 0 for an unrated movie; the card must not badge "0.0".
                                rating = movie.voteAverage.takeIf { it > 0 },
                            )
                        }
                }
            _uiState.update {
                it.copy(inTheaters = next.orKeepContent(it.inTheaters, keep = !userInitiated))
            }
        }
    }

    /** §11.3.1: the subject comes from the rail's own response, so its Retry re-runs the page. */
    private suspend fun <T> loadFeature(
        kind: HomeHeroKind,
        latest: ApiResult<List<T>>,
        userInitiated: Boolean,
        hero: suspend (newest: T) -> ApiResult<HomeHero>,
    ) {
        val newest = when (latest) {
            is ApiResult.Failure -> {
                hideFeatureOrKeep(kind, userInitiated)
                return
            }
            is ApiResult.Success -> latest.value.firstOrNull() ?: run {
                setFeature(kind, Feature.Hidden)
                return
            }
        }
        when (val page = hero(newest)) {
            is ApiResult.Success -> setFeature(kind, Feature.Loaded(page.value))
            is ApiResult.Failure -> hideFeatureOrKeep(kind, userInitiated)
        }
    }

    private fun hideFeatureOrKeep(kind: HomeHeroKind, userInitiated: Boolean) {
        if (!userInitiated && features.getValue(kind) is Feature.Loaded) return
        setFeature(kind, Feature.Hidden)
    }

    private fun setFeature(kind: HomeHeroKind, feature: Feature) {
        features[kind] = feature
        val slots = HomeHeroKind.entries.map { features.getValue(it) }
        val loaded = slots.filterIsInstance<Feature.Loaded>().map { it.hero }
        // The movie in progress already leads; its Recently Added page would say it twice.
        val leadMovieId = loaded.firstOrNull { it.kind == HomeHeroKind.Continue }
            ?.takeIf { it.resumeLabel == null }?.id
        val pages = loaded.filterNot { it.kind == HomeHeroKind.Movie && it.id == leadMovieId }
        val hero = when {
            slots.any { it is Feature.Loading } -> HomeHeroState.Loading
            pages.isEmpty() -> HomeHeroState.Hidden
            else -> HomeHeroState.Loaded(pages)
        }
        _uiState.update { it.copy(hero = hero) }
    }

    /** Without the cancel, an older in-flight response can land last and overwrite a newer one. */
    private fun launchLoad(rail: HomeRail, block: suspend () -> Unit) {
        loads[rail]?.cancel()
        loads[rail] = viewModelScope.launch { block() }
    }

    private fun <T, R> ApiResult<T>.toRailState(map: (T) -> List<R>): IglooRailState<R> =
        when (this) {
            is ApiResult.Success -> IglooRailState.Loaded(map(value))
            is ApiResult.Failure -> IglooRailState.Error(error.toLibraryDisplayMessage())
        }

    private fun toMovieHero(movie: Movie, apiBaseUrl: String): HomeHero {
        val ratingBadge = ratingBadgeSpecOrNull(movie.criticRating?.orNull())
        val certification = movie.certification?.orNullIfBlank()
        val year = yearText(movie.year?.orNull())
        val runtime = movie.runTime?.orNull()?.takeIf { it > 0 }
        return HomeHero(
            kind = HomeHeroKind.Movie,
            id = movie.id,
            title = movie.title,
            backdropUrl = heroBackdropUrl(apiBaseUrl, movie.backdropPath?.orNull()),
            overview = movie.overview?.orNullIfBlank(),
            year = year,
            certification = certification,
            ratingBadge = ratingBadge,
            extent = runtime?.let(::formatRuntime),
            metadataDescription = heroMetadataDescription(
                ratingBadge = ratingBadge,
                certification = certification,
                year = year,
                spokenExtent = runtime?.let { formatSpokenTime(it * 60.0) },
            ),
            posterUrl = heroPosterUrl(apiBaseUrl, movie.posterPath?.orNull()),
        )
    }

    private fun toShowHero(details: ShowDetailsData, apiBaseUrl: String): HomeHero {
        val show = details.show
        val ratingBadge = ratingBadgeSpecOrNull(show.voteAverage.orNull())
        val certification = show.certification.orNullIfBlank()
        val year = yearText(show.premiereYear.orNull())
        val seasons = details.seasons.numberedSeasons().size.toLong().takeIf { it > 0 }
        return HomeHero(
            kind = HomeHeroKind.Show,
            id = show.id,
            title = show.name,
            backdropUrl = heroBackdropUrl(apiBaseUrl, show.backdropPath.orNull()),
            overview = show.overview.orNullIfBlank(),
            year = year,
            certification = certification,
            ratingBadge = ratingBadge,
            extent = seasons?.let { formatSeasonCount(it) },
            metadataDescription = heroMetadataDescription(
                ratingBadge = ratingBadge,
                certification = certification,
                year = year,
                spokenExtent = seasons?.let { formatSpokenSeasonCount(it) },
            ),
            posterUrl = heroPosterUrl(apiBaseUrl, show.posterPath.orNull()),
        )
    }

    // w1280 for a pane-width backdrop (section 11.3.1); w500 would upscale visibly at 10ft.
    private fun heroBackdropUrl(apiBaseUrl: String, path: String?): String? =
        tmdbImageUrl(apiBaseUrl = apiBaseUrl, size = TmdbImageSize.W1280, path = path)

    // The rails' own poster size, so the stand-in is usually a decode of a file already cached.
    private fun heroPosterUrl(apiBaseUrl: String, path: String?): String? =
        tmdbImageUrl(apiBaseUrl = apiBaseUrl, size = TmdbImageSize.W500, path = path)
}

internal fun continueEpisodeActionLabel(episode: HomeContinueItem.Episode): String =
    "Resume ${episode.showTitle} ${episode.episodeCode}"

private sealed interface Feature {
    data object Loading : Feature
    data object Hidden : Feature
    data class Loaded(val hero: HomeHero) : Feature
}

/** Zeros are guarded upstream: TMDB's "no data" arrives as 0, and must not read "0.0". */
internal fun heroMetadataDescription(
    ratingBadge: RatingBadgeSpec?,
    certification: String?,
    year: String?,
    spokenExtent: String?,
): String? = listOfNotNull(
    ratingBadge?.spoken(),
    certification,
    year,
    spokenExtent,
)
    .joinToString(", ")
    .ifEmpty { null }
