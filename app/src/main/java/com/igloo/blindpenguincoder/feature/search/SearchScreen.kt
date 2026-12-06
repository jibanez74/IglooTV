package com.igloo.blindpenguincoder.feature.search

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooButton
import com.igloo.blindpenguincoder.core.ui.IglooButtonVariant
import com.igloo.blindpenguincoder.core.ui.IglooEmpty
import com.igloo.blindpenguincoder.core.ui.IglooIcons
import com.igloo.blindpenguincoder.core.ui.IglooMediaRail
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.IglooTextField
import com.igloo.blindpenguincoder.core.ui.SectionHeading
import com.igloo.blindpenguincoder.core.ui.announcedSection
import com.igloo.blindpenguincoder.core.ui.clearedSemanticsIf
import com.igloo.blindpenguincoder.core.ui.formatCount
import com.igloo.blindpenguincoder.core.ui.insetHorizontally
import com.igloo.blindpenguincoder.core.ui.rememberAnnouncedSectionColumn
import com.igloo.blindpenguincoder.core.ui.requestFocusAnnounced
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.core.ui.withRequester
import com.igloo.blindpenguincoder.feature.music.AlbumCard
import com.igloo.blindpenguincoder.feature.music.MusicianCard
import com.igloo.blindpenguincoder.feature.music.TrackFocusMemory
import com.igloo.blindpenguincoder.feature.music.TrackLikesUiState
import com.igloo.blindpenguincoder.feature.music.TracksList
import com.igloo.blindpenguincoder.feature.music.TracksListSkeleton
import com.igloo.blindpenguincoder.feature.shared.PagedState
import com.igloo.blindpenguincoder.feature.shared.PaneEmpty
import com.igloo.blindpenguincoder.feature.shared.PaneFirstPageError
import com.igloo.blindpenguincoder.feature.shared.PaneFocusHandoffCoordinator
import com.igloo.blindpenguincoder.feature.shared.PaneFocusOwnership
import com.igloo.blindpenguincoder.feature.shared.PaneGrid
import com.igloo.blindpenguincoder.feature.shared.PaneGridSkeleton
import com.igloo.blindpenguincoder.feature.shared.PaneGridWiring
import com.igloo.blindpenguincoder.feature.shared.PaneHeader
import com.igloo.blindpenguincoder.feature.shared.PaneTabRow
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.feature.shared.PosterItemCard
import com.igloo.blindpenguincoder.feature.shared.RailEntry
import com.igloo.blindpenguincoder.feature.shared.SeeAllCard
import com.igloo.blindpenguincoder.feature.shared.TrackRow
import com.igloo.blindpenguincoder.feature.shared.TrackRowColumn
import com.igloo.blindpenguincoder.feature.shared.TrackRowFocus
import com.igloo.blindpenguincoder.feature.shared.TrackMenuLayer
import com.igloo.blindpenguincoder.feature.shared.TrackRowRequesters
import com.igloo.blindpenguincoder.feature.shared.TrackRowUi
import com.igloo.blindpenguincoder.feature.shared.loadedItems
import com.igloo.blindpenguincoder.feature.shared.paneCardlessAnchor
import com.igloo.blindpenguincoder.feature.shared.paneCountLine
import com.igloo.blindpenguincoder.feature.shared.railEntries
import com.igloo.blindpenguincoder.feature.shared.rememberTrackMenu
import com.igloo.blindpenguincoder.feature.shared.showingCountLine

/** §11.6; the focus contract is the other panes' (§6.3), with the field above the tab strip. */
@Composable
fun SearchScreen(
    state: SearchUiState,
    likes: TrackLikesUiState,
    actions: SearchActions,
    voiceSearch: VoiceSearch,
    contentInset: PaddingValues,
    memory: SearchPaneMemory,
    contentStartRequester: FocusRequester,
    navigationRequester: FocusRequester,
    returnRequester: FocusRequester,
    covered: Boolean,
    onMovieSelected: (Long) -> Unit,
    onShowSelected: (Long) -> Unit,
    onAlbumSelected: (Long) -> Unit,
    onMusicianSelected: (Long) -> Unit,
    spokenAccessibilityEnabled: Boolean,
) {
    val tab = state.tab
    val content = state.toSearchContent()
    val prompt = content is SearchContent.Prompt
    val clearShown = state.query.isNotEmpty()
    val voiceShown = voiceSearch.available
    val fieldRequester = remember { FocusRequester() }
    val voiceRequester = remember { FocusRequester() }
    val clearRequester = remember { FocusRequester() }
    val tabRowRequester = remember { FocusRequester() }
    val firstItemRequester = remember { FocusRequester() }
    val cardlessHandoffRequester = remember { FocusRequester() }
    // Results landing while the user types must leave the keyboard where it is.
    val focusOwnership = remember { PaneFocusOwnership(SEARCH_CHROME_FOCUS_KEYS) }
    val keyboard = LocalSoftwareKeyboardController.current
    // The results node composes in the next frame, so the request waits one frame, and under a
    // screen reader until it can be heard.
    var pendingContentHandoff by remember { mutableStateOf(false) }
    LaunchedEffect(pendingContentHandoff) {
        if (!pendingContentHandoff) return@LaunchedEffect
        withFrameNanos { }
        contentStartRequester.requestFocusAnnounced(screenReader = spokenAccessibilityEnabled)
        pendingContentHandoff = false
    }
    val landOnResults = { pendingContentHandoff = true }
    var likeNoticeIsNewer by remember { mutableStateOf(false) }
    val voiceSession = voiceSearch.rememberSession { event ->
        actions.onVoiceSearch(event)
        if (event is VoiceSearchEvent.Done) {
            // Per attempt, not per notice text: a second identical failure is still the newer line.
            likeNoticeIsNewer = false
            if (event.outcome is VoiceSearchOutcome.Recognized) landOnResults()
        }
    }
    // Not under a cover: Back there is the cover's, and the cover cancels the attempt anyway.
    BackHandler(enabled = state.voiceActive && !covered) { voiceSession.cancel() }
    // Typing, Clear or entering the field closes the microphone first, so nothing it hears
    // afterwards can write over the text or move the keyboard's cursor.
    val cancelVoiceSearch = { if (state.voiceActive) voiceSession.cancel() }
    val trackMenu = rememberTrackMenu(tab)
    // A phrase heard under a cover or the menu would hand focus to results nobody can see.
    val menuOpen = trackMenu.isOpen
    LaunchedEffect(covered, menuOpen) { if (covered || menuOpen) cancelVoiceSearch() }
    LaunchedEffect(likes.notice) { if (likes.notice != null) likeNoticeIsNewer = true }
    LaunchedEffect(state.searched) { memory.onSearched(state.searched) }
    // The count line is a polite live region: keep the last line while loading so a search is
    // spoken once, when it settles.
    val spokenCount = remember { SpokenCountMemory() }
    val countDescription = if (content is SearchContent.Loading) spokenCount.last else spokenCountLine(state, content)
    spokenCount.last = countDescription

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            // §8.3: each surface carries the gutter as content padding so scrolling spans the
            // panel.
            modifier = Modifier
                .fillMaxSize()
                .clearedSemanticsIf(trackMenu.isOpen),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        ) {
            PaneHeader(
                title = "Search",
                countText = countLine(state, content),
                countDescription = countDescription,
                countTag = "search_count",
                // One polite live region: startup, readiness, then the newer of the two notices.
                notice = when {
                    state.voicePhase == VoiceSearchPhase.Starting -> VOICE_STARTING_LINE
                    state.voicePhase == VoiceSearchPhase.Listening -> VOICE_LISTENING_LINE
                    likeNoticeIsNewer -> likes.notice ?: state.voiceNotice
                    else -> state.voiceNotice ?: likes.notice
                },
                contentInset = contentInset,
                noticeTag = "search_notice",
            ) {
                // §11.6: no recogniser on a Fire TV, and a button that can't do what it says fails
                // §12.
                if (voiceShown) {
                    val label = voiceButtonLabel(state.voicePhase)
                    IglooButton(
                        text = label.text,
                        labelVariants = VOICE_BUTTON_TEXTS,
                        onClick = if (state.voiceActive) voiceSession::cancel else voiceSession::start,
                        variant = IglooButtonVariant.Ghost,
                        semanticLabel = label.spoken,
                        modifier = Modifier
                            .testTag("search_voice")
                            .focusRequester(voiceRequester)
                            .onFocusChanged { focusOwnership.onChromeFocusChanged(VOICE_FOCUS_KEY, it.isFocused) }
                            .focusProperties {
                                left = navigationRequester
                                right = if (clearShown) clearRequester else FocusRequester.Cancel
                                up = FocusRequester.Cancel
                                down = fieldRequester
                            },
                    )
                }
                if (clearShown) {
                    IglooButton(
                        text = "Clear",
                        onClick = {
                            // In the callback, not an effect: this button leaves with the text
                            // (§9.3). Focus first, so the field closes the microphone first.
                            fieldRequester.requestFocusSafely()
                            actions.onClear()
                        },
                        variant = IglooButtonVariant.Ghost,
                        semanticLabel = "Clear the search",
                        modifier = Modifier
                            .testTag("search_clear")
                            .focusRequester(clearRequester)
                            .onFocusChanged { focusOwnership.onChromeFocusChanged(CLEAR_FOCUS_KEY, it.isFocused) }
                            .focusProperties {
                                left = if (voiceShown) voiceRequester else navigationRequester
                                right = FocusRequester.Cancel
                                up = FocusRequester.Cancel
                                down = fieldRequester
                            },
                    )
                }
            }

            IglooTextField(
                value = state.query,
                onValueChange = { text ->
                    if (text != state.query) cancelVoiceSearch()
                    actions.onQueryChange(text)
                },
                // Spoken only: the one sentence a screen reader hears for the field.
                label = FIELD_LABEL,
                labelVisible = false,
                placeholder = "Search your library",
                leadingIcon = IglooIcons.Search,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        keyboard?.hide()
                        actions.onSearchNow()
                        if (state.query.isNotBlank()) landOnResults()
                    },
                ),
                focusRequester = fieldRequester,
                upFocusRequester = if (voiceShown) voiceRequester else clearRequester.takeIf { clearShown },
                downFocusRequester = if (prompt) FocusRequester.Cancel else tabRowRequester,
                leftFocusRequester = navigationRequester,
                fieldModifier = Modifier
                    .withRequester(contentStartRequester.takeIf { prompt })
                    .onFocusChanged {
                        if (it.isFocused) cancelVoiceSearch()
                        focusOwnership.onChromeFocusChanged(FIELD_FOCUS_KEY, it.isFocused)
                    }
                    .testTag("search_field"),
                modifier = Modifier.insetHorizontally(contentInset),
            )

            if (prompt) {
                // Decorative: TV TalkBack never reaches plain text; the field's label carries it
                // (§12).
                IglooEmpty(
                    icon = IglooIcons.Search,
                    message = FIELD_LABEL,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(contentInset)
                        .padding(top = IglooTheme.spacing.xl)
                        .testTag("search_hint")
                        .clearAndSetSemantics { },
                )
                return@Column
            }

            PaneTabRow(
                tabs = SearchTab.entries,
                selected = tab,
                presentation = { it.presentation },
                testTag = "search_tabs",
                contentInset = contentInset,
                tabRowRequester = tabRowRequester,
                navigationRequester = navigationRequester,
                upRequester = fieldRequester,
                downRequester = contentStartRequester,
                onSelectTab = actions.onSelectTab,
                onPressTab = actions.onPressTab,
                onFocusChanged = focusOwnership::onChromeFocusChanged,
            )

            val cardlessAnchor = Modifier.paneCardlessAnchor(
                contentStartRequester = contentStartRequester,
                returnRequester = returnRequester,
                cardlessHandoffRequester = cardlessHandoffRequester,
                navigationRequester = navigationRequester,
                upRequester = tabRowRequester,
                focusOwnership = focusOwnership,
            )

            PaneFocusHandoffCoordinator(
                resetKey = tab,
                content = content,
                contentGeneration = state.selected.contentGeneration,
                scrollToTop = { memory.scrollToTop(tab) },
                // All's entry rides the first section's remembered card.
                firstItemRequester = if (tab == SearchTab.All) contentStartRequester else firstItemRequester,
                cardlessHandoffRequester = cardlessHandoffRequester,
                focusOwnership = focusOwnership,
                screenReader = spokenAccessibilityEnabled,
            )

            when (content) {
                SearchContent.Prompt -> Unit

                SearchContent.Loading -> when (tab) {
                    SearchTab.Tracks -> TracksListSkeleton(
                        contentInset = contentInset,
                        anchorModifier = cardlessAnchor,
                    )

                    else -> PaneGridSkeleton(
                        columns = IglooTheme.layout.gridColumns,
                        contentInset = contentInset,
                        // Not the count line's phrase: §12 rules out two nodes speaking one phrase.
                        loadingLabel = "Loading results",
                        anchorModifier = cardlessAnchor,
                        cardAspect = tab.kind?.cardAspect() ?: IglooTheme.layout.posterAspect,
                        artworkRadius = tab.kind?.artworkRadius() ?: IglooTheme.radius.lg,
                    )
                }

                is SearchContent.Error -> PaneFirstPageError(
                    message = content.message,
                    retryLabel = "Retry the search",
                    onRetry = actions.onRetryFirstPage,
                    anchorModifier = cardlessAnchor,
                    contentInset = contentInset,
                )

                SearchContent.Empty -> PaneEmpty(
                    icon = IglooIcons.Search,
                    message = emptyMessage(tab, state.searched),
                    anchorModifier = cardlessAnchor,
                    contentInset = contentInset,
                )

                SearchContent.Populated -> {
                    val grid = PaneGridWiring(
                        contentInset = contentInset,
                        contentStartRequester = contentStartRequester,
                        navigationRequester = navigationRequester,
                        returnRequester = returnRequester,
                        firstItemRequester = firstItemRequester,
                        upRequester = tabRowRequester,
                        focusOwnership = focusOwnership,
                        screenReader = spokenAccessibilityEnabled,
                        onLoadMore = actions.onLoadMore,
                        onRetryAppend = actions.onRetryAppend,
                    )
                    when (tab) {
                        SearchTab.All -> SearchAllResults(
                            sections = state.all.shownSections(),
                            likes = likes,
                            memory = memory,
                            focusOwnership = focusOwnership,
                            contentInset = contentInset,
                            contentStartRequester = contentStartRequester,
                            navigationRequester = navigationRequester,
                            returnRequester = returnRequester,
                            menuReturnRequester = trackMenu.returnRequester,
                            menuOpenFor = trackMenu.openFor,
                            tabRowRequester = tabRowRequester,
                            screenReader = spokenAccessibilityEnabled,
                            onMovieSelected = onMovieSelected,
                            onShowSelected = onShowSelected,
                            onAlbumSelected = onAlbumSelected,
                            onMusicianSelected = onMusicianSelected,
                            onSeeAll = { kind ->
                                // The pressed card disposes next frame and focus would fall to the
                                // nav rail; park it on the strip (selecting nothing) until results
                                // land.
                                tabRowRequester.requestFocusSafely()
                                landOnResults()
                                actions.onPressTab(kind.tab)
                            },
                            onPlayTrack = actions.onPlayTrack,
                            onToggleLike = actions.onToggleLike,
                            onOpenMore = trackMenu::open,
                        )

                        SearchTab.Movies -> SearchPosterGrid(
                            tab = tab,
                            paged = state.movies,
                            memory = memory,
                            wiring = grid,
                            onItemSelected = onMovieSelected,
                        )

                        SearchTab.Shows -> SearchPosterGrid(
                            tab = tab,
                            paged = state.shows,
                            memory = memory,
                            wiring = grid,
                            onItemSelected = onShowSelected,
                        )

                        SearchTab.Albums -> SearchGrid(
                            tab = tab,
                            paged = state.albums,
                            memory = memory,
                            wiring = grid,
                            itemId = { it.id },
                        ) { album, modifier ->
                            AlbumCard(
                                album = album,
                                onClick = { onAlbumSelected(album.id) },
                                width = Dp.Unspecified,
                                modifier = modifier,
                            )
                        }

                        SearchTab.Musicians -> SearchGrid(
                            tab = tab,
                            paged = state.musicians,
                            memory = memory,
                            wiring = grid,
                            itemId = { it.id },
                        ) { musician, modifier ->
                            MusicianCard(
                                musician = musician,
                                onClick = { onMusicianSelected(musician.id) },
                                width = Dp.Unspecified,
                                modifier = modifier,
                            )
                        }

                        SearchTab.Tracks -> TracksList(
                            entries = state.tracks.loadedItems().orEmpty(),
                            likes = likes,
                            paged = state.tracks,
                            refreshing = false,
                            listState = memory.tracksListState,
                            contentInset = contentInset,
                            contentStartRequester = contentStartRequester,
                            navigationRequester = navigationRequester,
                            returnRequester = returnRequester,
                            firstItemRequester = firstItemRequester,
                            menuReturnRequester = trackMenu.returnRequester,
                            menuOpenFor = trackMenu.openFor,
                            upRequester = tabRowRequester,
                            lastFocusedTrack = memory.lastFocusedTrack,
                            onTrackFocused = { memory.lastFocusedTrack = it },
                            focusOwnership = focusOwnership,
                            onLoadMore = actions.onLoadMore,
                            onRetryAppend = actions.onRetryAppend,
                            onPlayTrack = actions.onPlayTrack,
                            onToggleLike = actions.onToggleLike,
                            onOpenMore = trackMenu::open,
                        )
                    }
                }
            }
        }

        TrackMenuLayer(trackMenu, onGoToAlbum = onAlbumSelected, onGoToArtist = onMusicianSelected)
    }
}

@Composable
private fun SearchPosterGrid(
    tab: SearchTab,
    paged: PagedState<PosterItem>,
    memory: SearchPaneMemory,
    wiring: PaneGridWiring,
    onItemSelected: (Long) -> Unit,
) {
    val kind = requireNotNull(tab.kind)
    SearchGrid(tab = tab, paged = paged, memory = memory, wiring = wiring, itemId = { it.id }) { item, modifier ->
        PosterItemCard(
            item = item,
            onClick = { onItemSelected(item.id) },
            width = Dp.Unspecified,
            fallbackIcon = kind.icon,
            modifier = modifier,
        )
    }
}

@Composable
private fun <T> SearchGrid(
    tab: SearchTab,
    paged: PagedState<T>,
    memory: SearchPaneMemory,
    wiring: PaneGridWiring,
    itemId: (T) -> Long,
    card: @Composable (item: T, modifier: Modifier) -> Unit,
) {
    val kind = requireNotNull(tab.kind)
    PaneGrid(
        items = paged.loadedItems().orEmpty(),
        itemId = itemId,
        testTag = "search_${kind.key}_grid",
        cardTag = { cardTag(kind, itemId(it)) },
        paged = paged,
        refreshing = false,
        columns = IglooTheme.layout.gridColumns,
        gridState = memory.gridState(tab),
        screenReader = wiring.screenReader,
        contentInset = wiring.contentInset,
        contentStartRequester = wiring.contentStartRequester,
        navigationRequester = wiring.navigationRequester,
        returnRequester = wiring.returnRequester,
        firstItemRequester = wiring.firstItemRequester,
        upRequester = wiring.upRequester,
        lastFocusedId = memory.lastFocusedIds[tab],
        onItemFocused = { memory.lastFocusedIds[tab] = it },
        focusOwnership = wiring.focusOwnership,
        onLoadMore = wiring.onLoadMore,
        onRetryAppend = wiring.onRetryAppend,
        retryLabel = "Retry loading more ${kind.noun(2)}",
        cardAspect = kind.cardAspect(),
        artworkRadius = kind.artworkRadius(),
        card = card,
    )
}

@Composable
private fun SearchAllResults(
    sections: List<SearchSectionUi>,
    likes: TrackLikesUiState,
    memory: SearchPaneMemory,
    focusOwnership: PaneFocusOwnership,
    contentInset: PaddingValues,
    contentStartRequester: FocusRequester,
    navigationRequester: FocusRequester,
    returnRequester: FocusRequester,
    menuReturnRequester: FocusRequester,
    menuOpenFor: Long?,
    tabRowRequester: FocusRequester,
    screenReader: Boolean,
    onMovieSelected: (Long) -> Unit,
    onShowSelected: (Long) -> Unit,
    onAlbumSelected: (Long) -> Unit,
    onMusicianSelected: (Long) -> Unit,
    onSeeAll: (SearchKind) -> Unit,
    onPlayTrack: (Long) -> Unit,
    onToggleLike: (Long) -> Unit,
    onOpenMore: (TrackRowUi, Rect) -> Unit,
) {
    val order = sections.map { it.kind }
    val firstKind = order.first()
    // The return requester must attach to exactly one node.
    val returnKind = memory.lastFocusedSection?.takeIf { it in order } ?: firstKind
    val sectionColumn = rememberAnnouncedSectionColumn(
        scrollState = memory.allScrollState,
        screenReader = screenReader,
        order = order,
        requesterFor = { column, key ->
            if (key == firstKind) contentStartRequester else column.section(key).entry
        },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(sectionColumn.modifier)
            .verticalScroll(memory.allScrollState)
            .padding(top = IglooTheme.spacing.sm, bottom = IglooTheme.layout.safeAreaVertical),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
    ) {
        sections.forEachIndexed { index, section ->
            val kind = section.kind
            val tools = sectionColumn.section(kind)
            val isFirst = index == 0
            val isLast = index == sections.lastIndex
            val entryRequester = if (isFirst) contentStartRequester else tools.entry
            val returnHere = returnRequester.takeIf { kind == returnKind }
            // A key per section, so a new search replacing the view under a focused card is a
            // hand-off the coordinator makes, not focus dropped on the floor.
            val sectionKey = "search_section_${kind.key}"
            val sectionModifier = Modifier
                .announcedSection(tools)
                .onFocusChanged { focusOwnership.onChromeFocusChanged(sectionKey, it.hasFocus) }
                .testTag(sectionKey)
            val railUp = tabRowRequester.takeIf { isFirst }
            val railDown = FocusRequester.Cancel.takeIf { isLast }
            val rail = SearchRailWiring(
                section = section,
                contentInset = contentInset,
                entryRequester = entryRequester,
                navigationRequester = navigationRequester,
                returnRequester = returnHere,
                upRequester = railUp,
                downRequester = railDown,
                memory = memory,
                screenReader = screenReader,
                onSeeAll = onSeeAll,
                modifier = sectionModifier,
            )
            when (section) {
                is SearchSectionUi.Movies -> SearchRail(rail, section.items, { it.id }) { movie, itemModifier, aspect ->
                    PosterItemCard(
                        item = movie,
                        onClick = { onMovieSelected(movie.id) },
                        aspect = aspect,
                        modifier = itemModifier.testTag(cardTag(kind, movie.id)),
                    )
                }

                is SearchSectionUi.Shows -> SearchRail(rail, section.items, { it.id }) { show, itemModifier, aspect ->
                    PosterItemCard(
                        item = show,
                        onClick = { onShowSelected(show.id) },
                        aspect = aspect,
                        fallbackIcon = IglooIcons.TvShows,
                        modifier = itemModifier.testTag(cardTag(kind, show.id)),
                    )
                }

                is SearchSectionUi.Albums -> SearchRail(rail, section.items, { it.id }) { album, itemModifier, aspect ->
                    AlbumCard(
                        album = album,
                        onClick = { onAlbumSelected(album.id) },
                        aspect = aspect,
                        modifier = itemModifier.testTag(cardTag(kind, album.id)),
                    )
                }

                is SearchSectionUi.Musicians -> SearchRail(rail, section.items, { it.id }) { musician, itemModifier, _ ->
                    MusicianCard(
                        musician = musician,
                        onClick = { onMusicianSelected(musician.id) },
                        modifier = itemModifier.testTag(cardTag(kind, musician.id)),
                    )
                }

                is SearchSectionUi.Tracks -> SearchTracksSection(
                    section = section,
                    likes = likes,
                    memory = memory,
                    contentInset = contentInset,
                    entryRequester = entryRequester,
                    navigationRequester = navigationRequester,
                    returnRequester = returnHere,
                    menuReturnRequester = menuReturnRequester,
                    menuOpenFor = menuOpenFor,
                    upRequester = railUp,
                    pinDown = isLast,
                    onSeeAll = { onSeeAll(SearchKind.Tracks) },
                    onPlayTrack = onPlayTrack,
                    onToggleLike = onToggleLike,
                    onOpenMore = onOpenMore,
                    modifier = sectionModifier,
                )
            }
        }
    }
}

private class SearchRailWiring(
    val section: SearchSectionUi,
    val contentInset: PaddingValues,
    val entryRequester: FocusRequester,
    val navigationRequester: FocusRequester,
    val returnRequester: FocusRequester?,
    val upRequester: FocusRequester?,
    val downRequester: FocusRequester?,
    val memory: SearchPaneMemory,
    val screenReader: Boolean,
    val onSeeAll: (SearchKind) -> Unit,
    val modifier: Modifier,
)

/** §11.3.2: the section title is spoken once on entry. */
@Composable
private fun <T> SearchRail(
    wiring: SearchRailWiring,
    items: List<T>,
    itemKey: (T) -> Long,
    card: @Composable (item: T, itemModifier: Modifier, cardAspect: Float) -> Unit,
) {
    val section = wiring.section
    val kind = section.kind
    val memory = wiring.memory
    val entries = remember(items, section.hasMore) {
        railEntries(items, itemKey, seeAll = section.hasMore)
    }
    IglooMediaRail(
        title = sectionTitle(kind, section.total),
        state = IglooRailState.Loaded(entries),
        itemKey = { entry -> entry.key },
        entryRequester = wiring.entryRequester,
        leftFocusRequester = wiring.navigationRequester,
        lastFocusedKey = memory.lastFocusedRailKeys[kind],
        onItemFocused = { key ->
            memory.lastFocusedRailKeys[kind] = key
            memory.lastFocusedSection = kind
        },
        modifier = wiring.modifier,
        upFocusRequester = wiring.upRequester,
        downFocusRequester = wiring.downRequester,
        contentInset = wiring.contentInset,
        returnRequester = wiring.returnRequester,
        announceSectionTitle = true,
        screenReader = wiring.screenReader,
        cardAspect = kind.cardAspect(),
    ) { entry, itemModifier, cardAspect ->
        when (entry) {
            is RailEntry.Item -> card(entry.item, itemModifier, cardAspect)
            RailEntry.SeeAll -> SeeAllCard(
                subtitle = "${formatCount(section.total)} ${kind.noun(section.total)}",
                label = seeAllLabel(kind, section.total),
                icon = kind.icon,
                aspect = cardAspect,
                onClick = { wiring.onSeeAll(kind) },
                modifier = itemModifier.testTag("search_see_all_${kind.key}"),
                artworkRadius = kind.artworkRadius(),
                centerText = kind == SearchKind.Musicians,
            )
        }
    }
}

/** The heading is folded into the first row's sentence at mapping time. */
@Composable
private fun SearchTracksSection(
    section: SearchSectionUi.Tracks,
    likes: TrackLikesUiState,
    memory: SearchPaneMemory,
    contentInset: PaddingValues,
    entryRequester: FocusRequester,
    navigationRequester: FocusRequester,
    returnRequester: FocusRequester?,
    menuReturnRequester: FocusRequester,
    menuOpenFor: Long?,
    upRequester: FocusRequester?,
    pinDown: Boolean,
    onSeeAll: () -> Unit,
    onPlayTrack: (Long) -> Unit,
    onToggleLike: (Long) -> Unit,
    onOpenMore: (TrackRowUi, Rect) -> Unit,
    modifier: Modifier,
) {
    val rows = section.rows
    val requesters = remember(rows) { rows.map { TrackRowRequesters() } }
    val seeAllRequester = remember { FocusRequester() }
    val trackIds = remember(rows) { rows.map { it.id } }
    val remembered = memory.lastFocusedAllTrack
    val entryId = remembered?.id?.takeIf { it in trackIds } ?: trackIds.first()
    val entryColumn = remembered?.column?.takeIf { remembered.id == entryId } ?: TrackRowColumn.Play
    val lastIndex = rows.lastIndex
    val floor = when {
        section.hasMore -> seeAllRequester
        pinDown -> FocusRequester.Cancel
        else -> null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentInset),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        SectionHeading(sectionTitle(SearchKind.Tracks, section.total))
        rows.forEachIndexed { index, track ->
            val isEntry = track.id == entryId
            // Every requester the riders name is a key: the return requester comes and goes with
            // the section focus last rested in, and a stale capture would attach it to no node.
            val focus = remember(
                requesters, index, isEntry, entryColumn, menuOpenFor, upRequester, floor,
                entryRequester, returnRequester, navigationRequester, menuReturnRequester,
            ) {
                TrackRowFocus(
                    requesters = requesters[index],
                    up = { column -> requesters.getOrNull(index - 1)?.get(column) ?: upRequester },
                    down = { column -> requesters.getOrNull(index + 1)?.get(column) ?: floor },
                    left = navigationRequester,
                    riders = { column ->
                        listOfNotNull(
                            entryRequester.takeIf { isEntry && column == TrackRowColumn.Play },
                            returnRequester?.takeIf { isEntry && column == entryColumn },
                            menuReturnRequester.takeIf { menuOpenFor == track.id && column == TrackRowColumn.More },
                        )
                    },
                )
            }
            TrackRow(
                track = track,
                liked = likes.isLiked(track.id),
                likePending = track.id in likes.pendingIds,
                focus = focus,
                onPlay = { onPlayTrack(track.id) },
                onToggleLike = { onToggleLike(track.id) },
                onOpenMore = { bounds -> onOpenMore(track, bounds) },
                onColumnFocused = { column ->
                    memory.lastFocusedAllTrack = TrackFocusMemory(track.id, column)
                    memory.lastFocusedSection = SearchKind.Tracks
                },
            )
        }
        if (section.hasMore) {
            IglooButton(
                text = seeAllLabel(SearchKind.Tracks, section.total),
                onClick = onSeeAll,
                variant = IglooButtonVariant.Ghost,
                modifier = Modifier
                    .testTag("search_see_all_tracks")
                    .focusRequester(seeAllRequester)
                    .focusProperties {
                        left = navigationRequester
                        right = FocusRequester.Cancel
                        up = requesters[lastIndex].play
                        if (pinDown) down = FocusRequester.Cancel
                    },
            )
        }
    }
}

/** The home panes' own tags, so a result card is addressed exactly as it is there. */
private fun cardTag(kind: SearchKind, id: Long): String = when (kind) {
    SearchKind.Movies -> "poster_card_$id"
    SearchKind.Shows -> "show_card_$id"
    SearchKind.Albums -> "album_card_$id"
    SearchKind.Musicians -> "musician_card_$id"
    SearchKind.Tracks -> "track_$id"
}

@Composable
private fun SearchKind.cardAspect(): Float = when (this) {
    SearchKind.Movies, SearchKind.Shows -> IglooTheme.layout.posterAspect
    else -> IglooTheme.layout.albumAspect
}

@Composable
private fun SearchKind.artworkRadius(): Dp = when (this) {
    SearchKind.Musicians -> IglooTheme.radius.pill
    else -> IglooTheme.radius.lg
}

private fun emptyMessage(tab: SearchTab, query: String): String {
    val kind = tab.kind ?: return "No results for “$query”. Try different words."
    return "No ${kind.noun(2)} match “$query”. Try different words."
}

private class SpokenCountMemory {
    var last: String = PROMPT_COUNT_LINE
}

private fun countLine(state: SearchUiState, content: SearchContent): String {
    val kind = state.tab.kind
    return when (content) {
        SearchContent.Prompt -> PROMPT_COUNT_LINE
        SearchContent.Loading -> "Searching…"
        is SearchContent.Error -> "—"
        SearchContent.Empty, SearchContent.Populated ->
            if (kind == null) {
                resultsCountLine(state.all.shownSections().totalMatches(), state.searched)
            } else {
                paneCountLine(state.selected.total, kind::noun)
            }
    }
}

private fun spokenCountLine(state: SearchUiState, content: SearchContent): String {
    val kind = state.tab.kind
    return when (content) {
        SearchContent.Prompt, SearchContent.Loading -> PROMPT_COUNT_LINE
        is SearchContent.Error -> "Search for ${state.searched} failed"
        // Not the empty box's sentence: it is the focus anchor, and §12 rules out two nodes
        // speaking one phrase.
        SearchContent.Empty -> if (kind == null) "0 results for ${state.searched}" else "0 ${kind.noun(0)}"
        SearchContent.Populated -> when {
            kind == null -> spokenResultsSummary(state.all.shownSections(), state.searched)
            else -> {
                val total = state.selected.total ?: 0L
                val loaded = state.selected.loadedItems()?.size ?: 0
                showingCountLine(loaded, total, kind.noun(total), kind.noun(2), state.selected.append)
            }
        }
    }
}

private const val PROMPT_COUNT_LINE = "Find anything in your library"
private const val FIELD_LABEL = "Search movies, TV shows, albums, musicians and tracks"
private const val FIELD_FOCUS_KEY = "search_field"
private const val VOICE_FOCUS_KEY = "search_voice"
internal const val VOICE_STARTING_LINE = "Starting voice search…"
internal const val VOICE_LISTENING_LINE = "Listening… say a title, album, musician or track."
private const val CLEAR_FOCUS_KEY = "search_clear"

private class VoiceButtonLabel(val text: String, val spoken: String)

private fun voiceButtonLabel(phase: VoiceSearchPhase): VoiceButtonLabel = when (phase) {
    VoiceSearchPhase.Idle -> VoiceButtonLabel("Voice search", "Search by voice")
    VoiceSearchPhase.Starting -> VoiceButtonLabel("Starting…", "Cancel voice search")
    VoiceSearchPhase.Listening -> VoiceButtonLabel("Listening…", "Stop listening")
}

private val VOICE_BUTTON_TEXTS: List<String> = VoiceSearchPhase.entries.map { voiceButtonLabel(it).text }

private val SEARCH_CHROME_FOCUS_KEYS: Set<String> =
    SearchTab.entries.mapTo(mutableSetOf()) { it.presentation.key } + FIELD_FOCUS_KEY + VOICE_FOCUS_KEY + CLEAR_FOCUS_KEY
