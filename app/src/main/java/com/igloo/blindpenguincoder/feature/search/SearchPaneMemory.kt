package com.igloo.blindpenguincoder.feature.search

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateMap
import com.igloo.blindpenguincoder.core.ui.enumKeyedSaver
import com.igloo.blindpenguincoder.feature.music.TrackFocusMemory

/**
 * §6.3. Held by the host: the pane's `when` arm has no `SaveableStateHolder`, so it would forget
 * all of this on a destination switch.
 */
@Stable
class SearchPaneMemory(
    val allScrollState: ScrollState,
    private val gridStates: Map<SearchTab, LazyGridState>,
    val tracksListState: LazyListState,
    val lastFocusedIds: SnapshotStateMap<SearchTab, Long>,
    val lastFocusedRailKeys: SnapshotStateMap<SearchKind, Long>,
    private val lastFocusedSectionState: MutableState<SearchKind?>,
    private val lastFocusedTrackState: MutableState<TrackFocusMemory?>,
    private val lastFocusedAllTrackState: MutableState<TrackFocusMemory?>,
    private val searchedForState: MutableState<String>,
) {
    var lastFocusedSection: SearchKind? by lastFocusedSectionState

    var lastFocusedTrack: TrackFocusMemory? by lastFocusedTrackState

    var lastFocusedAllTrack: TrackFocusMemory? by lastFocusedAllTrackState

    fun gridState(tab: SearchTab): LazyGridState = gridStates.getValue(tab)

    /**
     * A new [searched] forgets everything and scrolls to top here, not in the focus coordinator,
     * which never sees a replacement that landed while the pane was off screen.
     */
    suspend fun onSearched(searched: String) {
        if (searched == searchedForState.value) return
        searchedForState.value = searched
        lastFocusedIds.clear()
        lastFocusedRailKeys.clear()
        lastFocusedSection = null
        lastFocusedTrack = null
        lastFocusedAllTrack = null
        // Requested, not scrolled: only the selected tab's list is composed, and a lazy scroll
        // with no layout attached would wait for one that may never come.
        gridStates.values.forEach { it.requestScrollToItem(0) }
        tracksListState.requestScrollToItem(0)
        allScrollState.scrollTo(0)
    }

    suspend fun scrollToTop(tab: SearchTab) {
        when (tab) {
            SearchTab.All -> allScrollState.scrollTo(0)
            SearchTab.Tracks -> tracksListState.scrollToItem(0)
            else -> gridState(tab).scrollToItem(0)
        }
    }
}

@Composable
internal fun rememberSearchPaneMemory(): SearchPaneMemory {
    val allScrollState = rememberScrollState()
    val gridStates = GRID_TABS.associateWith { rememberLazyGridState() }
    val tracksListState = rememberLazyListState()
    val lastFocusedIds = rememberSaveable(saver = enumKeyedSaver(SearchTab.entries)) { mutableStateMapOf() }
    val lastFocusedRailKeys = rememberSaveable(saver = enumKeyedSaver(SearchKind.entries)) { mutableStateMapOf() }
    val lastFocusedSection = rememberSaveable { mutableStateOf<SearchKind?>(null) }
    val lastFocusedTrack = rememberSaveable(stateSaver = TrackFocusMemory.Saver) {
        mutableStateOf<TrackFocusMemory?>(null)
    }
    val lastFocusedAllTrack = rememberSaveable(stateSaver = TrackFocusMemory.Saver) {
        mutableStateOf<TrackFocusMemory?>(null)
    }
    val searchedFor = rememberSaveable { mutableStateOf("") }
    return remember {
        SearchPaneMemory(
            allScrollState = allScrollState,
            gridStates = gridStates,
            tracksListState = tracksListState,
            lastFocusedIds = lastFocusedIds,
            lastFocusedRailKeys = lastFocusedRailKeys,
            lastFocusedSectionState = lastFocusedSection,
            lastFocusedTrackState = lastFocusedTrack,
            lastFocusedAllTrackState = lastFocusedAllTrack,
            searchedForState = searchedFor,
        )
    }
}

private val GRID_TABS = listOf(SearchTab.Movies, SearchTab.Shows, SearchTab.Albums, SearchTab.Musicians)
