package com.igloo.blindpenguincoder

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.compose.viewModel
import com.igloo.blindpenguincoder.core.design.IglooMotion
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.UiScale
import com.igloo.blindpenguincoder.core.design.iglooTween
import com.igloo.blindpenguincoder.feature.auth.AppAuthState
import com.igloo.blindpenguincoder.feature.auth.AuthenticatedSessionViewModelStoreOwner
import com.igloo.blindpenguincoder.feature.auth.LoginViewModel
import com.igloo.blindpenguincoder.feature.auth.PinEntryScreen
import com.igloo.blindpenguincoder.feature.auth.PinEntryViewModel
import com.igloo.blindpenguincoder.feature.auth.ProfilePickerScreen
import com.igloo.blindpenguincoder.feature.auth.ProfilePickerViewModel
import com.igloo.blindpenguincoder.feature.auth.QuickConnectViewModel
import com.igloo.blindpenguincoder.feature.auth.ServerSetupScreen
import com.igloo.blindpenguincoder.feature.auth.ServerSetupViewModel
import com.igloo.blindpenguincoder.feature.auth.SignInScreen
import com.igloo.blindpenguincoder.feature.auth.WelcomeScreen
import com.igloo.blindpenguincoder.feature.boot.SplashScreen
import com.igloo.blindpenguincoder.feature.home.HomeViewModel
import com.igloo.blindpenguincoder.feature.home.IglooApp
import com.igloo.blindpenguincoder.feature.home.SignOutViewModel
import com.igloo.blindpenguincoder.feature.library.LibraryViewModel
import com.igloo.blindpenguincoder.feature.library.actions
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsActions
import com.igloo.blindpenguincoder.feature.movies.MovieDetailsViewModel
import com.igloo.blindpenguincoder.feature.movies.TheaterMovieDetailsViewModel
import com.igloo.blindpenguincoder.feature.movies.movieLibrarySource
import com.igloo.blindpenguincoder.feature.movies.rereadFile
import com.igloo.blindpenguincoder.feature.music.AlbumDetailsViewModel
import com.igloo.blindpenguincoder.feature.music.MusicViewModel
import com.igloo.blindpenguincoder.feature.music.MusicianDetailsViewModel
import com.igloo.blindpenguincoder.feature.music.TrackLikesViewModel
import com.igloo.blindpenguincoder.feature.music.actions
import com.igloo.blindpenguincoder.feature.player.VideoPlayerViewModel
import com.igloo.blindpenguincoder.feature.search.SearchViewModel
import com.igloo.blindpenguincoder.feature.search.actions
import com.igloo.blindpenguincoder.feature.settings.SettingsViewModel
import com.igloo.blindpenguincoder.feature.shared.DetailsState
import com.igloo.blindpenguincoder.feature.shows.EpisodePlayPreparer
import com.igloo.blindpenguincoder.feature.shows.ShowDetailsActions
import com.igloo.blindpenguincoder.feature.shows.ShowDetailsViewModel
import com.igloo.blindpenguincoder.feature.shows.showLibrarySource
import com.igloo.blindpenguincoder.feature.watchrooms.WATCH_TOGETHER_UNAVAILABLE_NOTICE
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomViewModel
import com.igloo.blindpenguincoder.feature.watchrooms.WatchRoomsViewModel
import com.igloo.blindpenguincoder.feature.watchrooms.WatchTogetherViewModel
import com.igloo.blindpenguincoder.feature.watchrooms.actions
import com.igloo.blindpenguincoder.playback.media3.ExoMusicPlayerEngine
import com.igloo.blindpenguincoder.playback.media3.ExoVideoPlayerEngine
import com.igloo.blindpenguincoder.playback.media3.VideoPlaybackServices
import com.igloo.blindpenguincoder.playback.media3.deviceCanDecodeVideoMime
import com.igloo.blindpenguincoder.playback.media3.deviceCanPlayAudioMime
import com.igloo.blindpenguincoder.playback.media3.deviceHlsVideoCodecs
import com.igloo.blindpenguincoder.playback.media3.deviceHlsVideoCodecsUpdates
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun IglooRoot(container: IglooAppContainer) {
    val uiScale by container.uiPreferencesStore.uiScale
        .collectAsStateWithLifecycle(initialValue = UiScale.Standard)

    IglooTheme(uiScale = uiScale) {
        val sessionManager = container.sessionManager
        val authState by sessionManager.state.collectAsStateWithLifecycle()
        val authenticatedSessionOwner = viewModel {
            AuthenticatedSessionViewModelStoreOwner(sessionManager.state)
        }

        // Paired with MainActivity's beginLaunch(); a no-op on recreation, so no PIN re-ask
        // mid-session.
        LaunchedEffect(Unit) {
            sessionManager.restoreOnLaunch()
        }

        // Plain `remember`: SessionManager dies with the process, so a restored Bundle starts at
        // Loading and a saved `booted` would skip the splash over restore(). §11.1.
        var booted by remember { mutableStateOf(false) }
        var holdElapsed by remember { mutableStateOf(false) }
        LaunchedEffect(authState) {
            if (authState !is AppAuthState.Loading) booted = true
        }
        LaunchedEffect(Unit) {
            delay(IglooMotion.SPLASH_HOLD_MS.toLong())
            holdElapsed = true
        }

        val splashShown = splashVisible(booted = booted, holdElapsed = holdElapsed)
        val splashAlpha by animateFloatAsState(
            targetValue = if (splashShown) 1f else 0f,
            animationSpec = iglooTween(IglooMotion.PAGE_MS),
            label = "splashExit",
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                // The screen below takes focus under the opaque splash; swallow only confirm keys
                // so an unseen control isn't activated while arrows still work.
                .onPreviewKeyEvent { splashShown && it.key in CONFIRM_KEYS },
        ) {
            when (val state = authState) {
                AppAuthState.Loading -> Unit

                is AppAuthState.NeedsServer -> {
                    var started by rememberSaveable { mutableStateOf(false) }
                    if (state.firstRun && !started) {
                        WelcomeScreen(onGetStarted = { started = true })
                    } else {
                        val setupViewModel = viewModel(key = "server-setup") {
                            ServerSetupViewModel(container.serverRepository, sessionManager)
                        }
                        LaunchedEffect(setupViewModel, state) {
                            setupViewModel.beginSetup(state.initialOrigin)
                        }
                        ServerSetupScreen(setupViewModel)
                    }
                }

                is AppAuthState.ChooseProfile -> {
                    val pickerViewModel = viewModel(key = "profile-picker") {
                        ProfilePickerViewModel(sessionManager)
                    }
                    // Activity-scoped gate ViewModels keep earlier attempts. Keyed on the
                    // ViewModel, not the state, so a re-published gate's notice is not wiped
                    // unread.
                    LaunchedEffect(pickerViewModel) { pickerViewModel.reset() }
                    ProfilePickerScreen(viewModel = pickerViewModel, state = state)
                }

                is AppAuthState.NeedsPin -> {
                    val pinViewModel = viewModel(key = "pin-entry-${state.profile.userId}") {
                        PinEntryViewModel(container.authRepository, sessionManager)
                    }
                    LaunchedEffect(pinViewModel) { pinViewModel.reset() }
                    PinEntryScreen(viewModel = pinViewModel, state = state)
                }

                is AppAuthState.NeedsLogin -> {
                    val quickConnectViewModel = viewModel(key = "quick-connect") {
                        QuickConnectViewModel(
                            container.authRepository,
                            container.profileRepository,
                            sessionManager,
                        )
                    }
                    val loginViewModel = viewModel(key = "login") {
                        LoginViewModel(container.authRepository, sessionManager)
                    }
                    SignInScreen(
                        quickConnectViewModel = quickConnectViewModel,
                        loginViewModel = loginViewModel,
                        serverOrigin = state.serverAddress.origin,
                        restoreError = state.restoreError,
                        canCancel = state.canCancel,
                        notice = state.notice,
                    )
                }

                is AppAuthState.Authenticated -> {
                    val scope = rememberCoroutineScope()
                    // A ViewModel so the revoke survives this arm's disposal mid-request.
                    val signOutViewModel = viewModel(key = "sign-out") {
                        SignOutViewModel(sessionManager)
                    }
                    val appContext = LocalContext.current.applicationContext
                    val canPlayAudioMime: (String, Int?) -> Boolean = { mimeType, channels ->
                        deviceCanPlayAudioMime(appContext, mimeType, channels)
                    }
                    val episodePreparer = remember(canPlayAudioMime) {
                        EpisodePlayPreparer(
                            container.showRepository,
                            container.serverUrlProvider,
                            canPlayVideoMime = ::deviceCanDecodeVideoMime,
                            canPlayAudioMime = canPlayAudioMime,
                        )
                    }
                    val homeViewModel = sessionViewModel(authenticatedSessionOwner, "home") {
                        HomeViewModel(
                            container.movieRepository,
                            container.showRepository,
                            container.musicRepository,
                            container.serverUrlProvider,
                            episodePreparer,
                        )
                    }
                    // Created before the details view model, which reports committed likes into it.
                    val moviesViewModel = sessionViewModel(authenticatedSessionOwner, "movies") {
                        LibraryViewModel(
                            movieLibrarySource(container.movieRepository),
                            container.serverUrlProvider,
                        )
                    }
                    val showsViewModel = sessionViewModel(authenticatedSessionOwner, "shows") {
                        LibraryViewModel(
                            showLibrarySource(container.showRepository),
                            container.serverUrlProvider,
                        )
                    }
                    val detailsViewModel =
                        sessionViewModel(authenticatedSessionOwner, "movie-details") {
                            MovieDetailsViewModel(
                                container.movieRepository,
                                container.serverUrlProvider,
                                onWatchedStateCommitted = homeViewModel::refreshContinueWatching,
                                onLikeStateCommitted = moviesViewModel::onLikeCommitted,
                                canPlayVideoMime = ::deviceCanDecodeVideoMime,
                                canPlayAudioMime = canPlayAudioMime,
                            )
                        }
                    val showDetailsViewModel =
                        sessionViewModel(authenticatedSessionOwner, "show-details") {
                            ShowDetailsViewModel(
                                container.showRepository,
                                container.serverUrlProvider,
                                episodePreparer,
                                onWatchedStateCommitted = homeViewModel::refreshContinueWatching,
                            )
                        }
                    val videoPlayerViewModel =
                        sessionViewModel(authenticatedSessionOwner, "video-player") {
                            VideoPlayerViewModel(
                                saveProgress =
                                    container.videoPlaybackRepository::updateWatchProgress,
                                onWatchedStateCommitted = {
                                    homeViewModel.refreshContinueWatching()
                                    detailsViewModel.refresh()
                                    showDetailsViewModel.refresh()
                                },
                            )
                        }
                    val theaterDetailsViewModel =
                        sessionViewModel(authenticatedSessionOwner, "theater-movie-details") {
                            TheaterMovieDetailsViewModel(
                                container.movieRepository,
                                container.serverUrlProvider,
                            )
                        }
                    val albumDetailsViewModel =
                        sessionViewModel(authenticatedSessionOwner, "album-details") {
                            AlbumDetailsViewModel(container.musicRepository)
                        }
                    val musicViewModel = sessionViewModel(authenticatedSessionOwner, "music") {
                        MusicViewModel(container.musicRepository)
                    }
                    val musicianDetailsViewModel =
                        sessionViewModel(authenticatedSessionOwner, "musician-details") {
                            MusicianDetailsViewModel(container.musicRepository)
                        }
                    val searchViewModel = sessionViewModel(authenticatedSessionOwner, "search") {
                        SearchViewModel(container.searchRepository, container.serverUrlProvider)
                    }
                    // No refresh on start: the pane re-reads itself whenever it comes on screen.
                    val watchRoomsViewModel =
                        sessionViewModel(authenticatedSessionOwner, "watch-rooms") {
                            WatchRoomsViewModel(
                                container.watchRoomRepository,
                                container.serverUrlProvider,
                            )
                        }
                    val watchRoomViewModel =
                        sessionViewModel(authenticatedSessionOwner, "watch-room") {
                            WatchRoomViewModel(
                                link = container.watchRoomRepository,
                                movies = container.movieRepository,
                                serverUrl = container.serverUrlProvider,
                                selfId = state.user.id,
                                onRoomGone = watchRoomsViewModel::onRoomGone,
                                clock = SystemClock::elapsedRealtime,
                            )
                        }
                    val watchTogetherViewModel =
                        sessionViewModel(authenticatedSessionOwner, "watch-together") {
                            WatchTogetherViewModel(
                                container.watchRoomRepository,
                                container.serverUrlProvider,
                                onNotice = detailsViewModel::showNotice,
                            )
                        }
                    val settingsViewModel = sessionViewModel(authenticatedSessionOwner, "settings") {
                        SettingsViewModel(
                            container.playbackPreferencesStore,
                            deviceHlsVideoCodecsUpdates(appContext),
                        )
                    }
                    val trackLikesViewModel =
                        sessionViewModel(authenticatedSessionOwner, "track-likes") {
                            TrackLikesViewModel(container.musicRepository)
                        }
                    val closeAllDetails: () -> Unit = {
                        detailsViewModel.close()
                        theaterDetailsViewModel.close()
                        showDetailsViewModel.close()
                        albumDetailsViewModel.close()
                        musicianDetailsViewModel.close()
                    }
                    val openDetails: ((Long) -> Unit) -> (Long) -> Unit = { open ->
                        { id ->
                            closeAllDetails()
                            open(id)
                        }
                    }
                    // Device tokens are revoked server-side after long disuse, so a resumed session
                    // is re-checked. The first START is also the first load; the view models have
                    // no init fetch.
                    val refreshOnStart = listOf(
                        homeViewModel::refresh,
                        detailsViewModel::refresh,
                        theaterDetailsViewModel::refresh,
                        showDetailsViewModel::refresh,
                        albumDetailsViewModel::refresh,
                        musicianDetailsViewModel::refresh,
                        trackLikesViewModel::refresh,
                        // Page one only if the grid is empty: a TV woken from standby keeps its
                        // scrolled pages.
                        moviesViewModel::refresh,
                        showsViewModel::refresh,
                        musicViewModel::refresh,
                    )
                    // Bound references are equal for the same receiver, so these keys change only
                    // with a view model.
                    LifecycleStartEffect(*refreshOnStart.toTypedArray()) {
                        scope.launch { sessionManager.revalidateActive() }
                        refreshOnStart.forEach { it() }
                        onStopOrDispose { }
                    }
                    val moviesActions = remember(moviesViewModel) { moviesViewModel.actions() }
                    val showsActions = remember(showsViewModel) { showsViewModel.actions() }
                    val musicActions = remember(musicViewModel, trackLikesViewModel) {
                        musicViewModel.actions(onToggleLike = trackLikesViewModel::toggle)
                    }
                    val searchActions = remember(searchViewModel, trackLikesViewModel) {
                        searchViewModel.actions(onToggleLike = trackLikesViewModel::toggle)
                    }
                    val watchRoomsActions = remember(watchRoomsViewModel) {
                        watchRoomsViewModel.actions()
                    }
                    val watchRoomActions = remember(watchRoomViewModel) { watchRoomViewModel.actions() }
                    val watchTogetherActions = remember(watchTogetherViewModel) { watchTogetherViewModel.actions() }
                    val libraryDetails by detailsViewModel.uiState.collectAsStateWithLifecycle()
                    val theaterDetails by theaterDetailsViewModel.uiState
                        .collectAsStateWithLifecycle()
                    val showDetailsActions = remember(showDetailsViewModel) {
                        ShowDetailsActions(
                            onRetry = showDetailsViewModel::retry,
                            onSelectSeason = showDetailsViewModel::selectSeason,
                            onRetrySeason = showDetailsViewModel::retrySeason,
                            onSetEpisodeWatched = showDetailsViewModel::setEpisodeWatched,
                        )
                    }
                    // Two view models because a library id and a TMDB id are both plain numbers.
                    val theaterOpen = theaterDetails.openMovieId != null
                    IglooApp(
                        user = state.user,
                        serverOrigin = state.serverAddress.origin,
                        signOut = signOutViewModel.uiState.collectAsStateWithLifecycle().value,
                        home = homeViewModel.uiState.collectAsStateWithLifecycle().value,
                        movies = moviesViewModel.uiState.collectAsStateWithLifecycle().value,
                        moviesActions = moviesActions,
                        shows = showsViewModel.uiState.collectAsStateWithLifecycle().value,
                        showsActions = showsActions,
                        music = musicViewModel.uiState.collectAsStateWithLifecycle().value,
                        musicActions = musicActions,
                        search = searchViewModel.uiState.collectAsStateWithLifecycle().value,
                        searchActions = searchActions,
                        watchRooms = watchRoomsViewModel.uiState.collectAsStateWithLifecycle().value,
                        watchRoomsActions = watchRoomsActions,
                        watchRoom = watchRoomViewModel.uiState.collectAsStateWithLifecycle().value,
                        watchRoomActions = watchRoomActions,
                        onRoomSelected = watchRoomViewModel::open,
                        onLeaveRoom = watchRoomViewModel::leave,
                        roomPlayRequests = watchRoomViewModel.playRequests,
                        watchTogether = watchTogetherViewModel.uiState.collectAsStateWithLifecycle().value,
                        watchTogetherActions = watchTogetherActions,
                        onOpenWatchTogether = {
                            val movie = (libraryDetails.details as? DetailsState.Loaded)?.value
                            val presets = movie?.watchRoomPresets
                            if (movie != null && presets != null) {
                                watchTogetherViewModel.open(movie.id, movie.title, presets)
                            } else {
                                libraryDetails.openMovieId?.let {
                                    detailsViewModel.showNotice(it, WATCH_TOGETHER_UNAVAILABLE_NOTICE)
                                }
                            }
                        },
                        createdRooms = watchTogetherViewModel.createdRooms,
                        voiceSearch = container.voiceSearch,
                        settings = settingsViewModel.uiState.collectAsStateWithLifecycle().value,
                        onSetHevcCopy = settingsViewModel::setHevcCopyEnabled,
                        searchPlayRequests = searchViewModel.playRequests,
                        details = if (theaterOpen) theaterDetails else libraryDetails,
                        detailsActions = if (theaterOpen) {
                            MovieDetailsActions.Theater(
                                onRetry = theaterDetailsViewModel::retry,
                            )
                        } else {
                            MovieDetailsActions.Library(
                                onToggleWatched = detailsViewModel::toggleWatched,
                                onToggleLike = detailsViewModel::toggleLike,
                                onSelectPlaybackMode = detailsViewModel::selectPlaybackMode,
                                onSelectAudioTrack = detailsViewModel::selectAudioTrack,
                                onSelectSubtitle = detailsViewModel::selectSubtitle,
                                onRetry = detailsViewModel::retry,
                            )
                        },
                        onRequestPlayback = detailsViewModel::requestPlayback,
                        playRequests = detailsViewModel.playRequests,
                        videoPlayerViewModel = videoPlayerViewModel,
                        videoPlayerEngineFactory = { context, request ->
                            val movies = container.videoPlaybackRepository
                            val rooms = container.watchRoomRepository
                            val roomId = request.watchRoomId
                            val deviceCodecs = deviceHlsVideoCodecs(context)
                            ExoVideoPlayerEngine(
                                context = context,
                                request = request,
                                services = VideoPlaybackServices(
                                    progressiveDataSourceFactory = container.streamDataSourceFactory,
                                    hlsDataSourceFactory = container.hlsStreamDataSourceFactory,
                                    directStreamUrl = { media ->
                                        roomId?.let(rooms::streamUrl) ?: movies.streamUrl(media)
                                    },
                                    hlsSessionApi = roomId?.let { rooms.hlsSession(it, movies) } ?: movies,
                                    canPlayVideoMime = ::deviceCanDecodeVideoMime,
                                    canPlayAudioMime = canPlayAudioMime,
                                    stopScope = container.applicationScope,
                                    hlsVideoCodecs = {
                                        container.playbackPreferencesStore.hlsVideoCodecs(deviceCodecs)
                                    },
                                ),
                            )
                        },
                        musicPlayerEngineFactory = { context, request ->
                            ExoMusicPlayerEngine(
                                context = context,
                                request = request,
                                dataSourceFactory = container.streamDataSourceFactory,
                                artworkDataSourceFactory = container.artworkDataSourceFactory,
                                trackStreamUrl = container.musicRepository::trackStreamUrl,
                                artworkUrl = container.musicRepository::artworkUrl,
                            )
                        },
                        musicQueueFetcher = container.musicRepository,
                        musicPlayRequests = musicViewModel.playRequests,
                        albumDetails = albumDetailsViewModel.uiState.collectAsStateWithLifecycle().value,
                        onRetryAlbumDetails = albumDetailsViewModel::retry,
                        musicianDetails = musicianDetailsViewModel.uiState.collectAsStateWithLifecycle().value,
                        onRetryMusicianDetails = musicianDetailsViewModel::retry,
                        onMusicianSelected = openDetails(musicianDetailsViewModel::open),
                        trackLikes = trackLikesViewModel.uiState.collectAsStateWithLifecycle().value,
                        onToggleTrackLike = trackLikesViewModel::toggle,
                        onRetryRail = homeViewModel::retry,
                        homePlayRequests = homeViewModel.playRequests,
                        onResumeEpisode = homeViewModel::resumeEpisode,
                        onMovieSelected = openDetails(detailsViewModel::open),
                        onTheaterMovieSelected = openDetails(theaterDetailsViewModel::open),
                        onAlbumSelected = openDetails(albumDetailsViewModel::open),
                        showDetails = showDetailsViewModel.uiState.collectAsStateWithLifecycle().value,
                        showDetailsActions = showDetailsActions,
                        onShowSelected = openDetails(showDetailsViewModel::open),
                        showPlayRequests = showDetailsViewModel.playRequests,
                        onPlayShowEpisode = showDetailsViewModel::playEpisode,
                        prepareUpNext = { next -> episodePreparer.prepare(next.id, promptForResume = false) },
                        rereadFile = { it.rereadFile(container.movieRepository, container.showRepository) },
                        onPlayerLandedOnEpisode = showDetailsViewModel::landOnEpisode,
                        onCloseDetails = closeAllDetails,
                        onSwitchProfile = { scope.launch { sessionManager.switchProfile() } },
                        onSignOut = signOutViewModel::request,
                        onSignOutConfirm = signOutViewModel::confirm,
                        onSignOutDismiss = signOutViewModel::dismiss,
                    )
                }
            }

            // An overlay rather than a Crossfade: the screen beneath requests focus on its own
            // schedule.
            if (splashAlpha > 0f) {
                SplashScreen(
                    modifier = Modifier.graphicsLayer { alpha = splashAlpha },
                    announce = splashShown,
                )
            }
        }
    }
}

internal fun splashVisible(booted: Boolean, holdElapsed: Boolean): Boolean =
    !booted || !holdElapsed

// The keys `Modifier.clickable` treats as a press.
internal val CONFIRM_KEYS = setOf(
    Key.DirectionCenter,
    Key.Enter,
    Key.NumPadEnter,
    Key.Spacebar,
    Key.ButtonA,
)

@Composable
private inline fun <reified VM : ViewModel> sessionViewModel(
    owner: ViewModelStoreOwner,
    key: String,
    noinline initializer: CreationExtras.() -> VM,
): VM = viewModel(viewModelStoreOwner = owner, key = key, initializer = initializer)
