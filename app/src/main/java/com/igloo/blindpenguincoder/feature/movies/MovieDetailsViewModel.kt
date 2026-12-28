package com.igloo.blindpenguincoder.feature.movies

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.map
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.ui.RatingBadgeSpec
import com.igloo.blindpenguincoder.core.ui.formatReleaseDate
import com.igloo.blindpenguincoder.core.ui.formatRuntime
import com.igloo.blindpenguincoder.core.ui.joinedLine
import com.igloo.blindpenguincoder.core.ui.ratingBadgeSpecOrNull
import com.igloo.blindpenguincoder.data.model.MovieDetailsData
import com.igloo.blindpenguincoder.data.model.MovieTechnicalDetailsData
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.PrerollTrailer
import com.igloo.blindpenguincoder.data.model.WatchProgress
import com.igloo.blindpenguincoder.data.repository.MovieRepository
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import com.igloo.blindpenguincoder.feature.auth.toLibraryDisplayMessage
import com.igloo.blindpenguincoder.feature.shared.CastCredit
import com.igloo.blindpenguincoder.feature.shared.CastMemberUi
import com.igloo.blindpenguincoder.feature.shared.CrewEntry
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.ExtraVideoUi
import com.igloo.blindpenguincoder.feature.shared.FactUi
import com.igloo.blindpenguincoder.feature.shared.ProgressUi
import com.igloo.blindpenguincoder.feature.shared.castMembers
import com.igloo.blindpenguincoder.feature.shared.errorOrKeep
import com.igloo.blindpenguincoder.feature.shared.heroInfoDescription
import com.igloo.blindpenguincoder.feature.shared.resumeProgressUi
import com.igloo.blindpenguincoder.feature.shared.youTubeExtraVideos
import com.igloo.blindpenguincoder.images.TmdbImageSize
import com.igloo.blindpenguincoder.images.tmdbImageUrl
import com.igloo.blindpenguincoder.playback.model.PlaybackGateResult
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.evaluatePlaybackGate
import com.igloo.blindpenguincoder.playback.model.languageDisplayName
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** [status] is TMDB's release status, which only the in-theaters page has (web parity). */
fun movieAboutFacts(
    production: String?,
    language: String?,
    budget: String?,
    revenue: String?,
    status: String? = null,
): List<FactUi> = listOfNotNull(
    production?.let { FactUi("Production", it) },
    status?.let { FactUi("Status", it) },
    language?.let { FactUi("Original language", it) },
    budget?.let { FactUi("Budget", it) },
    revenue?.let { FactUi("Revenue", it) },
)

data class MovieDetailsUi(
    val id: Long,
    val title: String,
    val tagline: String?,
    val backdropUrl: String?,
    val posterUrl: String?,
    val ratingBadge: RatingBadgeSpec?,
    val certification: String?,
    val mediaBadges: List<String>,
    val runtimeMinutes: Long?,
    val releaseDateText: String?,
    val genresLine: String?,
    val overview: String?,
    val keyCrew: List<CrewEntry>,
    val cast: List<CastMemberUi>,
    val extraVideos: List<ExtraVideoUi>,
    val about: List<FactUi>,
    val progress: ProgressUi?,
    val watched: Boolean?,
    val liked: Boolean?,
    /** The in-theaters page's Play Trailer target (§11.4.2); always null for a library movie. */
    val heroTrailer: ExtraVideoUi? = null,
    /** Null for the in-theaters page, which has no file to configure. */
    val playbackSettings: PlaybackSettingsUi? = null,
    /** §11.10.3. Null until the technical details land, and always for the in-theaters page. */
    val watchRoomPresets: WatchRoomPresets? = null,
) {
    val runtimeText: String? get() = runtimeMinutes?.let(::formatRuntime)

    val metadataDescription: String
        get() = metadataDescription(ratingBadge, certification, mediaBadges, runtimeMinutes, releaseDateText)

    val heroInfoDescription: String
        get() = heroInfoDescription(title, tagline, metadataDescription, genresLine)
}

/**
 * [mutationNotice] follows the user out when Back closes the page (§11.4); [playbackNotice] is
 * the page's alone, since its advice can only be followed here.
 */
data class MovieDetailsUiState(
    val openMovieId: Long? = null,
    val details: DetailsState<MovieDetailsUi> = DetailsState.Loading,
    val mutationNotice: String? = null,
    val playbackNotice: String? = null,
)

private enum class PlaybackReadiness { Pending, Ready, Failed }

/**
 * [readiness] says whether [value] is fresh enough to prepare playback, so a failed refresh keeps
 * the page without letting Play launch from data the server just failed to revalidate.
 */
private data class PlaybackRead<T>(
    val value: T? = null,
    val readiness: PlaybackReadiness = PlaybackReadiness.Pending,
) {
    fun begin(): PlaybackRead<T> = copy(readiness = PlaybackReadiness.Pending)

    fun settle(result: ApiResult<T>): PlaybackRead<T> = when (result) {
        is ApiResult.Success -> PlaybackRead(
            value = result.value,
            readiness = PlaybackReadiness.Ready,
        )
        is ApiResult.Failure -> copy(readiness = PlaybackReadiness.Failed)
    }

    fun freshValueOrNull(): T? = value.takeIf { readiness == PlaybackReadiness.Ready }
}

class MovieDetailsViewModel(
    private val movies: MovieRepository,
    private val serverUrl: ServerUrlProvider,
    private val onWatchedStateCommitted: () -> Unit = {},
    private val onLikeStateCommitted: () -> Unit = {},
    private val canPlayVideoMime: (mimeType: String) -> Boolean,
    private val canPlayAudioMime: (mimeType: String, channels: Int?) -> Boolean,
) : ViewModel() {

    private val _uiState = MutableStateFlow(MovieDetailsUiState())
    val uiState: StateFlow<MovieDetailsUiState> = _uiState.asStateFlow()

    private val playRequestChannel = Channel<VideoPlayRequest>(Channel.CONFLATED)
    val playRequests: Flow<VideoPlayRequest> = playRequestChannel.receiveAsFlow()

    private enum class Read { Details, Technical, Progress, Like, Preroll, PrerollWait }

    private enum class MutationType(val action: String) {
        Watched("update watched status"),
        Like("update like status"),
    }

    private data class MutationIntent(
        val id: Long,
        val movieId: Long,
        val target: Boolean,
    )

    /** Held and mutated by identity, so not a data class. */
    private class MutationState {
        var confirmed: Boolean? = null
        var epoch: Long = 0
        var reconcileAfterDrain: Boolean = false
        var successfulWriteSinceDrain: Boolean = false
        val pending: MutableList<MutationIntent> = mutableListOf()

        val displayed: Boolean?
            get() = pending.lastOrNull()?.target ?: confirmed

        val isSettled: Boolean
            get() = pending.isEmpty() && !reconcileAfterDrain && !successfulWriteSinceDrain
    }

    private val readJobs = mutableMapOf<Read, Job>()
    private val mutationJobs = mutableMapOf<MutationType, Job>()
    private val mutationQueues = MutationType.entries.associateWith { ArrayDeque<MutationIntent>() }
    private val mutationStates = MutationType.entries.associateWith {
        mutableMapOf<Long, MutationState>()
    }
    private var nextMutationId = 0L

    // The page's requests land in any order; each arrival republishes from what has arrived. A
    // response for a movie no longer open is dropped.
    private var wireDetails: MovieDetailsData? = null
    private var technicalRead = PlaybackRead<MovieTechnicalDetailsData>()
    private var progressRead = PlaybackRead<WatchProgress>()
    private var prerollRead = PlaybackRead<List<PrerollTrailer>>()
    private var playIntentPending = false
    /** Belongs to the press, so a refresh that asks for the list again cannot extend the wait. */
    private var waitForPreroll = false

    // Session-only and never persisted. Not cleared with the fragments, so a Retry of the same
    // movie keeps the user's choices.
    private var playbackSelection = PlaybackSelection()

    fun open(movieId: Long) {
        reset(keep = movieId)
        _uiState.value = MovieDetailsUiState(openMovieId = movieId)
        loadAll(movieId, userInitiated = true)
    }

    /**
     * Cancels the in-flight reads but never the mutations: a Watched press followed by Back is a
     * change the user made, and cancelling the PUT would silently drop it.
     */
    fun close() {
        reset(keep = null)
        _uiState.update {
            it.copy(openMovieId = null, details = DetailsState.Loading, playbackNotice = null)
        }
    }

    private fun reset(keep: Long?) {
        cancelReads()
        clearFragments()
        playbackSelection = PlaybackSelection()
        pruneSettledMutations(keep)
    }

    fun retry() {
        val movieId = _uiState.value.openMovieId ?: return
        cancelReads()
        clearFragments()
        _uiState.update { it.copy(details = DetailsState.Loading) }
        loadAll(movieId, userInitiated = true)
    }

    /** A failure keeps what is on screen: a TV waking from standby must not show an error card. */
    fun refresh() {
        val movieId = _uiState.value.openMovieId ?: return
        loadAll(movieId, userInitiated = false)
    }

    /** §9.3. Dropped unless [movieId]'s page is the one open. */
    fun showNotice(movieId: Long, message: String) {
        if (_uiState.value.openMovieId != movieId) return
        setNotice(write = message)
    }

    private fun setNotice(write: String? = null, playback: String? = null) {
        _uiState.update { it.copy(mutationNotice = write, playbackNotice = playback) }
    }

    fun toggleWatched() {
        val movieId = _uiState.value.openMovieId ?: return
        val previous = mutationState(MutationType.Watched, movieId).displayed ?: false
        acceptMutation(MutationType.Watched, movieId, target = !previous)
    }

    fun toggleLike() {
        val movieId = _uiState.value.openMovieId ?: return
        // Until the status read resolves there is no known base state to toggle, so a stale UI
        // event must be ignored instead of guessing "not liked".
        val previous = mutationState(MutationType.Like, movieId).displayed ?: return
        acceptMutation(MutationType.Like, movieId, target = !previous)
    }

    fun selectPlaybackMode(mode: PlaybackMode) {
        playbackSelection = playbackSelection.copy(mode = mode)
        publishLoaded()
    }

    fun selectAudioTrack(streamId: Long) {
        playbackSelection = playbackSelection.copy(audioStreamId = streamId)
        publishLoaded()
    }

    fun selectSubtitle(streamId: Long?) {
        val choice = if (streamId == null) SubtitleChoice.Off else SubtitleChoice.Track(streamId)
        playbackSelection = playbackSelection.copy(subtitle = choice)
        publishLoaded()
    }

    /**
     * Launches only after both required reads succeed; repeated presses coalesce. The trailers are
     * wanted, not required: the press waits [PREROLL_WAIT_MS] for them at most.
     */
    fun requestPlayback() {
        if (playIntentPending) return
        val movieId = _uiState.value.openMovieId ?: return
        playIntentPending = true
        setNotice()

        if (technicalRead.readiness == PlaybackReadiness.Failed) loadTechnical(movieId)
        if (progressRead.readiness == PlaybackReadiness.Failed) loadProgress(movieId)
        if (prerollRead.readiness == PlaybackReadiness.Failed) loadPreroll(movieId)
        waitForPreroll = true
        launchRead(Read.PrerollWait) {
            delay(PREROLL_WAIT_MS)
            waitForPreroll = false
            completePlayIntentIfReady()
        }
        completePlayIntentIfReady()
    }

    private fun completePlayIntentIfReady() {
        if (!playIntentPending) return
        val details = wireDetails ?: return
        val technical = technicalRead.freshValueOrNull() ?: return
        val progress = progressRead.freshValueOrNull() ?: return
        val request = buildVideoPlayRequest(
            media = PlaybackMediaRef.Movie(details.movie.id),
            title = details.movie.title,
            posterUrl = tmdbImageUrl(
                serverUrl.require().apiBaseUrl,
                TmdbImageSize.W500,
                details.movie.posterPath?.orNull(),
            ),
            mimeType = technical.movie.mimeType,
            videoStreams = technical.videoStreams,
            audioStreams = technical.audioStreams,
            subtitles = technical.subtitles,
            chapters = technical.chapters,
            progress = progress,
            fileDurationSec = details.movie.duration?.orNull(),
            selection = playbackSelection,
        )
        when (val gate = evaluatePlaybackGate(request, canPlayVideoMime, canPlayAudioMime)) {
            PlaybackGateResult.Proceed -> {
                if (waitForPreroll && prerollRead.readiness == PlaybackReadiness.Pending) return
                playIntentPending = false
                val preroll = prerollRead.freshValueOrNull().orEmpty()
                // Spent: every play asks the server for its own list.
                dropPreroll()
                playRequestChannel.trySend(request.copy(preroll = preroll))
            }
            is PlaybackGateResult.Blocked -> {
                playIntentPending = false
                setNotice(playback = gate.message)
            }
        }
    }

    private fun loadAll(movieId: Long, userInitiated: Boolean) {
        loadDetails(movieId, userInitiated)
        loadTechnical(movieId)
        loadProgress(movieId)
        loadLikeStatus(movieId)
        // With the page, not with Play: a cold in-theaters list takes the server up to 5 seconds.
        loadPreroll(movieId)
    }

    private fun loadDetails(movieId: Long, userInitiated: Boolean) {
        launchRead(Read.Details) {
            val result = movies.movieDetails(movieId)
            if (_uiState.value.openMovieId != movieId) return@launchRead
            when (result) {
                is ApiResult.Success -> {
                    wireDetails = result.value
                    publishLoaded()
                    completePlayIntentIfReady()
                }
                is ApiResult.Failure -> {
                    playIntentPending = false
                    _uiState.update {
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
    }

    private fun loadTechnical(movieId: Long) {
        technicalRead = technicalRead.begin()
        launchRead(Read.Technical) {
            val result = movies.movieTechnicalDetails(movieId)
            if (_uiState.value.openMovieId != movieId) return@launchRead
            technicalRead = technicalRead.settle(result)
            publishLoaded()
            onPreparationReadSettled(result)
        }
    }

    private fun loadProgress(movieId: Long) {
        val epochAtStart = mutationState(MutationType.Watched, movieId).epoch
        progressRead = progressRead.begin()
        launchRead(Read.Progress) {
            val result = movies.movieWatchProgress(movieId)
            if (_uiState.value.openMovieId != movieId) return@launchRead
            if (result is ApiResult.Success) {
                confirmIfFresh(MutationType.Watched, movieId, epochAtStart, result.value.watched)
            }
            progressRead = progressRead.settle(result)
            publishLoaded()
            onPreparationReadSettled(result)
        }
    }

    private fun loadPreroll(movieId: Long) {
        prerollRead = prerollRead.begin()
        launchRead(Read.Preroll) {
            val result = movies.moviePreroll(movieId)
            if (_uiState.value.openMovieId != movieId) return@launchRead
            prerollRead = prerollRead.settle(result)
            completePlayIntentIfReady()
        }
    }

    /** The next Play asks again. */
    private fun dropPreroll() {
        readJobs[Read.Preroll]?.cancel()
        prerollRead = PlaybackRead(readiness = PlaybackReadiness.Failed)
    }

    private fun onPreparationReadSettled(result: ApiResult<*>) {
        if (!playIntentPending) return
        when (result) {
            is ApiResult.Success -> completePlayIntentIfReady()
            is ApiResult.Failure -> {
                playIntentPending = false
                setNotice(
                    playback = result.error.toFailureNotice("prepare playback") +
                        " Press Play to retry preparation.",
                )
            }
        }
    }

    private fun loadLikeStatus(movieId: Long) {
        val epochAtStart = mutationState(MutationType.Like, movieId).epoch
        launchRead(Read.Like) {
            val result = movies.movieLikeStatus(movieId)
            if (_uiState.value.openMovieId != movieId) return@launchRead
            if (result is ApiResult.Success) {
                confirmIfFresh(MutationType.Like, movieId, epochAtStart, result.value.isLiked)
            }
            publishLoaded()
        }
    }

    /**
     * The server can answer a read issued mid-write from before that write commits, so a status
     * only becomes confirmed while the movie's mutation epoch is unchanged since the read began.
     */
    private fun confirmIfFresh(
        type: MutationType,
        movieId: Long,
        epochAtStart: Long,
        value: Boolean,
    ) {
        val state = mutationState(type, movieId)
        if (state.epoch == epochAtStart) state.confirmed = value
    }

    private fun launchRead(read: Read, block: suspend () -> Unit) {
        readJobs[read]?.cancel()
        readJobs[read] = viewModelScope.launch { block() }
    }

    private fun cancelReads() {
        readJobs.values.forEach(Job::cancel)
        readJobs.clear()
    }

    private fun clearFragments() {
        wireDetails = null
        technicalRead = PlaybackRead()
        progressRead = PlaybackRead()
        prerollRead = PlaybackRead()
        playIntentPending = false
    }

    private fun mutationState(type: MutationType, movieId: Long): MutationState =
        mutationStates.getValue(type).getOrPut(movieId) { MutationState() }

    /**
     * Mutation state outlives the overlay so a write settling after Back has somewhere to land.
     * [keep] spares the movie being opened, so its toggles don't flicker through "unknown".
     */
    private fun pruneSettledMutations(keep: Long?) {
        mutationStates.values.forEach { byMovie ->
            byMovie.entries.removeAll { (movieId, state) -> movieId != keep && state.isSettled }
        }
    }

    private fun acceptMutation(type: MutationType, movieId: Long, target: Boolean) {
        val intent = MutationIntent(++nextMutationId, movieId, target)
        val state = mutationState(type, movieId)
        state.epoch += 1
        state.pending += intent
        mutationQueues.getValue(type).addLast(intent)
        setNotice()
        publishLoaded()
        startMutationWorker(type)
    }

    /** One worker per mutation type preserves every accepted press in strict FIFO order. */
    private fun startMutationWorker(type: MutationType) {
        if (mutationJobs[type]?.isActive == true) return
        mutationJobs[type] = viewModelScope.launch {
            val queue = mutationQueues.getValue(type)
            while (queue.isNotEmpty()) {
                val intent = queue.removeFirst()
                when (val result = write(type, intent)) {
                    is ApiResult.Success -> settle(type, intent) {
                        confirmed = result.value
                        successfulWriteSinceDrain = true
                    }

                    is ApiResult.Failure -> {
                        setNotice(write = result.error.toFailureNotice(type.action))
                        settle(type, intent) { reconcileAfterDrain = true }
                    }
                }
                finishDrainIfNeeded(type, intent.movieId)
            }
            mutationJobs.remove(type)
        }
    }

    private suspend fun write(type: MutationType, intent: MutationIntent): ApiResult<Boolean> =
        when (type) {
            MutationType.Watched ->
                movies.setMovieWatched(intent.movieId, intent.target).map { it.watched }
            MutationType.Like ->
                movies.toggleMovieLike(intent.movieId).map { it.isLiked }
        }

    private suspend fun read(type: MutationType, movieId: Long): Boolean? = when (type) {
        MutationType.Watched ->
            (movies.movieWatchProgress(movieId) as? ApiResult.Success)?.value?.watched
        MutationType.Like ->
            (movies.movieLikeStatus(movieId) as? ApiResult.Success)?.value?.isLiked
    }

    /** Bumps the epoch so a read in flight defers. */
    private fun settle(
        type: MutationType,
        intent: MutationIntent,
        record: MutationState.() -> Unit,
    ) {
        val state = mutationState(type, intent.movieId)
        state.pending.remove(intent)
        state.record()
        state.epoch += 1
        if (_uiState.value.openMovieId == intent.movieId) publishLoaded()
    }

    private suspend fun finishDrainIfNeeded(type: MutationType, movieId: Long) {
        val state = mutationState(type, movieId)
        if (state.pending.isNotEmpty()) return

        if (state.reconcileAfterDrain) {
            val epochAtStart = state.epoch
            val reconciled = read(type, movieId)
            if (
                _uiState.value.openMovieId == movieId &&
                state.epoch == epochAtStart &&
                state.pending.isEmpty()
            ) {
                if (reconciled != null) state.confirmed = reconciled
                state.reconcileAfterDrain = false
                publishLoaded()
            }
        }

        // The reconcile read above suspends, so a press can have landed during it.
        if (state.pending.isEmpty() && state.successfulWriteSinceDrain) {
            state.successfulWriteSinceDrain = false
            when (type) {
                MutationType.Watched -> onWatchedStateCommitted()
                MutationType.Like -> onLikeStateCommitted()
            }
        }
    }

    private fun publishLoaded() {
        val details = wireDetails ?: return
        _uiState.update { it.copy(details = DetailsState.Loaded(toUi(details))) }
    }

    private fun toUi(details: MovieDetailsData): MovieDetailsUi {
        val movie = details.movie
        val apiBaseUrl = serverUrl.require().apiBaseUrl
        val technical = technicalRead.value
        val settings = playbackSettingsUi(
            audioStreams = technical?.audioStreams,
            subtitles = technical?.subtitles,
            selection = playbackSelection,
            videoCodec = technical?.let { primaryVideoStream(it.videoStreams) }?.codec,
            canPlayVideoMime = canPlayVideoMime,
            canPlayAudioMime = canPlayAudioMime,
        )
        return MovieDetailsUi(
            id = movie.id,
            title = movie.title,
            tagline = movie.tagLine?.orNullIfBlank(),
            backdropUrl = tmdbImageUrl(apiBaseUrl, TmdbImageSize.W1280, movie.backdropPath?.orNull()),
            posterUrl = tmdbImageUrl(apiBaseUrl, TmdbImageSize.W500, movie.posterPath?.orNull()),
            // Zero-guarded: the scraper writes TMDB's "no data" as a valid 0.
            ratingBadge = ratingBadgeSpecOrNull(movie.criticRating?.orNull()),
            certification = movie.certification?.orNullIfBlank(),
            mediaBadges = technical?.let(::mediaBadges).orEmpty(),
            runtimeMinutes = movie.runTime?.orNull()?.takeIf { it > 0 },
            releaseDateText = movie.releaseDate?.orNullIfBlank()?.let(::formatReleaseDate),
            genresLine = joinedLine(details.genres.map { it.tag }, " · "),
            overview = movie.overview?.orNullIfBlank(),
            keyCrew = keyCrew(
                details.crew.map { CrewCredit(it.job, it.department, it.artistName) },
            ),
            cast = castMembers(
                details.cast.map {
                    CastCredit(
                        id = it.id,
                        name = it.artistName,
                        character = it.character,
                        profilePath = it.artistProfile?.orNull(),
                        order = it.castOrder,
                    )
                },
                apiBaseUrl,
            ),
            extraVideos = youTubeExtraVideos(details.extraVideos, apiBaseUrl),
            about = movieAboutFacts(
                production = joinedLine(details.productionCompanies.map { it.name }, ", "),
                language = languageDisplayName(movie.language?.orNullIfBlank()),
                budget = movie.budget?.orNull()?.takeIf { it > 0 }?.let(::formatUsd),
                revenue = movie.revenue?.orNull()?.takeIf { it > 0 }?.let(::formatUsd),
            ),
            progress = progressUi(movie.id),
            watched = mutationState(MutationType.Watched, movie.id).displayed,
            liked = mutationState(MutationType.Like, movie.id).displayed,
            playbackSettings = settings,
            watchRoomPresets = technical?.let { watchRoomPresets(it, settings) },
        )
    }

    /** The server itself flips to watched at 95%. */
    private fun progressUi(movieId: Long): ProgressUi? {
        if (mutationState(MutationType.Watched, movieId).displayed == true) return null
        val progress = progressRead.value
        val progressSec = resumePositionSec(progress) ?: return null
        val durationSec = progress?.durationSec ?: return null
        return resumeProgressUi(progressSec, durationSec)
    }

    private fun mediaBadges(tech: MovieTechnicalDetailsData): List<String> = buildList {
        // Width thresholds catch scope sources (web parity): a 3840x1600 master is 4K.
        val video = primaryVideoStream(tech.videoStreams)
        if (video != null) {
            when {
                video.width >= 3200 || video.height >= 2100 -> add("4K")
                video.width >= 1800 || video.height >= 1000 -> add("HD")
            }
            when (video.colorTransfer?.orNull()) {
                "smpte2084" -> add("HDR10")
                "arib-std-b67" -> add("HLG")
            }
        }
        val audio = tech.audioStreams.maxByOrNull { it.channels }
        if (audio != null && audio.channels >= SURROUND_MIN_CHANNELS) {
            val layout = audio.channelLayout?.orNull().orEmpty()
            add(
                when {
                    layout.startsWith("7.1") -> "7.1"
                    layout.startsWith("5.1") -> "5.1"
                    else -> "Surround"
                },
            )
        }
        if (tech.subtitles.isNotEmpty()) add("CC")
    }

    private companion object {
        const val SURROUND_MIN_CHANNELS = 6
        const val PREROLL_WAIT_MS = 3_000L
    }
}
