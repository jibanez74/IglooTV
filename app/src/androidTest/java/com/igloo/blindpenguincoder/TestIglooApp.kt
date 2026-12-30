package com.igloo.blindpenguincoder

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.data.model.AuthUser
import com.igloo.blindpenguincoder.feature.home.HomeContinueItem
import com.igloo.blindpenguincoder.feature.home.HomeHeroState
import com.igloo.blindpenguincoder.feature.home.HomeRail
import com.igloo.blindpenguincoder.feature.home.HomeTheaterMovie
import com.igloo.blindpenguincoder.feature.home.HomeUiState
import com.igloo.blindpenguincoder.feature.home.IglooApp
import com.igloo.blindpenguincoder.feature.home.SignOutUiState
import com.igloo.blindpenguincoder.feature.library.LibraryActions
import com.igloo.blindpenguincoder.feature.library.LibraryKind
import com.igloo.blindpenguincoder.feature.library.LibraryUiState
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsActions
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsUiState
import com.igloo.blindpenguincoder.feature.music.AlbumCardUi
import com.igloo.blindpenguincoder.feature.music.AlbumDetailsUiState
import com.igloo.blindpenguincoder.feature.music.MusicActions
import com.igloo.blindpenguincoder.feature.music.MusicUiState
import com.igloo.blindpenguincoder.feature.music.MusicianDetailsUiState
import com.igloo.blindpenguincoder.feature.music.TrackLikesUiState
import com.igloo.blindpenguincoder.feature.player.VideoPlayerViewModel
import com.igloo.blindpenguincoder.feature.search.SearchActions
import com.igloo.blindpenguincoder.feature.search.SearchUiState
import com.igloo.blindpenguincoder.feature.search.VoiceSearch
import com.igloo.blindpenguincoder.feature.settings.HevcCopySetting
import com.igloo.blindpenguincoder.feature.settings.SettingsUiState
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.feature.shows.EpisodeLaunchSite
import com.igloo.blindpenguincoder.feature.shows.ShowDetailsActions
import com.igloo.blindpenguincoder.feature.shows.ShowDetailsUiState
import com.igloo.blindpenguincoder.feature.watchrooms.CreatedRoom
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomActions
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomUiState
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomsActions
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomsUiState
import com.igloo.blindpenguincoder.feature.watchrooms.WatchTogetherActions
import com.igloo.blindpenguincoder.feature.watchrooms.WatchTogetherUiState
import com.igloo.blindpenguincoder.playback.media3.MusicPlayerEngine
import com.igloo.blindpenguincoder.playback.media3.VideoPlayerEngine
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.UpNextEpisode
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.queue.InertMusicQueueFetcher
import com.igloo.blindpenguincoder.playback.youtube.TrailerPlayerEngine
import com.igloo.blindpenguincoder.playback.youtube.youTubeIFrameEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

internal val testAuthUser = AuthUser(
    id = 1,
    name = "Jose",
    isAdmin = false,
    avatar = null,
    hasPin = false,
)

internal const val TEST_SERVER_ORIGIN = "http://igloo.test:8080"

internal fun testHomeState(
    hero: HomeHeroState = HomeHeroState.Hidden,
    continueWatching: List<HomeContinueItem> = testContinueMovies,
    latestMovies: List<PosterItem>? = null,
    latestShows: List<PosterItem>? = null,
    latestAlbums: List<AlbumCardUi>? = null,
    inTheaters: List<HomeTheaterMovie>? = null,
) = HomeUiState(
    hero = hero,
    continueWatching = IglooRailState.Loaded(continueWatching),
    latestMovies = latestMovies.toRailState(),
    latestShows = latestShows.toRailState(),
    latestAlbums = latestAlbums.toRailState(),
    inTheaters = inTheaters.toRailState(),
)

private fun <T> List<T>?.toRailState(): IglooRailState<T> =
    if (this == null) IglooRailState.Loading else IglooRailState.Loaded(this)

// Callers own the [IglooTheme] wrapper. [spokenAccessibilityEnabled] is a parameter because an
// instrumented run never sees a screen reader: `UiAutomation` suppresses TalkBack.
@Composable
internal fun TestIglooApp(
    user: AuthUser = testAuthUser,
    serverOrigin: String = TEST_SERVER_ORIGIN,
    signOut: SignOutUiState = SignOutUiState(),
    home: HomeUiState = HomeUiState(),
    movies: LibraryUiState = testLibraryState(),
    moviesActions: LibraryActions = inertLibraryActions,
    shows: LibraryUiState = testLibraryState(LibraryKind.Shows),
    showsActions: LibraryActions = inertLibraryActions,
    music: MusicUiState = testMusicState(),
    musicActions: MusicActions = inertMusicActions,
    search: SearchUiState = SearchUiState(),
    searchActions: SearchActions = inertSearchActions,
    watchRooms: WatchRoomsUiState = testWatchRoomsState(),
    watchRoomsActions: WatchRoomsActions = inertWatchRoomsActions,
    watchRoom: WatchRoomUiState = closedWatchRoomState,
    watchRoomActions: WatchRoomActions = inertWatchRoomActions,
    onRoomSelected: (Long) -> Unit = {},
    onLeaveRoom: () -> Unit = {},
    roomPlayRequests: Flow<VideoPlayRequest> = emptyFlow(),
    watchTogether: WatchTogetherUiState = WatchTogetherUiState(),
    watchTogetherActions: WatchTogetherActions = inertWatchTogetherActions,
    onOpenWatchTogether: () -> Unit = {},
    createdRooms: Flow<CreatedRoom> = emptyFlow(),
    voiceSearch: VoiceSearch = remember { FakeVoiceSearch() },
    settings: SettingsUiState = SettingsUiState(HevcCopySetting.On),
    onSetHevcCopy: (Boolean) -> Unit = {},
    searchPlayRequests: Flow<MusicPlayRequest> = emptyFlow(),
    details: MovieDetailsUiState = MovieDetailsUiState(),
    detailsActions: MovieDetailsActions = inertDetailsActions,
    showDetails: ShowDetailsUiState = ShowDetailsUiState(),
    showDetailsActions: ShowDetailsActions = inertShowDetailsActions,
    onShowSelected: (Long) -> Unit = {},
    albumDetails: AlbumDetailsUiState = AlbumDetailsUiState(),
    onAlbumSelected: (Long) -> Unit = {},
    musicianDetails: MusicianDetailsUiState = MusicianDetailsUiState(),
    onMusicianSelected: (Long) -> Unit = {},
    trackLikes: TrackLikesUiState = TrackLikesUiState(likedIds = emptySet()),
    onRequestPlayback: () -> Unit = {},
    videoPlayerViewModel: VideoPlayerViewModel = rememberInertVideoPlayerViewModel(),
    videoPlayerEngineFactory: (Context, VideoPlayRequest) -> VideoPlayerEngine =
        fakeVideoPlayerEngineFactory,
    musicPlayerEngineFactory: (Context, MusicPlayRequest) -> MusicPlayerEngine =
        fakeMusicPlayerEngineFactory,
    playRequests: Flow<VideoPlayRequest> = emptyFlow(),
    musicPlayRequests: Flow<MusicPlayRequest> = emptyFlow(),
    homePlayRequests: Flow<VideoPlayRequest> = emptyFlow(),
    onResumeEpisode: (Long) -> Unit = {},
    showPlayRequests: Flow<VideoPlayRequest> = emptyFlow(),
    onPlayShowEpisode: (Long) -> Unit = {},
    prepareUpNext: suspend (UpNextEpisode) -> ApiResult<VideoPlayRequest> = { ApiResult.Failure(AppError.Network) },
    rereadFile: suspend (VideoPlayRequest) -> ApiResult<VideoPlayRequest> = { ApiResult.Failure(AppError.Network) },
    onPlayerLandedOnEpisode: (Long, Long, EpisodeLaunchSite) -> Unit = { _, _, _ -> },
    onRetryRail: (HomeRail) -> Unit = {},
    onMovieSelected: (Long) -> Unit = {},
    onTheaterMovieSelected: (Long) -> Unit = {},
    onCloseDetails: () -> Unit = {},
    onSwitchProfile: () -> Unit = {},
    onSignOut: () -> Unit = {},
    onSignOutConfirm: () -> Unit = {},
    onSignOutDismiss: () -> Unit = {},
    trailerEngineFactory: (Context, String) -> TrailerPlayerEngine = { context, key ->
        youTubeIFrameEngine(context, key, serverOrigin)
    },
    spokenAccessibilityEnabled: Boolean = false,
) {
    IglooApp(
        user = user,
        serverOrigin = serverOrigin,
        signOut = signOut,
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
        watchRoom = watchRoom,
        watchRoomActions = watchRoomActions,
        onRoomSelected = onRoomSelected,
        onLeaveRoom = onLeaveRoom,
        roomPlayRequests = roomPlayRequests,
        watchTogether = watchTogether,
        watchTogetherActions = watchTogetherActions,
        onOpenWatchTogether = onOpenWatchTogether,
        createdRooms = createdRooms,
        voiceSearch = voiceSearch,
        settings = settings,
        onSetHevcCopy = onSetHevcCopy,
        searchPlayRequests = searchPlayRequests,
        details = details,
        detailsActions = detailsActions,
        showDetails = showDetails,
        showDetailsActions = showDetailsActions,
        onShowSelected = onShowSelected,
        albumDetails = albumDetails,
        onRetryAlbumDetails = {},
        onAlbumSelected = onAlbumSelected,
        musicianDetails = musicianDetails,
        onRetryMusicianDetails = {},
        onMusicianSelected = onMusicianSelected,
        trackLikes = trackLikes,
        onToggleTrackLike = {},
        onRequestPlayback = onRequestPlayback,
        videoPlayerViewModel = videoPlayerViewModel,
        videoPlayerEngineFactory = videoPlayerEngineFactory,
        musicPlayerEngineFactory = musicPlayerEngineFactory,
        musicQueueFetcher = InertMusicQueueFetcher,
        playRequests = playRequests,
        musicPlayRequests = musicPlayRequests,
        homePlayRequests = homePlayRequests,
        onResumeEpisode = onResumeEpisode,
        showPlayRequests = showPlayRequests,
        onPlayShowEpisode = onPlayShowEpisode,
        prepareUpNext = prepareUpNext,
        rereadFile = rereadFile,
        onPlayerLandedOnEpisode = onPlayerLandedOnEpisode,
        onRetryRail = onRetryRail,
        onMovieSelected = onMovieSelected,
        onTheaterMovieSelected = onTheaterMovieSelected,
        onCloseDetails = onCloseDetails,
        onSwitchProfile = onSwitchProfile,
        onSignOut = onSignOut,
        onSignOutConfirm = onSignOutConfirm,
        onSignOutDismiss = onSignOutDismiss,
        trailerEngineFactory = trailerEngineFactory,
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
    )
}

@Composable
internal fun TestNavigationShell(
    home: HomeUiState,
    initialSignOut: SignOutUiState = SignOutUiState(),
    onSwitchProfile: () -> Unit = {},
    onConfirm: () -> Unit = {},
    spokenAccessibilityEnabled: Boolean = false,
) {
    var signOut by remember { mutableStateOf(initialSignOut) }
    TestIglooApp(
        home = home,
        signOut = signOut,
        onSwitchProfile = onSwitchProfile,
        onSignOut = { signOut = SignOutUiState(confirming = true) },
        onSignOutConfirm = {
            onConfirm()
            signOut = SignOutUiState()
        },
        onSignOutDismiss = { signOut = SignOutUiState() },
        spokenAccessibilityEnabled = spokenAccessibilityEnabled,
    )
}
