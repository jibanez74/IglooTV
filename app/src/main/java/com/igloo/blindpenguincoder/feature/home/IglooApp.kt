package com.igloo.blindpenguincoder.feature.home

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.igloo.blindpenguincoder.core.design.IglooEasing
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.iglooTween
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.core.ui.AnnouncedSection
import com.igloo.blindpenguincoder.core.ui.FocusHandoffs
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooConfirmDialog
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooMediaRail
import com.igloo.blindpenguincoder.core.ui.IglooNotice
import com.igloo.blindpenguincoder.core.ui.IglooPosterCard
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.IglooScrim
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.LocalFocusHandoffs
import com.igloo.blindpenguincoder.core.ui.OnClosed
import com.igloo.blindpenguincoder.core.ui.PosterCardProgress
import com.igloo.blindpenguincoder.core.ui.SCRIM_ALPHA
import com.igloo.blindpenguincoder.core.ui.SectionEdgeTargets
import com.igloo.blindpenguincoder.core.ui.announcedSection
import com.igloo.blindpenguincoder.core.ui.clearedSemanticsIf
import com.igloo.blindpenguincoder.core.ui.enumKeyedSaver
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.hiddenFromAccessibilityIf
import com.igloo.blindpenguincoder.core.ui.iglooAuroraBackdrop
import com.igloo.blindpenguincoder.core.ui.insetHorizontally
import com.igloo.blindpenguincoder.core.ui.jsonSaver
import com.igloo.blindpenguincoder.core.ui.rememberAnnouncedSectionColumn
import com.igloo.blindpenguincoder.core.ui.rememberRefocusAfterSwap
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled
import com.igloo.blindpenguincoder.core.ui.requestFocusAnnounced
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.data.model.AuthUser
import com.igloo.blindpenguincoder.data.repository.MusicQueueFetcher
import com.igloo.blindpenguincoder.feature.library.LibraryActions
import com.igloo.blindpenguincoder.feature.library.LibraryKind
import com.igloo.blindpenguincoder.feature.library.LibraryScreen
import com.igloo.blindpenguincoder.feature.library.LibraryUiState
import com.igloo.blindpenguincoder.feature.library.cards
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsActions
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsScreen
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsUiState
import com.igloo.blindpenguincoder.feature.movies.VideoLaunchSite
import com.igloo.blindpenguincoder.feature.music.AlbumDetailsScreen
import com.igloo.blindpenguincoder.feature.music.AlbumDetailsUiState
import com.igloo.blindpenguincoder.feature.music.MusicActions
import com.igloo.blindpenguincoder.feature.music.MusicScreen
import com.igloo.blindpenguincoder.feature.music.MusicTab
import com.igloo.blindpenguincoder.feature.music.MusicUiState
import com.igloo.blindpenguincoder.feature.music.MusicianDetailsScreen
import com.igloo.blindpenguincoder.feature.music.MusicianDetailsUiState
import com.igloo.blindpenguincoder.feature.music.TrackFocusMemory
import com.igloo.blindpenguincoder.feature.music.TrackLikesUiState
import com.igloo.blindpenguincoder.feature.music.albumCards
import com.igloo.blindpenguincoder.feature.music.emptyMessage
import com.igloo.blindpenguincoder.feature.music.toMusicPlayRequest
import com.igloo.blindpenguincoder.feature.player.MusicPlayerScreen
import com.igloo.blindpenguincoder.feature.player.ProgressSyncUiState
import com.igloo.blindpenguincoder.feature.player.TrailerPlayerScreen
import com.igloo.blindpenguincoder.feature.player.VideoPlayerScreen
import com.igloo.blindpenguincoder.feature.player.VideoPlayerViewModel
import com.igloo.blindpenguincoder.feature.search.SearchActions
import com.igloo.blindpenguincoder.feature.search.SearchScreen
import com.igloo.blindpenguincoder.feature.search.SearchUiState
import com.igloo.blindpenguincoder.feature.search.VoiceSearch
import com.igloo.blindpenguincoder.feature.search.rememberSearchPaneMemory
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shared.LocalPaneTrackMenu
import com.igloo.blindpenguincoder.feature.shared.MediaCards
import com.igloo.blindpenguincoder.feature.shared.PosterItemCard
import com.igloo.blindpenguincoder.feature.shared.ProgressSyncRetry
import com.igloo.blindpenguincoder.feature.shared.RailEntry
import com.igloo.blindpenguincoder.feature.shared.SeeAllCard
import com.igloo.blindpenguincoder.feature.shared.TrackMenuState
import com.igloo.blindpenguincoder.feature.shared.rememberTrackMenu
import com.igloo.blindpenguincoder.feature.shared.withSeeAll
import com.igloo.blindpenguincoder.feature.shows.EpisodeLaunchSite
import com.igloo.blindpenguincoder.feature.shows.ShowDetailsActions
import com.igloo.blindpenguincoder.feature.shows.ShowDetailsScreen
import com.igloo.blindpenguincoder.feature.shows.ShowDetailsUiState
import com.igloo.blindpenguincoder.feature.watchrooms.CreatedRoom
import com.igloo.blindpenguincoder.feature.watchrooms.RoomPresenceBadge
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomActions
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomScreen
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomUiState
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomsActions
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomsScreen
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomsUiState
import com.igloo.blindpenguincoder.feature.watchrooms.WatchTogetherActions
import com.igloo.blindpenguincoder.feature.watchrooms.WatchTogetherDialog
import com.igloo.blindpenguincoder.feature.watchrooms.WatchTogetherUiState
import com.igloo.blindpenguincoder.feature.watchrooms.toPlayerRoom
import com.igloo.blindpenguincoder.playback.media3.MusicPlayerEngine
import com.igloo.blindpenguincoder.playback.media3.VideoPlayerEngine
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.UpNextEpisode
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.queue.shuffled
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerEngine
import com.igloo.blindpenguincoder.playback.youtube.youTubeIFrameEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.Serializable

@Serializable
internal sealed interface DetailsOrigin {
    @Serializable
    data object Hero : DetailsOrigin

    @Serializable
    data class Rail(val rail: HomeRail) : DetailsOrigin

    @Serializable
    data object MoviesGrid : DetailsOrigin

    @Serializable
    data object ShowsGrid : DetailsOrigin

    @Serializable
    data object Music : DetailsOrigin

    @Serializable
    data object Search : DetailsOrigin

    companion object {
        /** A rail a newer build renamed no longer parses: no origin, not a crash. */
        val Saver = jsonSaver<DetailsOrigin>()
    }
}

/** Saveable, but the trailer itself restarts after recreation: a WebView cannot be parceled. */
@Serializable
internal data class TrailerRequest(
    val key: String,
    val title: String,
    val typeLabel: String,
    val origin: VideoLaunchSite,
)

private enum class ShellLocation { Content, RailFromLeft, RailFromBack }

private class ShellFocus {
    var location by mutableStateOf(ShellLocation.Content)
    // Disposing the focused skeleton can park input on Search before the restore effect runs.
    // Keep the pane exposed to TalkBack until a subsequent move really enters the rail.
    val handoffs = FocusHandoffs { location = ShellLocation.Content }
    var pendingEntry by mutableStateOf<(() -> Boolean)?>(null)
    val contentStart = FocusRequester()
    val signOut = FocusRequester()
    val navigation = IglooDestination.entries.associateWith { FocusRequester() }
    // Back out of details lands on the card that opened it (§6.3).
    val rails = HomeRail.entries.associateWith { FocusRequester() }
    val returns = IglooDestination.entries.associateWith { FocusRequester() }

    private var restored: FocusRequester? = null
    var restores by mutableIntStateOf(0)
        private set

    // Restore in the close callback, before the outgoing layer detaches.
    fun restore(requester: FocusRequester?) {
        restored = requester?.takeIf { it.requestFocusSafely() }
            ?: contentStart.also { it.requestFocusSafely() }
        restores++
    }

    /** Once only, so whatever ends the wait ends the request with it. */
    fun takeRestored(): FocusRequester? = restored.also { restored = null }

    // Per row, not the rail's hasFocus: a restore cancelled while focus is parked on a row
    // leaves the rail focused with location still Content, and its hasFocus never changes.
    fun onRailRowFocused() {
        handoffs.invalidate()
        if (location == ShellLocation.Content) location = ShellLocation.RailFromLeft
    }
}

private class DetailsNavigation(
    val movie: (DetailsOrigin, Long) -> Unit,
    val theaterMovie: (DetailsOrigin, Long) -> Unit,
    val show: (DetailsOrigin, Long) -> Unit,
    val album: (DetailsOrigin, Long) -> Unit,
    val musician: (DetailsOrigin, Long) -> Unit,
)

@Composable
fun IglooApp(
    user: AuthUser,
    serverOrigin: String,
    signOut: SignOutUiState,
    home: HomeUiState,
    movies: LibraryUiState,
    moviesActions: LibraryActions,
    shows: LibraryUiState,
    showsActions: LibraryActions,
    music: MusicUiState,
    musicActions: MusicActions,
    search: SearchUiState,
    searchActions: SearchActions,
    watchRooms: WatchRoomsUiState,
    watchRoomsActions: WatchRoomsActions,
    watchRoom: WatchRoomUiState,
    watchRoomActions: WatchRoomActions,
    onRoomSelected: (Long) -> Unit,
    onLeaveRoom: () -> Unit,
    roomPlayRequests: Flow<VideoPlayRequest> = emptyFlow(),
    watchTogether: WatchTogetherUiState,
    watchTogetherActions: WatchTogetherActions,
    onOpenWatchTogether: () -> Unit,
    createdRooms: Flow<CreatedRoom> = emptyFlow(),
    voiceSearch: VoiceSearch,
    details: MovieDetailsUiState,
    detailsActions: MovieDetailsActions,
    showDetails: ShowDetailsUiState,
    showDetailsActions: ShowDetailsActions,
    onShowSelected: (Long) -> Unit,
    albumDetails: AlbumDetailsUiState,
    onRetryAlbumDetails: () -> Unit,
    onAlbumSelected: (Long) -> Unit,
    musicianDetails: MusicianDetailsUiState,
    onRetryMusicianDetails: () -> Unit,
    onMusicianSelected: (Long) -> Unit,
    trackLikes: TrackLikesUiState,
    onToggleTrackLike: (Long) -> Unit,
    onRequestPlayback: () -> Unit,
    videoPlayerViewModel: VideoPlayerViewModel,
    videoPlayerEngineFactory: (Context, VideoPlayRequest) -> VideoPlayerEngine,
    musicPlayerEngineFactory: (Context, MusicPlayRequest) -> MusicPlayerEngine,
    musicQueueFetcher: MusicQueueFetcher,
    playRequests: Flow<VideoPlayRequest> = emptyFlow(),
    musicPlayRequests: Flow<MusicPlayRequest> = emptyFlow(),
    searchPlayRequests: Flow<MusicPlayRequest> = emptyFlow(),
    homePlayRequests: Flow<VideoPlayRequest> = emptyFlow(),
    onResumeEpisode: (Long) -> Unit,
    showPlayRequests: Flow<VideoPlayRequest> = emptyFlow(),
    onPlayShowEpisode: (Long) -> Unit,
    prepareUpNext: suspend (UpNextEpisode) -> ApiResult<VideoPlayRequest>,
    onPlayerLandedOnEpisode: (seasonNumber: Long, episodeId: Long, site: EpisodeLaunchSite) -> Unit,
    onRetryRail: (HomeRail) -> Unit,
    onMovieSelected: (Long) -> Unit,
    onTheaterMovieSelected: (Long) -> Unit,
    onCloseDetails: () -> Unit,
    onSwitchProfile: () -> Unit,
    onSignOut: () -> Unit,
    onSignOutConfirm: () -> Unit,
    onSignOutDismiss: () -> Unit,
    // The real engine embeds under the server's own origin — the same real, attributable origin
    // the web client's trailer page has; YouTube rejects a borrowed youtube.com origin.
    trailerEngineFactory: (Context, String) -> TrailerPlayerEngine = { context, key ->
        youTubeIFrameEngine(context, key, serverOrigin)
    },
    // Parameterized so focus tests can force both states.
    spokenAccessibilityEnabled: Boolean = rememberSpokenAccessibilityEnabled(),
) {
    var currentDestinationName by rememberSaveable { mutableStateOf(IglooDestination.Home.name) }
    val currentDestination = IglooDestination.valueOf(currentDestinationName)
    val focus = remember { ShellFocus() }
    val trackTab = when (currentDestination) {
        IglooDestination.Music -> music.tab
        IglooDestination.Search -> search.tab
        else -> null
    }
    val trackMenu = rememberTrackMenu(trackTab)

    fun selectDestination(destination: IglooDestination) {
        if (currentDestinationName == destination.name && !spokenAccessibilityEnabled) {
            focus.contentStart.requestFocusSafely()
        } else {
            // Accessibility activation need not give the row input focus first. Keep it on
            // a stable node while the previous pane is disposed.
            if (focus.location == ShellLocation.Content) {
                focus.navigation.getValue(destination).requestFocusSafely()
            }
            focus.handoffs.invalidate()
            focus.pendingEntry = focus.handoffs.checkpoint()
            currentDestinationName = destination.name
        }
    }

    var detailsOrigin by rememberSaveable(stateSaver = DetailsOrigin.Saver) {
        mutableStateOf<DetailsOrigin?>(null)
    }
    val detailsOpen = details.openMovieId != null
    val showOpen = showDetails.openShowId != null
    val albumOpen = albumDetails.openAlbumId != null
    val musicianOpen = musicianDetails.openMusicianId != null
    val anyDetailsOpen = detailsOpen || showOpen || albumOpen || musicianOpen
    // A room is a layer over the details slot, so the page it opened from stays under it for Back.
    val roomOpen = watchRoom.openRoomId != null
    var roomOrigin by rememberSaveable { mutableStateOf<RoomOrigin?>(null) }
    val roomWatchReturnRequester = remember { FocusRequester() }
    var trailerRequest by rememberSaveable(stateSaver = TrailerRequestSaver) {
        mutableStateOf<TrailerRequest?>(null)
    }
    val trailerOpen = trailerRequest != null
    var videoPlayRequest by rememberSaveable(stateSaver = VideoPlayRequestSaver) {
        mutableStateOf<VideoPlayRequest?>(null)
    }
    // Kept after the close so a failed exit save is reported on the surface that launched it.
    var videoPlayOrigin by rememberSaveable { mutableStateOf<VideoPlayOrigin?>(null) }
    val launchVideo: (VideoPlayRequest, VideoPlayOrigin) -> Unit = { request, origin ->
        videoPlayRequest = request
        videoPlayOrigin = origin
    }
    val playerOpen = videoPlayRequest != null
    var handedOffEpisode by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(playerOpen) {
        if (!playerOpen) handedOffEpisode = false
    }
    var musicPlayRequest by rememberSaveable(stateSaver = MusicPlayRequestSaver) {
        mutableStateOf<MusicPlayRequest?>(null)
    }
    var musicPlayOrigin by rememberSaveable { mutableStateOf<MusicPlayOrigin?>(null) }
    val musicPlayerOpen = musicPlayRequest != null
    val shellCovered = anyDetailsOpen || roomOpen || trailerOpen || playerOpen || musicPlayerOpen
    val albumPlayReturnRequester = remember { FocusRequester() }
    val musicianPlayReturnRequester = remember { FocusRequester() }
    val progressSync by videoPlayerViewModel.progressSyncUiState.collectAsStateWithLifecycle()
    val progressSyncError = (progressSync as? ProgressSyncUiState.Failed)?.message
    val playReturnRequester = remember { FocusRequester() }
    val extrasReturnRequester = remember { FocusRequester() }
    val heroTrailerReturnRequester = remember { FocusRequester() }
    val showPlayReturnRequester = remember { FocusRequester() }
    val episodeReturnRequester = remember { FocusRequester() }
    // Host state: §9.3 makes the host gate its handlers while any modal is up.
    var moreMenuOpen by remember { mutableStateOf(false) }
    val moreReturnRequester = remember { FocusRequester() }
    var playbackSettingsOpen by remember { mutableStateOf(false) }
    // Only over its own movie, or a creation for another movie would switch off Back and Play here.
    val watchTogetherOpen = watchTogether.shown && watchTogether.movieId == details.openMovieId
    var deferredPlayArmed by remember { mutableStateOf(false) }
    val eligibleMovie by rememberUpdatedState(
        details.openMovieId?.takeIf {
            detailsActions is MovieDetailsActions.Library && !moreMenuOpen && !playbackSettingsOpen &&
                !watchTogetherOpen && !roomOpen && !trailerOpen && !playerOpen && !signOut.confirming
        }?.let(PlaybackMediaRef::Movie),
    )
    LaunchedEffect(details.openMovieId, detailsActions::class) {
        deferredPlayArmed = false
    }
    LaunchedEffect(playRequests) {
        playRequests.collect { request ->
            val eligible = deferredPlayArmed && request.media == eligibleMovie
            deferredPlayArmed = false
            if (eligible) launchVideo(request, VideoPlayOrigin.MovieDetails)
        }
    }
    // Only while Home is on screen: a late preparation must not put a player over another surface.
    val launchablePane by rememberUpdatedState(
        currentDestination.takeIf { !shellCovered && !signOut.confirming },
    )
    // Plain remember: a recreation must never finish a press made in the old activity.
    var homeResumeFromHero by remember { mutableStateOf(false) }
    LaunchedEffect(homePlayRequests) {
        homePlayRequests.collect { request ->
            if (launchablePane == IglooDestination.Home) {
                launchVideo(
                    request,
                    if (homeResumeFromHero) VideoPlayOrigin.HomeHero else VideoPlayOrigin.ContinueWatchingRail,
                )
            }
        }
    }
    // Plain remember, as above; the player and sign-out dialog still refuse a late landing.
    var showPlayArmedSite by remember { mutableStateOf<EpisodeLaunchSite?>(null) }
    val showCanPlay by rememberUpdatedState(showOpen && !playerOpen && !signOut.confirming)
    LaunchedEffect(showPlayRequests) {
        showPlayRequests.collect { request ->
            val site = showPlayArmedSite
            showPlayArmedSite = null
            if (site != null && showCanPlay) launchVideo(request, site.origin)
        }
    }
    val roomCanPlay by rememberUpdatedState(
        roomOpen && !playerOpen && !watchRoom.dialogOpen && !signOut.confirming,
    )
    LaunchedEffect(roomPlayRequests) {
        roomPlayRequests.collect { request ->
            if (roomCanPlay) launchVideo(request, VideoPlayOrigin.WatchRoom)
        }
    }
    LaunchedEffect(showDetails.openShowId) {
        showPlayArmedSite = null
        // The player must not outlive the page it launched from (a profile switch, a revalidation).
        if (!showOpen && videoPlayOrigin.isShowDetails) videoPlayRequest = null
    }
    // The overlay can leave on its own; a stale flag would greet the next movie with a menu.
    LaunchedEffect(detailsOpen) {
        if (!detailsOpen) {
            deferredPlayArmed = false
            moreMenuOpen = false
            playbackSettingsOpen = false
            if (watchTogether.shown) watchTogetherActions.onDismiss()
            if (videoPlayOrigin == VideoPlayOrigin.MovieDetails) videoPlayRequest = null
        }
    }
    // Stop-on-exit: the music goes with the page that launched it; a pane launch is left alone.
    LaunchedEffect(albumOpen, musicianOpen) {
        val launchingPageClosed = when (musicPlayOrigin) {
            MusicPlayOrigin.AlbumDetails -> !albumOpen
            MusicPlayOrigin.MusicianDetails -> !musicianOpen
            else -> false
        }
        if (launchingPageClosed) {
            musicPlayRequest = null
            musicPlayOrigin = null
        }
    }
    val launchMusic: (MusicPlayOrigin, () -> MusicPlayRequest?) -> Unit = { origin, build ->
        build()?.let { request ->
            musicPlayRequest = request
            musicPlayOrigin = origin
        }
    }
    LaunchedEffect(musicPlayRequests) {
        musicPlayRequests.collect { request ->
            if (launchablePane == IglooDestination.Music) launchMusic(MusicPlayOrigin.MusicPane) { request }
        }
    }
    LaunchedEffect(searchPlayRequests) {
        searchPlayRequests.collect { request ->
            if (launchablePane == IglooDestination.Search) launchMusic(MusicPlayOrigin.SearchPane) { request }
        }
    }
    val musicPageLaunches: (MusicPlayOrigin, (startIndex: Int) -> MusicPlayRequest?) -> MusicPageLaunches =
        { origin, build ->
            MusicPageLaunches(
                play = { launchMusic(origin) { build(0) } },
                shuffle = { launchMusic(origin) { build(0)?.shuffled() } },
                playTrack = { index -> launchMusic(origin) { build(index) } },
            )
        }
    val loadedAlbum = (albumDetails.details as? DetailsState.Loaded)?.value
    val loadedMusician = (musicianDetails.details as? DetailsState.Loaded)?.value
    val closeMusicPlayer: () -> Unit = {
        val origin = musicPlayOrigin
        musicPlayRequest = null
        musicPlayOrigin = null
        val returnRequester = when (origin) {
            MusicPlayOrigin.AlbumDetails -> albumPlayReturnRequester
            MusicPlayOrigin.MusicianDetails -> musicianPlayReturnRequester
            MusicPlayOrigin.MusicPane -> focus.returns.getValue(IglooDestination.Music)
            MusicPlayOrigin.SearchPane -> focus.returns.getValue(IglooDestination.Search)
            null -> null
        }
        focus.restore(returnRequester)
    }
    val closeVideoPlayer: () -> Unit = {
        val landed = videoPlayRequest?.takeIf { handedOffEpisode }
        videoPlayRequest = null
        // Told before the restore, with the page still composed, so its own landing moves focus on
        // from wherever the restore puts it (§11.4.3).
        val landedSite = videoPlayOrigin?.episodeSite
        val landedEpisode = landed?.episode
        if (landedEpisode != null && landedSite != null) {
            onPlayerLandedOnEpisode(
                landedEpisode.seasonNumber,
                (landed.media as PlaybackMediaRef.Episode).id,
                landedSite,
            )
        }
        val returnRequester = when (videoPlayOrigin) {
            VideoPlayOrigin.HomeHero ->
                focus.contentStart.takeIf { currentDestination == IglooDestination.Home }
            VideoPlayOrigin.MovieDetails -> playReturnRequester
            VideoPlayOrigin.ShowDetailsHero -> showPlayReturnRequester
            VideoPlayOrigin.ShowDetailsEpisode -> episodeReturnRequester
            VideoPlayOrigin.ContinueWatchingRail ->
                focus.rails.getValue(HomeRail.ContinueWatching)
                    .takeIf { currentDestination == IglooDestination.Home }
            VideoPlayOrigin.WatchRoom -> roomWatchReturnRequester
            null -> null
        }
        focus.restore(returnRequester)
    }
    fun roomReturnRequester(origin: RoomOrigin?): FocusRequester? = when (origin) {
        RoomOrigin.WatchRoomsPane -> focus.returns.getValue(IglooDestination.WatchRooms)
            .takeIf { currentDestination == IglooDestination.WatchRooms }
        RoomOrigin.MovieDetails -> moreReturnRequester.takeIf { detailsOpen }
        null -> null
    }
    // Not with its More menu or Playback Settings up: they would take the room's first Back.
    val createdRoomCanOpen by rememberUpdatedState(
        { movieId: Long ->
            details.openMovieId == movieId && !roomOpen && !playerOpen && !trailerOpen && !signOut.confirming &&
                !moreMenuOpen && !playbackSettingsOpen
        },
    )
    LaunchedEffect(createdRooms) {
        createdRooms.collect { created ->
            if (createdRoomCanOpen(created.movieId)) {
                roomOrigin = RoomOrigin.MovieDetails
                onRoomSelected(created.roomId)
            }
        }
    }
    // §9.3: the dialog gone with its page still here hands focus back to the More trigger.
    OnClosed(watchTogether.shown) {
        if (detailsOpen && !roomOpen) focus.restore(moreReturnRequester)
    }
    val openRoom: (Long) -> Unit = { roomId ->
        roomOrigin = RoomOrigin.WatchRoomsPane
        onRoomSelected(roomId)
    }
    // Back clears the origin first, so this only answers the room's own exits.
    LaunchedEffect(roomOpen) {
        if (roomOpen) return@LaunchedEffect
        if (videoPlayOrigin == VideoPlayOrigin.WatchRoom) videoPlayRequest = null
        val origin = roomOrigin ?: return@LaunchedEffect
        roomOrigin = null
        focus.restore(roomReturnRequester(origin))
    }
    val closeTrailer = {
        val origin = trailerRequest?.origin
        trailerRequest = null
        focus.restore(
            when (origin) {
                VideoLaunchSite.Hero -> heroTrailerReturnRequester
                else -> extrasReturnRequester
            },
        )
    }

    fun withOrigin(select: (Long) -> Unit): (DetailsOrigin, Long) -> Unit = { origin, id ->
        detailsOrigin = origin
        select(id)
    }
    val open = DetailsNavigation(
        movie = withOrigin(onMovieSelected),
        theaterMovie = withOrigin(onTheaterMovieSelected),
        show = withOrigin(onShowSelected),
        album = withOrigin(onAlbumSelected),
        musician = withOrigin(onMusicianSelected),
    )

    // §9.3: every handler is gated explicitly rather than left to win on registration order.
    BackHandler(
        enabled = anyDetailsOpen && !roomOpen && !signOut.confirming && !trailerOpen &&
            !playerOpen && !musicPlayerOpen && !moreMenuOpen && !playbackSettingsOpen &&
            !watchTogetherOpen,
    ) {
        val origin = detailsOrigin
        detailsOrigin = null
        onCloseDetails()
        // In the callback, not an effect: the overlay's nodes are disposed in the same frame,
        // and a late effect would request focus on a detached requester (section 9.3).
        val returnRequester = when (origin) {
            is DetailsOrigin.Rail -> focus.rails.getValue(origin.rail)
                .takeIf { currentDestination == IglooDestination.Home }
            DetailsOrigin.MoviesGrid -> focus.returns.getValue(IglooDestination.Movies)
                .takeIf { currentDestination == IglooDestination.Movies }
            DetailsOrigin.ShowsGrid -> focus.returns.getValue(IglooDestination.TvShows)
                .takeIf { currentDestination == IglooDestination.TvShows }
            DetailsOrigin.Music -> focus.returns.getValue(IglooDestination.Music)
                .takeIf { currentDestination == IglooDestination.Music }
            DetailsOrigin.Search -> focus.returns.getValue(IglooDestination.Search)
                .takeIf { currentDestination == IglooDestination.Search }
            else -> null
        }
        focus.restore(returnRequester)
    }
    BackHandler(
        enabled = roomOpen && !playerOpen && !watchRoom.dialogOpen && !signOut.confirming,
    ) {
        val origin = roomOrigin
        roomOrigin = null
        onLeaveRoom()
        focus.restore(roomReturnRequester(origin))
    }
    val shellHidden = shellCovered || signOut.confirming
    val blocked = shellHidden || trackMenu.isOpen
    SideEffect { focus.handoffs.covered = blocked }
    // The shell is still hidden from TalkBack when a closing layer restores focus into it, so TalkBack
    // for TV can miss that and focus the pane's first control itself. Asked again once it has. The
    // keys withdraw it, not a handoff checkpoint, which that control taking focus would spend.
    LaunchedEffect(focus.restores, blocked, focus.location) {
        if (!spokenAccessibilityEnabled || blocked || focus.location != ShellLocation.Content) return@LaunchedEffect
        focus.takeRestored()?.requestFocusAnnounced(screenReader = true)
    }
    BackHandler(enabled = !blocked && focus.location == ShellLocation.Content) {
        if (focus.navigation.getValue(currentDestination).requestFocusSafely()) {
            focus.handoffs.invalidate()
            focus.location = ShellLocation.RailFromBack
        }
    }
    BackHandler(enabled = !blocked && focus.location == ShellLocation.RailFromLeft) {
        selectDestination(currentDestination)
    }
    // RailFromBack deliberately falls through to the activity.

    val railOpen = focus.location != ShellLocation.Content || signOut.confirming
    val showPaneEntry = railOpen && spokenAccessibilityEnabled && !blocked
    Box(modifier = Modifier.fillMaxSize()) {
        IglooShell(
            user = user,
            serverOrigin = serverOrigin,
            currentDestination = currentDestination,
            // The rail stays open behind the dialog so the row that opened it stays legible;
            // IglooShell unmounts the scrim's draw node for the modal's lifetime.
            railOpen = railOpen,
            hiddenFromAccessibility = shellHidden,
            trackMenu = trackMenu,
            showPaneEntry = showPaneEntry,
            focus = focus,
            onDestinationSelected = { selectDestination(it) },
            onSwitchProfile = onSwitchProfile,
            onSignOut = onSignOut,
            signOut = signOut,
            onSignOutConfirm = onSignOutConfirm,
            // In the callback: `confirming` clears in the frame this arm is disposed (§9.3).
            onSignOutDismiss = {
                onSignOutDismiss()
                focus.signOut.requestFocus()
            },
        ) {
            ContentPane(
                currentDestination = currentDestination,
                home = home,
                movies = movies,
                moviesActions = moviesActions,
                shows = shows,
                showsActions = showsActions,
                music = music,
                musicActions = musicActions,
                search = search,
                searchActions = searchActions,
                watchRooms = watchRooms,
                watchRoomsActions = watchRoomsActions,
                openRoom = openRoom,
                voiceSearch = voiceSearch,
                trackLikes = trackLikes,
                // The details header owns the notice while the overlay is up.
                mutationNotice = (details.mutationNotice ?: trackLikes.notice ?: home.playbackNotice)
                    .takeIf { !anyDetailsOpen },
                // A Home launch has no details page to carry the failed exit save's Retry (§11.8).
                progressSyncError = progressSyncError.takeIf {
                    videoPlayOrigin.isHome && !playerOpen && !anyDetailsOpen
                },
                progressSyncFromHero = videoPlayOrigin == VideoPlayOrigin.HomeHero,
                onRetryProgressSync = videoPlayerViewModel::retryFailedSave,
                onRetryRail = onRetryRail,
                // Focus moves to the rail row first: it outlives the pane swap, while focus left
                // on the card would die with the Home tree.
                onSeeAllFromHome = { rail ->
                    val shelf = when (rail) {
                        HomeRail.LatestMovies -> IglooDestination.Movies
                        HomeRail.LatestShows -> IglooDestination.TvShows
                        HomeRail.LatestAlbums -> IglooDestination.Music
                        HomeRail.ContinueWatching, HomeRail.InTheaters -> null
                    }
                    if (shelf != null) {
                        if (rail == HomeRail.LatestAlbums) musicActions.onPressTab(MusicTab.Albums)
                        focus.navigation.getValue(shelf).requestFocus()
                        selectDestination(shelf)
                    }
                },
                onResumeEpisode = { episodeId, fromHero ->
                    homeResumeFromHero = fromHero
                    onResumeEpisode(episodeId)
                },
                open = open,
                focus = focus,
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                covered = shellHidden || railOpen,
                clearPane = signOut.confirming || (showPaneEntry && focus.pendingEntry == null),
            )
        }

        // Over the rail so nothing clips its focus glow; covered layers stay composed for restores.
        if (musicianOpen) {
            val launches = remember(loadedMusician) {
                musicPageLaunches(MusicPlayOrigin.MusicianDetails) { index ->
                    loadedMusician?.let { toMusicPlayRequest(it, startIndex = index) }
                }
            }
            DetailsLayer(hiddenFromAccessibility = musicPlayerOpen) {
                MusicianDetailsScreen(
                    state = musicianDetails.details,
                    onRetry = onRetryMusicianDetails,
                    onPlayAll = launches.play,
                    onShuffle = launches.shuffle,
                    onPlayTrack = launches.playTrack,
                    likes = trackLikes,
                    onToggleLike = onToggleTrackLike,
                    // Same-slot replacement: the origin stays, so Back lands where this opened.
                    onOpenAlbum = onAlbumSelected,
                    playReturnRequester = musicianPlayReturnRequester,
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                )
            }
        } else if (albumOpen) {
            // The action row needs a loaded, non-empty track list, so no deferred-play flow.
            val launches = remember(loadedAlbum) {
                musicPageLaunches(MusicPlayOrigin.AlbumDetails) { index ->
                    loadedAlbum?.let { toMusicPlayRequest(it, startIndex = index) }
                }
            }
            DetailsLayer(hiddenFromAccessibility = musicPlayerOpen) {
                AlbumDetailsScreen(
                    state = albumDetails.details,
                    onRetry = onRetryAlbumDetails,
                    onPlayAlbum = launches.play,
                    onShuffle = launches.shuffle,
                    onPlayTrack = launches.playTrack,
                    likes = trackLikes,
                    onToggleLike = onToggleTrackLike,
                    onOpenMusician = onMusicianSelected,
                    playReturnRequester = albumPlayReturnRequester,
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                )
            }
        } else if (showOpen) {
            DetailsLayer(hiddenFromAccessibility = playerOpen) {
                ShowDetailsScreen(
                    state = showDetails,
                    actions = showDetailsActions,
                    onPlayEpisode = { episodeId, site ->
                        showPlayArmedSite = site
                        onPlayShowEpisode(episodeId)
                    },
                    playReturnRequester = showPlayReturnRequester,
                    episodeReturnRequester = episodeReturnRequester,
                    progressSyncError = progressSyncError.takeIf { videoPlayOrigin.isShowDetails },
                    onRetryProgressSync = videoPlayerViewModel::retryFailedSave,
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                )
            }
        } else if (detailsOpen) {
            DetailsLayer(hiddenFromAccessibility = trailerOpen || playerOpen || roomOpen) {
                MovieDetailsScreen(
                    state = details.details,
                    actions = detailsActions,
                    isAdmin = user.isAdmin,
                    onPlay = {
                        deferredPlayArmed = true
                        onRequestPlayback()
                    },
                    playReturnRequester = playReturnRequester,
                    onPlayVideo = { video, site ->
                        deferredPlayArmed = false
                        moreMenuOpen = false
                        trailerRequest = TrailerRequest(
                            key = video.key,
                            title = video.title,
                            typeLabel = video.typeLabel,
                            origin = site,
                        )
                    },
                    extrasReturnRequester = extrasReturnRequester,
                    heroTrailerReturnRequester = heroTrailerReturnRequester,
                    moreMenuOpen = moreMenuOpen,
                    onOpenMoreMenu = {
                        deferredPlayArmed = false
                        moreMenuOpen = true
                    },
                    // The menu item fires before this dismiss, so on the hand-off to Playback
                    // Settings the flag is already set and the dialog's entry effect takes focus.
                    onDismissMoreMenu = {
                        moreMenuOpen = false
                        if (!playbackSettingsOpen) focus.restore(moreReturnRequester)
                    },
                    moreRequester = moreReturnRequester,
                    playbackSettingsOpen = playbackSettingsOpen,
                    onOpenPlaybackSettings = {
                        deferredPlayArmed = false
                        playbackSettingsOpen = true
                    },
                    onDismissPlaybackSettings = {
                        playbackSettingsOpen = false
                        focus.restore(moreReturnRequester)
                    },
                    onOpenWatchTogether = {
                        deferredPlayArmed = false
                        onOpenWatchTogether()
                    },
                    watchTogetherDialog = if (watchTogetherOpen) {
                        { WatchTogetherDialog(watchTogether, watchTogetherActions) }
                    } else {
                        null
                    },
                    mutationNotice = details.mutationNotice,
                    playbackNotice = details.playbackNotice,
                    progressSyncError = progressSyncError.takeIf {
                        detailsActions is MovieDetailsActions.Library &&
                            videoPlayOrigin == VideoPlayOrigin.MovieDetails
                    },
                    onRetryProgressSync = videoPlayerViewModel::retryFailedSave,
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                )
            }
        }

        if (roomOpen) {
            DetailsLayer(hiddenFromAccessibility = playerOpen, tag = "watch_room_layer") {
                WatchRoomScreen(
                    state = watchRoom,
                    actions = watchRoomActions,
                    watchReturnRequester = roomWatchReturnRequester,
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                )
            }
        }

        // Last children: the players draw over everything, and their own BackHandlers
        // out-register the host's gated ones while mounted.
        trailerRequest?.let { request ->
            TrailerPlayerScreen(
                videoKey = request.key,
                title = request.title,
                typeLabel = request.typeLabel,
                onClose = closeTrailer,
                engineFactory = trailerEngineFactory,
            )
        }
        musicPlayRequest?.let { request ->
            MusicPlayerScreen(
                request = request,
                onClose = closeMusicPlayer,
                engineFactory = musicPlayerEngineFactory,
                queueFetcher = musicQueueFetcher,
                // The saved request follows the queue, so recreation restores every track appended.
                onQueueChanged = { musicPlayRequest = it },
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            )
        }
        videoPlayRequest?.let { request ->
            // Keyed on the media: a hand-off disposes this screen (exit save, engine release) and
            // mounts a fresh one; mode and track changes copy the request and keep the key.
            key(request.media) {
                VideoPlayerScreen(
                    request = request,
                    viewModel = videoPlayerViewModel,
                    onClose = closeVideoPlayer,
                    onPlaybackModeRequested = { mode ->
                        videoPlayRequest = videoPlayRequest?.copy(mode = mode)
                    },
                    onTrackSelectionChanged = { audioTypeIndex, subtitleTypeIndex ->
                        // An equal copy is no write: the state compares structurally.
                        videoPlayRequest = videoPlayRequest?.copy(
                            audioTypeIndex = audioTypeIndex,
                            subtitleTypeIndex = subtitleTypeIndex,
                        )
                    },
                    engineFactory = videoPlayerEngineFactory,
                    prepareUpNext = prepareUpNext,
                    // The origin stays: the first episode's page is still the one it closes onto.
                    onAdvance = { next ->
                        videoPlayRequest = next
                        handedOffEpisode = true
                    },
                    room = watchRoom.toPlayerRoom(watchRoomActions).takeIf { request.watchRoomId != null },
                    topBarAccessory = if (request.watchRoomId != null) {
                        { RoomPresenceBadge(watchRoom) }
                    } else {
                        null
                    },
                )
            }
        }
    }

    // Once only, and never over an overlay: this runs after the overlay's own effect. Under
    // TalkBack it waits to be heard (§6.3), or TalkBack for TV parks on a node of its choosing.
    LaunchedEffect(Unit) {
        if (blocked) return@LaunchedEffect
        focus.contentStart.requestFocusAnnounced(spokenAccessibilityEnabled, focus.handoffs.checkpoint())
    }
}

@Composable
private fun IglooShell(
    user: AuthUser,
    serverOrigin: String,
    currentDestination: IglooDestination,
    railOpen: Boolean,
    trackMenu: TrackMenuState,
    showPaneEntry: Boolean,
    hiddenFromAccessibility: Boolean,
    focus: ShellFocus,
    onDestinationSelected: (IglooDestination) -> Unit,
    onSwitchProfile: () -> Unit,
    onSignOut: () -> Unit,
    signOut: SignOutUiState,
    onSignOutConfirm: () -> Unit,
    onSignOutDismiss: () -> Unit,
    /** The pane applies no gutter of its own (§2.5, §8.3). */
    content: @Composable () -> Unit,
) {
    val colors = IglooTheme.colors
    val layout = IglooTheme.layout

    // The pane is padded by the collapsed width only, so expansion overlays it and never reflows.
    val railWidth by animateDpAsState(
        targetValue = if (railOpen) layout.navRailExpandedWidth else layout.navRailCollapsedWidth,
        animationSpec = iglooTween(
            durationMillis = IglooMotion.STANDARD_MS,
            easing = if (railOpen) IglooEasing.standard else IglooEasing.exit,
        ),
        label = "railWidth",
    )
    val scrimAlpha by animateFloatAsState(
        targetValue = if (railOpen) SCRIM_ALPHA else 0f,
        animationSpec = iglooTween(IglooMotion.STANDARD_MS),
        label = "railScrim",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        // A partial overlay leaves uncovered descendants reachable unless their semantics are cleared.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("shell_content")
                .hiddenFromAccessibilityIf(hiddenFromAccessibility),
        ) {
            CompositionLocalProvider(
                LocalFocusHandoffs provides focus.handoffs,
                LocalPaneTrackMenu provides trackMenu,
            ) {
                content()
                // The modal owns the only scrim while mounted (§3.1).
                if (!signOut.confirming) {
                    IglooScrim(alpha = { scrimAlpha })
                }
                NavigationRail(
                    user = user,
                    serverOrigin = serverOrigin,
                    expanded = railOpen,
                    currentDestination = currentDestination,
                    contentStartRequester = focus.contentStart,
                    signOutRequester = focus.signOut,
                    navigationRequesters = focus.navigation,
                    onDestinationSelected = onDestinationSelected,
                    onSwitchProfile = onSwitchProfile,
                    onSignOut = onSignOut,
                    onRowFocused = focus::onRailRowFocused,
                    modifier = Modifier
                        .fillMaxHeight()
                        .clearedSemanticsIf(trackMenu.isOpen || signOut.confirming)
                        .layout { measurable, constraints ->
                            val width = constraints.constrainWidth(railWidth.roundToPx())
                            val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                            layout(width, child.height) { child.placeRelative(0, 0) }
                        }
                        .testTag("navigation_rail"),
                )
            }
            if (showPaneEntry) {
                // TalkBack routes physical arrows by geometry. Keep this right neighbour in
                // the gutter until focus lands, or TalkBack repeats the row during the wait.
                // Keep its inner edge clear of the first track’s Play button for TalkBack.
                Box(
                    Modifier
                        .padding(start = layout.navRailExpandedWidth - IglooTheme.spacing.sm)
                        .width(IglooTheme.spacing.sm)
                        .fillMaxHeight()
                        .semantics {
                            contentDescription = "${currentDestination.label} content"
                            focused = false
                            requestFocus {
                                onDestinationSelected(currentDestination)
                                true
                            }
                        },
                )
            }
        }

        if (signOut.confirming) {
            IglooConfirmDialog(
                title = "Sign out of Igloo?",
                body = "${user.name} will be removed from this TV. You'll need to sign in " +
                    "again to watch here.",
                confirmText = "Confirm sign out",
                dismissText = "Cancel",
                confirmVariant = IglooButtonVariant.Destructive,
                pending = signOut.pending,
                pendingText = "Signing out…",
                onConfirm = onSignOutConfirm,
                onDismiss = onSignOutDismiss,
            )
        }
    }
}

@Composable
private fun ContentPane(
    currentDestination: IglooDestination,
    home: HomeUiState,
    movies: LibraryUiState,
    moviesActions: LibraryActions,
    shows: LibraryUiState,
    showsActions: LibraryActions,
    music: MusicUiState,
    musicActions: MusicActions,
    search: SearchUiState,
    searchActions: SearchActions,
    watchRooms: WatchRoomsUiState,
    watchRoomsActions: WatchRoomsActions,
    openRoom: (Long) -> Unit,
    voiceSearch: VoiceSearch,
    trackLikes: TrackLikesUiState,
    mutationNotice: String?,
    progressSyncError: String?,
    progressSyncFromHero: Boolean,
    onRetryProgressSync: () -> Unit,
    onRetryRail: (HomeRail) -> Unit,
    onSeeAllFromHome: (HomeRail) -> Unit,
    onResumeEpisode: (episodeId: Long, fromHero: Boolean) -> Unit,
    open: DetailsNavigation,
    focus: ShellFocus,
    spokenAccessibilityEnabled: Boolean,
    covered: Boolean,
    clearPane: Boolean,
) {
    // Hoisted so a Home -> Movies -> Home trip restores the card (§6.3).
    val lastFocusedByRail =
        rememberSaveable(saver = enumKeyedSaver(HomeRail.entries)) { mutableStateMapOf() }
    var heroPageKind by rememberSaveable { mutableStateOf<HomeHeroKind?>(null) }

    // ContentPane's `when` has no SaveableStateHolder, so state saved inside a removed branch is
    // discarded on a switch; held here, it survives the trip.
    val gridStates = GRID_DESTINATIONS.associateWith { rememberLazyGridState() }
    val lastFocusedIds = rememberSaveable(saver = enumKeyedSaver(IglooDestination.entries)) {
        mutableStateMapOf()
    }
    val navigationRequester = focus.navigation.getValue(currentDestination)
    val returnRequester = focus.returns.getValue(currentDestination)
    val musiciansGridState = rememberLazyGridState()
    val albumsGridState = rememberLazyGridState()
    val tracksListState = rememberLazyListState()
    var lastFocusedMusicianId by rememberSaveable { mutableStateOf<Long?>(null) }
    var lastFocusedAlbumId by rememberSaveable { mutableStateOf<Long?>(null) }
    var lastFocusedTrack by rememberSaveable(stateSaver = TrackFocusMemory.Saver) {
        mutableStateOf<TrackFocusMemory?>(null)
    }
    val searchMemory = rememberSearchPaneMemory()

    // Handed to the sections: backdrops and rail scroll surfaces don't take it (§2.5, §8.3).
    val contentInset = PaddingValues(
        start = IglooTheme.layout.navRailCollapsedWidth + IglooTheme.spacing.xl,
        end = IglooTheme.layout.safeAreaHorizontal,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("content_pane")
            .onFocusChanged {
                if (it.hasFocus) {
                    focus.location = ShellLocation.Content
                    focus.handoffs.invalidate()
                }
            }
            .semantics {
                // Rail and content are each a traversal group, so TalkBack does not interleave
                // rows that share a y position.
                isTraversalGroup = true
                // No text node names the destination any more; the platform fires a pane-title
                // change, so this tells TalkBack the destination changed.
                paneTitle = currentDestination.label
            }
            .clearedSemanticsIf(clearPane),
    ) {
        when (currentDestination) {
            IglooDestination.Home -> HomeRails(
                home = home,
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                mutationNotice = mutationNotice,
                progressSyncError = progressSyncError,
                progressSyncFromHero = progressSyncFromHero,
                onRetryProgressSync = onRetryProgressSync,
                contentInset = contentInset,
                onRetryRail = onRetryRail,
                onResumeEpisode = onResumeEpisode,
                open = open,
                railReturnRequesters = focus.rails,
                contentStartRequester = focus.contentStart,
                navigationRequester = navigationRequester,
                lastFocusedByRail = lastFocusedByRail,
                heroPageKind = heroPageKind,
                onHeroPageChange = { heroPageKind = it },
                onSeeAll = onSeeAllFromHome,
            )

            IglooDestination.WatchRooms -> WatchRoomsScreen(
                state = watchRooms,
                actions = watchRoomsActions,
                contentInset = contentInset,
                gridState = gridStates.getValue(currentDestination),
                contentStartRequester = focus.contentStart,
                navigationRequester = navigationRequester,
                returnRequester = returnRequester,
                lastFocusedId = lastFocusedIds[currentDestination],
                onItemFocused = { lastFocusedIds[currentDestination] = it },
                onRoomSelected = openRoom,
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            )

            // Reset the pane's local requesters on a switch, keeping each grid's scroll and focus.
            IglooDestination.Movies, IglooDestination.TvShows -> key(currentDestination) {
                val isMovies = currentDestination == IglooDestination.Movies
                LibraryScreen(
                    state = if (isMovies) movies else shows,
                    actions = if (isMovies) moviesActions else showsActions,
                    contentInset = contentInset,
                    gridState = gridStates.getValue(currentDestination),
                    contentStartRequester = focus.contentStart,
                    navigationRequester = navigationRequester,
                    returnRequester = returnRequester,
                    lastFocusedId = lastFocusedIds[currentDestination],
                    onItemFocused = { lastFocusedIds[currentDestination] = it },
                    onItemSelected = { id ->
                        if (isMovies) {
                            open.movie(DetailsOrigin.MoviesGrid, id)
                        } else {
                            open.show(DetailsOrigin.ShowsGrid, id)
                        }
                    },
                    spokenAccessibilityEnabled = spokenAccessibilityEnabled,
                )
            }

            IglooDestination.Music -> MusicScreen(
                state = music,
                likes = trackLikes,
                actions = musicActions,
                contentInset = contentInset,
                musiciansGridState = musiciansGridState,
                albumsGridState = albumsGridState,
                tracksListState = tracksListState,
                contentStartRequester = focus.contentStart,
                navigationRequester = navigationRequester,
                returnRequester = returnRequester,
                lastFocusedMusicianId = lastFocusedMusicianId,
                onMusicianFocused = { lastFocusedMusicianId = it },
                lastFocusedAlbumId = lastFocusedAlbumId,
                onAlbumFocused = { lastFocusedAlbumId = it },
                lastFocusedTrack = lastFocusedTrack,
                onTrackFocused = { lastFocusedTrack = it },
                onMusicianSelected = { musicianId -> open.musician(DetailsOrigin.Music, musicianId) },
                onAlbumSelected = { albumId -> open.album(DetailsOrigin.Music, albumId) },
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            )

            IglooDestination.Search -> SearchScreen(
                state = search,
                likes = trackLikes,
                actions = searchActions,
                voiceSearch = voiceSearch,
                contentInset = contentInset,
                memory = searchMemory,
                contentStartRequester = focus.contentStart,
                navigationRequester = navigationRequester,
                returnRequester = returnRequester,
                covered = covered,
                onMovieSelected = { movieId -> open.movie(DetailsOrigin.Search, movieId) },
                onShowSelected = { showId -> open.show(DetailsOrigin.Search, showId) },
                onAlbumSelected = { albumId -> open.album(DetailsOrigin.Search, albumId) },
                onMusicianSelected = { musicianId -> open.musician(DetailsOrigin.Search, musicianId) },
                spokenAccessibilityEnabled = spokenAccessibilityEnabled,
            )

            IglooDestination.Settings -> PlaceholderContent(
                currentDestination = currentDestination,
                mutationNotice = mutationNotice,
                contentInset = contentInset,
                contentStartRequester = focus.contentStart,
                navigationRequester = navigationRequester,
            )
        }
    }

    val pending = focus.pendingEntry
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        focus.contentStart.requestFocusAnnounced(spokenAccessibilityEnabled, pending)
        if (focus.pendingEntry === pending) focus.pendingEntry = null
    }
}

private val GRID_DESTINATIONS = listOf(IglooDestination.Movies, IglooDestination.TvShows, IglooDestination.WatchRooms)

private enum class MusicPlayOrigin { AlbumDetails, MusicianDetails, MusicPane, SearchPane }

private class MusicPageLaunches(
    val play: () -> Unit,
    val shuffle: () -> Unit,
    val playTrack: (Int) -> Unit,
)

private enum class VideoPlayOrigin {
    MovieDetails,
    HomeHero,
    ContinueWatchingRail,
    ShowDetailsHero,
    ShowDetailsEpisode,
    WatchRoom,
}

private enum class RoomOrigin { WatchRoomsPane, MovieDetails }

private val EpisodeLaunchSite.origin: VideoPlayOrigin
    get() = when (this) {
        EpisodeLaunchSite.Hero -> VideoPlayOrigin.ShowDetailsHero
        EpisodeLaunchSite.EpisodesRail -> VideoPlayOrigin.ShowDetailsEpisode
    }

private val VideoPlayOrigin.episodeSite: EpisodeLaunchSite?
    get() = EpisodeLaunchSite.entries.firstOrNull { it.origin == this }

private val VideoPlayOrigin?.isHome: Boolean
    get() = this == VideoPlayOrigin.HomeHero || this == VideoPlayOrigin.ContinueWatchingRail

private val VideoPlayOrigin?.isShowDetails: Boolean
    get() = this?.episodeSite != null

@Composable
private fun HomeRails(
    home: HomeUiState,
    spokenAccessibilityEnabled: Boolean,
    mutationNotice: String?,
    progressSyncError: String?,
    progressSyncFromHero: Boolean,
    onRetryProgressSync: () -> Unit,
    contentInset: PaddingValues,
    onRetryRail: (HomeRail) -> Unit,
    onResumeEpisode: (episodeId: Long, fromHero: Boolean) -> Unit,
    open: DetailsNavigation,
    railReturnRequesters: Map<HomeRail, FocusRequester>,
    contentStartRequester: FocusRequester,
    navigationRequester: FocusRequester,
    lastFocusedByRail: MutableMap<HomeRail, Long>,
    heroPageKind: HomeHeroKind?,
    onHeroPageChange: (HomeHeroKind?) -> Unit,
    onSeeAll: (HomeRail) -> Unit,
) {
    // heroVisible gates both attachment sites in one composition, so the entry requester is never
    // on two nodes at once (§11.3.1).
    val heroVisible = home.hero !is HomeHeroState.Hidden
    val sectionOrder = buildList {
        if (heroVisible) add(HERO_SECTION)
        if (progressSyncError != null) add(RETRY_SECTION)
        addAll(HomeRail.entries)
    }
    val scrollState = rememberScrollState()
    val sectionColumn = rememberAnnouncedSectionColumn(
        scrollState = scrollState,
        screenReader = spokenAccessibilityEnabled,
        order = sectionOrder,
        requesterFor = { column, key ->
            when {
                key == HERO_SECTION -> contentStartRequester
                key == HomeRail.ContinueWatching && !heroVisible -> contentStartRequester
                else -> column.section(key).entry
            }
        },
    )
    fun tools(key: Any) = sectionColumn.section(key)
    // A progress Retry between hero and rail takes Down, or a player closed onto the hero would
    // leave it a Down and an Up away.
    val heroDownRequester =
        tools(if (progressSyncError != null) RETRY_SECTION else HomeRail.ContinueWatching).entry
    // Matters only when the hero hides while focused.
    val onHeroFocus = rememberRefocusAfterSwap(home.hero, spokenAccessibilityEnabled) {
        contentStartRequester.requestFocus()
    }
    // A Retry that clears while focused hands focus back to what the player closed onto.
    val onProgressRetryFocus = rememberRefocusAfterSwap(progressSyncError, spokenAccessibilityEnabled) {
        if (progressSyncError == null &&
            (progressSyncFromHero ||
                !railReturnRequesters.getValue(HomeRail.ContinueWatching).requestFocusSafely())
        ) {
            contentStartRequester.requestFocusSafely()
        }
    }

    SectionEdgeTargets(
        column = sectionColumn,
        edgeLabel = "More on Home",
        contentInset = contentInset,
    ) { viewport ->
        Column(
            modifier = viewport.verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
        ) {
            // Inside the scroll, so it scrolls away rather than costing the hero its top edge.
            if (mutationNotice != null) ShellMutationNotice(mutationNotice, contentInset)

            if (heroVisible) {
                HomeHero(
                    state = home.hero,
                    pageKind = heroPageKind,
                    onPageChange = onHeroPageChange,
                    entryRequester = contentStartRequester,
                    leftFocusRequester = navigationRequester,
                    downFocusRequester = heroDownRequester,
                    contentInset = contentInset,
                    screenReader = spokenAccessibilityEnabled,
                    onOpenMovie = { movieId -> open.movie(DetailsOrigin.Hero, movieId) },
                    onOpenShow = { showId -> open.show(DetailsOrigin.Hero, showId) },
                    onResumeEpisode = { episodeId -> onResumeEpisode(episodeId, true) },
                    modifier = Modifier.announcedSection(tools(HERO_SECTION)).onFocusChanged { onHeroFocus(it.hasFocus) },
                )
            }

            if (progressSyncError != null) {
                ProgressSyncRetry(
                    message = progressSyncError,
                    onRetry = onRetryProgressSync,
                    retryModifier = Modifier.announcedSection(tools(RETRY_SECTION))
                        .focusRequester(tools(RETRY_SECTION).entry)
                        .focusProperties {
                            left = navigationRequester
                            right = FocusRequester.Cancel
                        }
                        .onFocusChanged { onProgressRetryFocus(it.isFocused) }
                        .testTag("home_progress_retry"),
                    modifier = Modifier
                        .padding(contentInset)
                        .testTag("home_progress_error"),
                )
            }

            val wiring = HomeRailWiring(
                contentInset = contentInset,
                leftFocusRequester = navigationRequester,
                lastFocusedByRail = lastFocusedByRail,
                returnRequesters = railReturnRequesters,
                onRetry = onRetryRail,
                onSeeAll = onSeeAll,
                screenReader = spokenAccessibilityEnabled,
                // Between rails the d-pad is spatial; only the hero's Down is wired to the entry card.
                entryOnly = tools(HERO_SECTION).hasFocus,
                tools = ::tools,
            )

            HomeRailSection(
                rail = HomeRail.ContinueWatching,
                state = home.continueWatching,
                itemKey = { it.railKey },
                wiring = wiring,
                entryRequester = contentStartRequester.takeIf { !heroVisible },
            ) { item, itemModifier, cardAspect ->
                when (item) {
                    is HomeContinueItem.Movie -> PosterItemCard(
                        item = item.movie,
                        onClick = railOpener(open.movie, HomeRail.ContinueWatching, item.movie.id),
                        progress = PosterCardProgress(item.progressFraction, item.progressDescription),
                        aspect = cardAspect,
                        modifier = itemModifier.testTag("continue_card_${item.movie.id}"),
                    )
                    is HomeContinueItem.Episode -> IglooPosterCard(
                        title = item.showTitle,
                        subtitle = item.subtitle,
                        imageUrl = item.posterUrl,
                        onClick = { onResumeEpisode(item.episodeId, false) },
                        actionLabel = continueEpisodeActionLabel(item),
                        progress = PosterCardProgress(item.progressFraction, item.progressDescription),
                        aspect = cardAspect,
                        fallbackIcon = IglooIcons.TvShows,
                        modifier = itemModifier.testTag("continue_episode_card_${item.episodeId}"),
                    )
                }
            }

            wiring.LatestRail(HomeRail.LatestMovies, home.latestMovies, LibraryKind.Movies.cards, open.movie)
            wiring.LatestRail(HomeRail.LatestShows, home.latestShows, LibraryKind.Shows.cards, open.show)
            wiring.LatestRail(HomeRail.LatestAlbums, home.latestAlbums, albumCards, open.album)

            HomeRailSection(
                rail = HomeRail.InTheaters,
                state = home.inTheaters,
                itemKey = { it.id },
                wiring = wiring,
            ) { movie, itemModifier, cardAspect ->
                InTheatersCard(
                    movie = movie,
                    aspect = cardAspect,
                    onClick = railOpener(open.theaterMovie, HomeRail.InTheaters, movie.id),
                    modifier = itemModifier.testTag("theater_card_${movie.id}"),
                )
            }
        }
    }
}

private class HomeRailWiring(
    val contentInset: PaddingValues,
    val leftFocusRequester: FocusRequester,
    val lastFocusedByRail: MutableMap<HomeRail, Long>,
    val returnRequesters: Map<HomeRail, FocusRequester>,
    val onRetry: (HomeRail) -> Unit,
    val onSeeAll: (HomeRail) -> Unit,
    val screenReader: Boolean,
    val entryOnly: Boolean,
    val tools: (HomeRail) -> AnnouncedSection,
)

private const val HERO_SECTION = "hero"
private const val RETRY_SECTION = "retry"

@Composable
private fun <T> HomeRailWiring.LatestRail(
    rail: HomeRail,
    state: IglooRailState<T>,
    cards: MediaCards<T>,
    open: (DetailsOrigin, Long) -> Unit,
) {
    HomeRailSection(
        rail = rail,
        state = state,
        itemKey = cards.id,
        wiring = this,
        cardAspect = if (rail == HomeRail.LatestAlbums) {
            IglooTheme.layout.albumAspect
        } else {
            IglooTheme.layout.posterAspect
        },
    ) { item, modifier, _ ->
        cards.Card(item, { open(DetailsOrigin.Rail(rail), it) }, modifier)
    }
}

/** §11.3.2. Only the first section holds the pane's [entryRequester]. */
@Composable
private fun <T> HomeRailSection(
    rail: HomeRail,
    state: IglooRailState<T>,
    itemKey: (T) -> Long,
    wiring: HomeRailWiring,
    entryRequester: FocusRequester? = null,
    cardAspect: Float = IglooTheme.layout.posterAspect,
    itemContent: @Composable (item: T, itemModifier: Modifier, cardAspect: Float) -> Unit,
) {
    val copy = rail.copy
    val seeAll = copy.seeAll
    val tools = wiring.tools(rail)
    val entries = remember(state) { state.withSeeAll(itemKey, seeAll = seeAll != null) }
    IglooMediaRail(
        entryOnly = wiring.entryOnly,
        screenReader = wiring.screenReader,
        contentInset = wiring.contentInset,
        title = copy.title,
        state = entries,
        itemKey = { it.key },
        entryRequester = entryRequester ?: tools.entry,
        modifier = Modifier.announcedSection(tools),
        leftFocusRequester = wiring.leftFocusRequester,
        lastFocusedKey = wiring.lastFocusedByRail[rail],
        onItemFocused = { wiring.lastFocusedByRail[rail] = it },
        loadingLabel = copy.loadingLabel,
        emptyIcon = copy.emptyIcon,
        emptyText = copy.emptyText,
        onRetry = { wiring.onRetry(rail) },
        returnRequester = wiring.returnRequesters.getValue(rail),
        cardAspect = cardAspect,
    ) { entry, itemModifier, aspect ->
        when (entry) {
            is RailEntry.Item -> itemContent(entry.item, itemModifier, aspect)
            RailEntry.SeeAll -> if (seeAll != null) {
                SeeAllCard(
                    subtitle = seeAll.shelf,
                    label = "See all ${seeAll.spokenShelf}",
                    icon = copy.emptyIcon,
                    aspect = aspect,
                    onClick = { wiring.onSeeAll(rail) },
                    modifier = itemModifier.testTag("home_see_all_${seeAll.tag}"),
                )
            }
        }
    }
}

private class HomeSeeAll(val shelf: String, val spokenShelf: String, val tag: String)

private class HomeRailCopy(
    val title: String,
    val loadingLabel: String,
    val emptyText: String,
    val emptyIcon: ImageVector,
    val seeAll: HomeSeeAll? = null,
)

private val HomeRail.copy: HomeRailCopy
    get() = when (this) {
        HomeRail.ContinueWatching -> HomeRailCopy(
            title = "Continue Watching",
            loadingLabel = "Loading continue watching",
            emptyText = "Nothing in progress yet. Movies and episodes you start watching appear here.",
            emptyIcon = IglooIcons.Movies,
        )
        HomeRail.LatestMovies -> HomeRailCopy(
            title = "Recently Added Movies",
            loadingLabel = "Loading recently added movies",
            emptyText = "No movies in your library yet. Add a movies folder on the server and run a scan.",
            emptyIcon = IglooIcons.Movies,
            seeAll = HomeSeeAll(shelf = "Movies", spokenShelf = "movies", tag = "movies"),
        )
        HomeRail.LatestShows -> HomeRailCopy(
            title = "Recently Added Shows",
            loadingLabel = "Loading recently added shows",
            emptyText = "No shows in your library yet. Add a shows folder on the server and run a scan.",
            emptyIcon = IglooIcons.TvShows,
            seeAll = HomeSeeAll(shelf = "TV Shows", spokenShelf = "TV shows", tag = "shows"),
        )
        HomeRail.LatestAlbums -> HomeRailCopy(
            title = "Recently Added Albums",
            loadingLabel = "Loading recently added albums",
            emptyText = MusicTab.Albums.emptyMessage(),
            emptyIcon = IglooIcons.Music,
            seeAll = HomeSeeAll(shelf = "Albums", spokenShelf = "albums", tag = "albums"),
        )
        HomeRail.InTheaters -> HomeRailCopy(
            title = "Now Playing in Theaters",
            loadingLabel = "Loading movies in theaters",
            emptyText = "No movies are playing in theaters right now. Check back later.",
            emptyIcon = IglooIcons.Movies,
        )
    }

private fun railOpener(
    open: (DetailsOrigin, Long) -> Unit,
    rail: HomeRail,
    id: Long,
): () -> Unit = { open(DetailsOrigin.Rail(rail), id) }

/** One inert focus target (§10): the pane needs an anchor, not an action it can't perform. */
@Composable
private fun PlaceholderContent(
    currentDestination: IglooDestination,
    mutationNotice: String?,
    contentInset: PaddingValues,
    contentStartRequester: FocusRequester,
    navigationRequester: FocusRequester,
) {
    val colors = IglooTheme.colors
    // Still: §7.2's one-loop carve-out names the welcome screen alone.
    val still = remember { mutableFloatStateOf(0f) }
    var focused by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .iglooAuroraBackdrop(still),
    ) {
        if (mutationNotice != null) {
            ShellMutationNotice(
                mutationNotice,
                contentInset,
                modifier = Modifier.align(Alignment.TopStart),
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .insetHorizontally(contentInset)
                .padding(bottom = IglooTheme.layout.safeAreaVertical)
                .widthIn(max = PLACEHOLDER_TEXT_MAX_WIDTH.scaled())
                .focusRing(
                    focused = focused,
                    radius = IglooTheme.radius.lg,
                    scaleOnFocus = false,
                )
                .focusRequester(contentStartRequester)
                .focusProperties {
                    left = navigationRequester
                    right = FocusRequester.Cancel
                    up = FocusRequester.Cancel
                    down = FocusRequester.Cancel
                }
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clearAndSetSemantics {
                    heading()
                    contentDescription =
                        "${currentDestination.label}. ${currentDestination.supportingText}"
                }
                .padding(IglooTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        ) {
            IglooText(
                text = currentDestination.label,
                style = IglooTheme.typography.display,
                color = colors.foreground,
            )
            IglooText(
                text = currentDestination.supportingText,
                style = IglooTheme.typography.bodyLarge,
                color = colors.foreground,
            )
        }
    }
}

private val PLACEHOLDER_TEXT_MAX_WIDTH = 520.dp

@Composable
private fun DetailsLayer(
    hiddenFromAccessibility: Boolean,
    tag: String = "details_layer",
    content: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .testTag(tag)
            .hiddenFromAccessibilityIf(hiddenFromAccessibility),
    ) {
        content()
    }
}

@Composable
private fun ShellMutationNotice(
    text: String,
    contentInset: PaddingValues,
    modifier: Modifier = Modifier,
) {
    IglooNotice(
        text = text,
        modifier = modifier
            .padding(contentInset)
            .padding(top = IglooTheme.layout.safeAreaVertical)
            .testTag("shell_mutation_notice"),
    )
}
