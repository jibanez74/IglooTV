package com.igloo.blindpenguincoder.feature.shows

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.RatingBadgeSpec
import com.igloo.blindpenguincoder.core.ui.orKeepContent
import com.igloo.blindpenguincoder.data.model.ShowEpisode
import com.igloo.blindpenguincoder.data.repository.ShowRepository
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import com.igloo.blindpenguincoder.feature.auth.toLibraryDisplayMessage
import com.igloo.blindpenguincoder.feature.shared.CastMemberUi
import com.igloo.blindpenguincoder.feature.shared.CrewEntry
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.ExtraVideoUi
import com.igloo.blindpenguincoder.feature.shared.FactUi
import com.igloo.blindpenguincoder.feature.shared.ProgressUi
import com.igloo.blindpenguincoder.feature.shared.errorOrKeep
import com.igloo.blindpenguincoder.feature.shared.heroInfoDescription
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SeasonUi(
    val number: Long,
    val label: String,
    val chipText: String,
    val chipDescription: String,
)

data class EpisodeUi(
    val id: Long,
    val title: String,
    val stillUrl: String?,
    val metaLine: String?,
    val overview: String?,
    val watched: Boolean,
    val progressFraction: Float?,
    val description: String,
)

data class PlayTargetUi(
    val episodeId: Long,
    val label: String,
    val spokenLabel: String,
    val actionLabel: String,
    val progress: ProgressUi? = null,
)

data class ShowDetailsUi(
    val id: Long,
    val title: String,
    val tagline: String?,
    val backdropUrl: String?,
    val posterUrl: String?,
    val ratingBadge: RatingBadgeSpec?,
    val certification: String?,
    val status: String?,
    val extentLine: String?,
    val metadataDescription: String,
    val genresLine: String?,
    val overview: String?,
    // Server order: by number, specials last.
    val seasons: List<SeasonUi>,
    val keyCrew: List<CrewEntry>,
    val cast: List<CastMemberUi>,
    val extraVideos: List<ExtraVideoUi>,
    val about: List<FactUi>,
) {
    val heroInfoDescription: String
        get() = heroInfoDescription(title, tagline, metadataDescription, genresLine)
}

// [sequence] tells two landings on the same episode apart; the screen keys its focus move on it.
data class EpisodeLanding(
    val seasonNumber: Long,
    val episodeId: Long,
    val site: EpisodeLaunchSite,
    val sequence: Int,
)

data class ShowDetailsUiState(
    val openShowId: Long? = null,
    val details: DetailsState<ShowDetailsUi> = DetailsState.Loading,
    val selectedSeason: Long? = null,
    val episodes: IglooRailState<EpisodeUi> = IglooRailState.Loading,
    val playTarget: PlayTargetUi? = null,
    val playbackNotice: String? = null,
    val watchedNotice: String? = null,
    val landing: EpisodeLanding? = null,
)

// §11.4.3. Opening holds Loading until the details *and* the first season settle, so Play/Resume
// does not pop into a hero anchored to its bottom edge.
class ShowDetailsViewModel(
    private val shows: ShowRepository,
    private val serverUrl: ServerUrlProvider,
    episodePreparer: EpisodePlayPreparer,
    private val onWatchedStateCommitted: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShowDetailsUiState())
    val uiState: StateFlow<ShowDetailsUiState> = _uiState.asStateFlow()

    private val episodeLauncher = EpisodePlayLauncher(
        scope = viewModelScope,
        preparer = episodePreparer,
        onNotice = { notice -> _uiState.update { it.copy(playbackNotice = notice) } },
    )

    val playRequests: Flow<VideoPlayRequest> get() = episodeLauncher.playRequests

    private var detailsJob: Job? = null
    private val seasonJobs = mutableMapOf<Long, Job>()

    private val seasonCache = mutableMapOf<Long, List<ShowEpisode>>()

    private class WatchedWrite(val before: ShowEpisode, val target: Boolean, val serial: Int)
    private val watchedWrites = mutableMapOf<Long, WatchedWrite>()
    private var writeSerial = 0
    private var landingSequence = 0

    fun open(id: Long) {
        cancelReads()
        _uiState.value = ShowDetailsUiState(openShowId = id)
        loadDetails(id, userInitiated = true)
    }

    // Idempotent: the host closes every detail view model on Back without asking which was up.
    fun close() {
        cancelReads()
        _uiState.value = ShowDetailsUiState()
    }

    fun retry() {
        open(_uiState.value.openShowId ?: return)
    }

    // A failure keeps what is on screen: a TV waking from standby must not swap the page for an
    // error.
    fun refresh() {
        val id = _uiState.value.openShowId ?: return
        // A preparation from before the app left the foreground must not post a notice or open a
        // player.
        episodeLauncher.reset()
        loadDetails(id, userInitiated = false)
    }

    fun selectSeason(seasonNumber: Long) {
        val state = _uiState.value
        if (state.details !is DetailsState.Loaded || state.selectedSeason == seasonNumber) return
        showSeason(seasonNumber, landing = null)
    }

    // A season the show does not list is ignored, so the host's own focus restore stands.
    fun landOnEpisode(seasonNumber: Long, episodeId: Long, site: EpisodeLaunchSite) {
        val state = _uiState.value
        val show = (state.details as? DetailsState.Loaded)?.value ?: return
        if (state.openShowId == null || show.seasons.none { it.number == seasonNumber }) return
        val landing = EpisodeLanding(seasonNumber, episodeId, site, ++landingSequence)
        if (seasonNumber == state.selectedSeason) {
            _uiState.update { it.copy(landing = landing) }
        } else {
            showSeason(seasonNumber, landing)
        }
    }

    private fun showSeason(seasonNumber: Long, landing: EpisodeLanding?) {
        val id = _uiState.value.openShowId ?: return
        val cached = seasonCache[seasonNumber]
        if (cached != null) {
            _uiState.update { it.withSeason(seasonNumber, cached).copy(landing = landing ?: it.landing) }
        } else {
            _uiState.update {
                it.copy(
                    selectedSeason = seasonNumber,
                    episodes = IglooRailState.Loading,
                    playTarget = null,
                    landing = landing ?: it.landing,
                )
            }
            if (seasonJobs[seasonNumber]?.isActive != true) {
                loadSeason(id, seasonNumber, userInitiated = true)
            }
        }
    }

    // The write is not cancelled with the page's reads: a sent PUT commits either way and Home must
    // still hear of it.
    fun setEpisodeWatched(episodeId: Long, watched: Boolean) {
        val state = _uiState.value
        val id = state.openShowId ?: return
        val seasonNumber = state.selectedSeason ?: return
        val current = seasonCache[seasonNumber]?.firstOrNull { it.id == episodeId } ?: return
        val write = WatchedWrite(watchedWrites[episodeId]?.before ?: current, watched, ++writeSerial)
        watchedWrites[episodeId] = write
        replaceCachedEpisode(seasonNumber, current.markedWatched(watched))
        _uiState.update { it.copy(watchedNotice = null) }
        viewModelScope.launch {
            val result = shows.setEpisodeWatched(episodeId, watched)
            if (watchedWrites[episodeId]?.serial != write.serial) return@launch
            watchedWrites.remove(episodeId)
            when (result) {
                is ApiResult.Success -> {
                    onWatchedStateCommitted()
                    val now = _uiState.value
                    if (now.openShowId == id && now.selectedSeason == seasonNumber) {
                        loadSeason(id, seasonNumber, userInitiated = false)
                    }
                }

                is ApiResult.Failure -> if (_uiState.value.openShowId == id) {
                    replaceCachedEpisode(seasonNumber, write.before)
                    _uiState.update {
                        it.copy(watchedNotice = result.error.toFailureNotice("update watched status"))
                    }
                }
            }
        }
    }

    private fun replaceCachedEpisode(seasonNumber: Long, episode: ShowEpisode) {
        val episodes = seasonCache[seasonNumber]?.map { if (it.id == episode.id) episode else it } ?: return
        seasonCache[seasonNumber] = episodes
        if (_uiState.value.selectedSeason == seasonNumber) {
            _uiState.update { it.withSeason(seasonNumber, episodes) }
        }
    }

    fun retrySeason() {
        val state = _uiState.value
        val id = state.openShowId ?: return
        val seasonNumber = state.selectedSeason ?: return
        _uiState.update { it.copy(episodes = IglooRailState.Loading, playTarget = null) }
        loadSeason(id, seasonNumber, userInitiated = true)
    }

    // A control that already said Resume launches without the Resume prompt; one that said Play
    // keeps it, for a position the page did not show.
    fun playEpisode(episodeId: Long) {
        val state = _uiState.value
        if (state.openShowId == null) return
        val resumable = seasonCache[state.selectedSeason]
            ?.firstOrNull { it.id == episodeId }
            ?.isResumable() ?: false
        episodeLauncher.launch(episodeId, promptForResume = !resumable)
    }

    private fun loadDetails(id: Long, userInitiated: Boolean) {
        detailsJob?.cancel()
        detailsJob = viewModelScope.launch {
            val result = shows.showDetails(id)
            if (_uiState.value.openShowId != id) return@launch
            when (result) {
                is ApiResult.Success -> {
                    val details = DetailsState.Loaded(result.value.toUi(apiBaseUrl()))
                    val current = _uiState.value
                    val seasonNumbers = result.value.seasons.map { it.seasonNumber }
                    val selected = current.selectedSeason?.takeIf { it in seasonNumbers }
                        ?: seasonNumbers.firstOrNull()
                    when {
                        selected == null -> {
                            seasonCache.clear()
                            _uiState.update {
                                it.copy(
                                    details = details,
                                    selectedSeason = null,
                                    episodes = IglooRailState.Loaded(emptyList()),
                                    playTarget = null,
                                )
                            }
                        }

                        current.details !is DetailsState.Loaded -> {
                            val episodes = shows.seasonEpisodes(id, selected)
                            if (_uiState.value.openShowId != id) return@launch
                            _uiState.update {
                                it.copy(details = details, selectedSeason = selected)
                            }
                            applySeason(selected, episodes, keepContent = false)
                        }

                        else -> {
                            seasonCache.keys.retainAll { it == selected }
                            val reselected = selected != current.selectedSeason
                            _uiState.update {
                                if (reselected) {
                                    it.copy(
                                        details = details,
                                        selectedSeason = selected,
                                        episodes = IglooRailState.Loading,
                                        playTarget = null,
                                    )
                                } else {
                                    it.copy(details = details)
                                }
                            }
                            loadSeason(id, selected, userInitiated = reselected)
                        }
                    }
                }

                is ApiResult.Failure -> _uiState.update {
                    it.copy(
                        details = it.details.errorOrKeep(
                            result.error.toLibraryDisplayMessage(),
                            userInitiated,
                        ),
                    )
                }
            }
        }
    }

    private fun loadSeason(id: Long, seasonNumber: Long, userInitiated: Boolean) {
        seasonJobs[seasonNumber]?.cancel()
        seasonJobs[seasonNumber] = viewModelScope.launch {
            val result = shows.seasonEpisodes(id, seasonNumber)
            if (_uiState.value.openShowId != id) return@launch
            applySeason(seasonNumber, result, keepContent = !userInitiated)
        }
    }

    // A late answer for a season the user moved off fills the cache without touching the screen.
    private fun applySeason(
        seasonNumber: Long,
        result: ApiResult<List<ShowEpisode>>,
        keepContent: Boolean,
    ) {
        when (result) {
            is ApiResult.Success -> {
                // A read landing mid-write keeps the write's value, so a stale list can't flip the
                // card back.
                val episodes = result.value.map { episode ->
                    watchedWrites[episode.id]?.let { episode.markedWatched(it.target) } ?: episode
                }
                seasonCache[seasonNumber] = episodes
                if (_uiState.value.selectedSeason == seasonNumber) {
                    _uiState.update { it.withSeason(seasonNumber, episodes) }
                }
            }

            is ApiResult.Failure -> _uiState.update {
                if (it.selectedSeason != seasonNumber) return@update it
                val episodes = IglooRailState.Error(result.error.toLibraryDisplayMessage())
                    .orKeepContent(it.episodes, keep = keepContent)
                it.copy(
                    episodes = episodes,
                    playTarget = it.playTarget.takeIf { episodes is IglooRailState.Loaded },
                )
            }
        }
    }

    private fun ShowDetailsUiState.withSeason(
        seasonNumber: Long,
        episodes: List<ShowEpisode>,
    ): ShowDetailsUiState {
        val apiBaseUrl = apiBaseUrl()
        return copy(
            selectedSeason = seasonNumber,
            episodes = IglooRailState.Loaded(episodes.map { it.toUi(apiBaseUrl) }),
            playTarget = seasonPlayTarget(seasonNumber, episodes),
        )
    }

    private fun cancelReads() {
        detailsJob?.cancel()
        detailsJob = null
        seasonJobs.values.forEach { it.cancel() }
        seasonJobs.clear()
        seasonCache.clear()
        // A press on the leaving page must not open a player over whatever comes next.
        episodeLauncher.reset()
    }

    private fun apiBaseUrl(): String = serverUrl.require().apiBaseUrl
}
