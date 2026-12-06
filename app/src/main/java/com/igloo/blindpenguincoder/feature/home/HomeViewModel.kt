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

/** One Continue Watching card: a movie or a TV episode, each with its progress ready to draw. */
sealed interface HomeContinueItem {
    /**
     * The rail's `Long` item key. A movie id and an episode id can collide, so the kind rides
     * in the low bit: a movie is `id * 2`, an episode `id * 2 + 1`.
     */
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

    /** Wears the show's poster so the rail keeps one aspect; the episode is named below it. */
    data class Episode(
        val episodeId: Long,
        val showTitle: String,
        /** "S1 E3" */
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

/** A theater movie ready to render (section 11.3.2) — TMDB content, not library content. */
data class HomeTheaterMovie(
    val id: Long,
    val title: String,
    val year: String?,
    val posterUrl: String?,
    val rating: Double?,
)

/** The rails Home renders, in the order it renders them (docs/design-system.md section 11.3). */
enum class HomeRail { ContinueWatching, LatestMovies, LatestShows, LatestAlbums, InTheaters }

/**
 * What a hero page features, in the order the pages stand (section 11.3.1): what is in progress
 * first — the web billboard's lead — then the newest movie and the newest show.
 */
enum class HomeHeroKind { Continue, Movie, Show }

/**
 * One featured title, render-ready (section 11.3.1). Every field but kind, id and title may be
 * absent. [extent] is what the title runs to — "2h 50m" for a movie, "3 Seasons" for a show —
 * and [metadataDescription] is the metadata row's one spoken sentence, composed here so the chips
 * the row draws never reach TalkBack one by one.
 *
 * The [HomeHeroKind.Continue] page alone carries the last two. [progressFraction] is how far in
 * the title is, drawn as a strip under the metadata, whose [extent] there ends in the time left.
 * [resumeLabel] is set when what is in progress is an episode — [id] is then the episode's — and
 * names the press for TalkBack in its Continue Watching card's words: the press resumes it, as
 * the card's does, where a movie's opens the movie's page.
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
    /** Stands in for a missing backdrop, blurred (section 3.2). */
    val posterUrl: String? = null,
    val progressFraction: Float? = null,
    val resumeLabel: String? = null,
)

/**
 * No Error member on purpose: a hero page that cannot load hides instead. The movie and show
 * pages share their Recently Added rails' data and Retry. A details failure affects
 * only its hero page; the rail's cards remain available.
 *
 * [Loaded] holds one page per feature that loaded, in [HomeHeroKind]'s order, less the newest
 * movie's page when that movie is the one in progress and already leads. The hero stays [Loading]
 * until every feature has settled, so a page never appears or disappears under the user's focus
 * mid-load and the announced "1 of 2" is right from the first word.
 */
sealed interface HomeHeroState {
    data object Loading : HomeHeroState
    data object Hidden : HomeHeroState
    data class Loaded(val pages: List<HomeHero>) : HomeHeroState
}

/** Everything Home draws. One object, so a new rail does not re-thread every composable. */
data class HomeUiState(
    val hero: HomeHeroState = HomeHeroState.Loading,
    val continueWatching: IglooRailState<HomeContinueItem> = IglooRailState.Loading,
    val latestMovies: IglooRailState<PosterItem> = IglooRailState.Loading,
    val latestShows: IglooRailState<PosterItem> = IglooRailState.Loading,
    val latestAlbums: IglooRailState<AlbumCardUi> = IglooRailState.Loading,
    val inTheaters: IglooRailState<HomeTheaterMovie> = IglooRailState.Loading,
    /** Why the last episode press did not reach the player; cleared by the next press. */
    val playbackNotice: String? = null,
)

class HomeViewModel(
    private val movies: MovieRepository,
    private val shows: ShowRepository,
    private val music: MusicRepository,
    private val serverUrl: ServerUrlProvider,
    /** Shared with the show page and the player, so every surface prepares an episode the same way. */
    episodePreparer: EpisodePlayPreparer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val loads = mutableMapOf<HomeRail, Job>()

    /** Each featured title's own load state; [HomeHeroState] is composed from them in order. */
    private val features: MutableMap<HomeHeroKind, Feature> =
        HomeHeroKind.entries.associateWithTo(mutableMapOf()) { Feature.Loading }

    // The notice it posts is Home's own.
    private val episodeLauncher = EpisodePlayLauncher(
        scope = viewModelScope,
        preparer = episodePreparer,
        onNotice = { notice -> _uiState.update { it.copy(playbackNotice = notice) } },
    )

    /** An episode ready to play, once its preparation succeeded; the host opens the player. */
    val playRequests: Flow<VideoPlayRequest> get() = episodeLauncher.playRequests

    /**
     * Re-reads every rail. Driven by the host's start effect rather than `init`, so a TV woken
     * from standby days later does not keep showing the library as it was when the session began.
     */
    fun refresh() {
        // The refresh owns the notice: a preparation from before the app left the foreground
        // must not post one, or open a player, behind the cleared state — nor may one already
        // built but not yet delivered, which a recreated host would otherwise pick up.
        episodeLauncher.reset()
        HomeRail.entries.forEach { load(it, userInitiated = false) }
    }

    /** Refreshes only the rail a watched mutation can change, retaining loaded cards in place. */
    fun refreshContinueWatching() {
        loadContinueWatching(userInitiated = false)
    }

    /** The Retry the error state offers. Unlike [refresh] there is no content to protect. */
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
            // Server order is the contract (most recently watched first) — do not re-sort.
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
            // The hero's lead page is the rail's first card (section 11.3.1): one response, so
            // the two can never name different titles.
            when (result) {
                is ApiResult.Failure -> hideFeatureOrKeep(HomeHeroKind.Continue, userInitiated)
                is ApiResult.Success -> {
                    val (inProgress, apiBaseUrl) = result.value
                    val lead = inProgress.firstNotNullOfOrNull { item ->
                        toContinueItem(item, apiBaseUrl)
                            ?.let { card -> toContinueHero(item, card, apiBaseUrl) }
                    }
                    // Nothing in progress has no page to protect: hide unconditionally.
                    setFeature(HomeHeroKind.Continue, lead?.let(Feature::Loaded) ?: Feature.Hidden)
                }
            }
        }
    }

    /** [card] as the hero's lead page; the response's own backdrop and overview fill it. */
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
                // The contract requires all three on an episode; a row missing one cannot be
                // named honestly, so it is dropped rather than drawn with a broken subtitle.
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

    /**
     * A Continue Watching episode card's press: the launcher prepares the episode and, once its
     * reads land, emits the request the host opens the player with. The card is drawn with its
     * progress bar under a rail named for resuming, so the player resumes without asking again.
     */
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
                // Preserve the server's newest-first order and cap of 12.
                latest.map { it.toPosterItem(apiBaseUrl) }
            }
            // Publish the rail before enriching its first show for the hero.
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
            // Server order is the contract (newest first) — do not re-sort. SimpleAlbum carries
            // no timestamp, so the route's own order is the only recency the client can show.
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
                        // The TMDB route's order is not a contract the way the library rails' is;
                        // newest release first, matching the web client's own client-side sort.
                        // "YYYY-MM-DD" dates sort correctly as strings.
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

    /**
     * A hero page features the newest addition of its kind (section 11.3.1), so its subject comes
     * out of the rail's own response — one source, and the rail's Retry re-runs the page for free.
     * Only the backdrop, overview, and metadata need the second request, [hero], made within the
     * same cancellable job.
     */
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
                // An empty library has no page to protect: hide unconditionally.
                setFeature(kind, Feature.Hidden)
                return
            }
        }
        when (val page = hero(newest)) {
            is ApiResult.Success -> setFeature(kind, Feature.Loaded(page.value))
            is ApiResult.Failure -> hideFeatureOrKeep(kind, userInitiated)
        }
    }

    /** The hero's [orKeepContent]: a background refresh that fails leaves a loaded page alone. */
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

    /**
     * A foreground refresh can arrive while the previous one is still in flight; without this
     * the older response can land last and overwrite the newer one.
     */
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

/** What a press on an episode in progress does, for TalkBack: its card's label and the hero's. */
internal fun continueEpisodeActionLabel(episode: HomeContinueItem.Episode): String =
    "Resume ${episode.showTitle} ${episode.episodeCode}"

/** One featured title's own load state, before the hero composes its pages (section 11.3.1). */
private sealed interface Feature {
    data object Loading : Feature
    data object Hidden : Feature
    data class Loaded(val hero: HomeHero) : Feature
}

/**
 * The hero's metadata row as one sentence, in the order the row draws it: rating badge,
 * certification chip, then the year and extent. Every field is guarded against zero upstream —
 * the scraper writes TMDB's "no data" as a valid 0, and an unrated title must not read "0.0".
 */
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
