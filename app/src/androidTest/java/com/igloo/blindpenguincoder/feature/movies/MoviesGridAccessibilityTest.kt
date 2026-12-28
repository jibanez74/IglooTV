package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.runtime.getValue
import com.igloo.blindpenguincoder.assertAccessibilityBoundsReachTheEnd
import com.igloo.blindpenguincoder.clickActionLabelled
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.feature.shared.AppendState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.igloo.blindpenguincoder.AnimationScaleRule
import com.igloo.blindpenguincoder.TestIglooApp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.feature.library.LibraryFilter
import com.igloo.blindpenguincoder.feature.library.LibraryTab
import com.igloo.blindpenguincoder.feature.library.LibraryUiState
import com.igloo.blindpenguincoder.isPoliteLiveRegion
import com.igloo.blindpenguincoder.letFocusRest
import com.igloo.blindpenguincoder.openDestination
import com.igloo.blindpenguincoder.scrollToEndLikeAScreenReader
import com.igloo.blindpenguincoder.setIglooContent
import com.igloo.blindpenguincoder.testLibraryState
import com.igloo.blindpenguincoder.testMovieGridItems
import com.igloo.blindpenguincoder.tvTestConfig
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// §12
@RunWith(AndroidJUnit4::class)
class MoviesGridAccessibilityTest {

    @get:Rule(order = 0)
    val animationScale = AnimationScaleRule()

    @get:Rule(order = 1)
    val composeRule = createComposeRule(tvTestConfig)

    private var moviesState by mutableStateOf(testLibraryState())
    private var columns = 0

    private fun setContent(initial: LibraryUiState = testLibraryState()) {
        moviesState = initial
        composeRule.setIglooContent {
            columns = IglooTheme.layout.gridColumns
            TestIglooApp(
                movies = moviesState,
                onMovieSelected = {},
            )
        }
        composeRule.waitForIdle()
        composeRule.openDestination(IglooDestination.Movies)
    }

    // `gridColumns` is a theme value, known only once something has composed.
    private fun showOneRow(append: AppendState) {
        moviesState = testLibraryState(
            grid = IglooRailState.Loaded(testMovieGridItems.take(columns)),
            append = append,
        )
        composeRule.letFocusRest()
    }

    @Test
    fun eachCardIsOneStopAnnouncingItsTitleAndYear() {
        setContent()

        val card = composeRule.onNodeWithTag("poster_card_1")
        card.assertContentDescriptionEquals("Movie 1, 1981")
        card.assertHasClickAction()
    }

    /** Counts, never titles, and nothing that changes as pages land. */
    @Test
    fun theCountReportsScaleWithoutReadingTheGridBack() {
        setContent(
            testLibraryState(
                grid = IglooRailState.Loaded(testMovieGridItems.take(10)),
                total = 96,
            ),
        )

        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Showing 96 movies")
    }

    @Test
    fun theCountSaysSoWhileTheLibrarySizeIsUnknown() {
        setContent(testLibraryState(grid = IglooRailState.Loading, total = null))

        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Loading the movie library")
    }

    @Test
    fun thePersistentCountRegionAnnouncesThatMoreMoviesAreComingPolitely() {
        setContent()
        showOneRow(AppendState.Loading)

        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Loading more movies")
            .assert(isPoliteLiveRegion())
    }

    @Test
    fun everyLoadingTailSkeletonIsHiddenFromAccessibility() {
        setContent()
        showOneRow(AppendState.Loading)

        repeat(columns) { index ->
            composeRule.onNodeWithTag("tail_skeleton_$index", useUnmergedTree = true)
                .assert(
                    SemanticsMatcher.keyIsDefined(
                        SemanticsProperties.HideFromAccessibility,
                    ),
                )
        }
    }

    // TalkBack for TV scrolls a page when it finds no stop below, and placeholders hold none.
    @Test
    fun aScreenReaderCannotScrollTheLastLoadedRowAwayWhileItsNextPageIsOut() {
        setContent(testLibraryState(append = AppendState.Loading))
        composeRule.scrollToEndLikeAScreenReader("movies_grid")

        composeRule.onNodeWithTag("poster_card_${testMovieGridItems.size}").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Movies")
            .requestFocus()
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onNode(isFocused()).assert(hasClickAction() and hasAnyAncestor(hasTestTag("movies_grid")))
    }

    @Test
    fun aScreenReaderScrollsOnToAFailedPagesRetry() {
        setContent(testLibraryState(append = AppendState.Error("Something went wrong")))
        composeRule.scrollToEndLikeAScreenReader("movies_grid")

        composeRule.onNodeWithContentDescription("Retry loading more movies").assertIsDisplayed()
    }

    @Test
    fun aFailedPagesRetryStaysInViewWhenItsMessageFillsTheGrid() {
        setContent(testLibraryState(append = AppendState.Error("The server is unreachable. ".repeat(60))))
        composeRule.scrollToEndLikeAScreenReader("movies_grid")

        composeRule.onNodeWithTag("poster_card_${testMovieGridItems.size}").assertIsNotDisplayed()
        composeRule.onNodeWithContentDescription("Retry loading more movies").assertIsDisplayed()
    }

    @Test
    fun idleAndEndTailsRemoveTheLoadingPhrase() {
        setContent()
        showOneRow(AppendState.Idle)
        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Showing 96 movies")

        showOneRow(AppendState.End)
        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Showing $columns of 96 movies")
    }

    @Test
    fun aFailedPageReportsPolitelyRatherThanInterrupting() {
        setContent()
        showOneRow(AppendState.Error("Something went wrong"))

        composeRule.onNodeWithText("Something went wrong").assertIsDisplayed()
        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Showing $columns of 96 movies")
        composeRule.onNodeWithContentDescription("Retry loading more movies").assertHasClickAction()
    }

    @Test
    fun refreshAnnouncesItsPendingStateWithoutLosingItsLabel() {
        setContent(testLibraryState(refreshing = true))

        composeRule.onNodeWithContentDescription("Refresh the movie library")
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "Refreshing",
                ),
            )
    }

    @Test
    fun eachTabAnnouncesItsNameRoleAndSelection() {
        setContent()

        composeRule.onNodeWithTag("movies_tab_all")
            .assertContentDescriptionEquals("All movies")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
            .assertHasClickAction()

        // Never `selected = false`: TalkBack would append "not selected" to every other tab.
        composeRule.onNodeWithTag("movies_tab_genres")
            .assertContentDescriptionEquals("Genres")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
            .assertHasClickAction()

        composeRule.onNodeWithTag("movies_tab_liked")
            .assertContentDescriptionEquals("Liked movies")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
            .assertHasClickAction()
    }

    // §12
    @Test
    fun eachTabNamesTheActionAPressPerforms() {
        setContent()

        composeRule.onNodeWithTag("movies_tab_liked").assert(clickActionLabelled("Show liked movies"))
    }

    @Test
    fun eachGenreChipAnnouncesItsNameCountAndSelection() {
        setContent(
            testLibraryState(
                tab = LibraryTab.Genres,
                genre = LibraryFilter.Genre(id = 7, tag = "Action"),
            ),
        )

        composeRule.onNodeWithTag("movies_genre_7")
            .assertContentDescriptionEquals("Action, 26 movies")
            .assertHasClickAction()
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Selected"),
            )

        composeRule.onNodeWithTag("movies_genre_9")
            .assertContentDescriptionEquals("Drama, 14 movies")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
    }

    // §6.3
    @Test
    fun theLastTabAndGenreLeaveTalkBackNothingToTheirRight() {
        setContent(testLibraryState(tab = LibraryTab.Genres))

        for (tag in listOf("movies_tab_liked", "movies_genre_9")) {
            composeRule.onNodeWithTag(tag).requestFocus().assertAccessibilityBoundsReachTheEnd(composeRule)
        }
    }

    @Test
    fun theGenresTabWithoutGenresAnnouncesThePlaceholder() {
        setContent(testLibraryState(tab = LibraryTab.Genres, genre = null, genres = emptyList()))

        composeRule.onNodeWithContentDescription(NO_GENRES_MESSAGE).assertIsFocused()
        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Genres unavailable")
    }

    @Test
    fun theGenresTabWaitingOnItsListAnnouncesTheWait() {
        setContent(
            testLibraryState(
                tab = LibraryTab.Genres,
                genre = null,
                genres = emptyList(),
                genresLoaded = false,
            ),
        )

        composeRule.onNodeWithContentDescription("Loading genres").assertIsFocused()
        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Loading the genre list")
    }

    @Test
    fun theCountSpeaksTheSelectedGenre() {
        setContent(
            testLibraryState(
                tab = LibraryTab.Genres,
                genre = LibraryFilter.Genre(id = 7, tag = "Action"),
                grid = IglooRailState.Loaded(testMovieGridItems.take(3)),
                total = 26,
            ),
        )

        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Showing 26 Action movies")
    }

    @Test
    fun theCountNamesTheListBeingFetchedWhileASwitchIsOut() {
        setContent(
            testLibraryState(
                tab = LibraryTab.Genres,
                genre = LibraryFilter.Genre(id = 7, tag = "Action"),
                grid = IglooRailState.Loaded(testMovieGridItems.take(3)),
                total = null,
                refreshing = true,
            ),
        )

        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Loading Action movies")
        composeRule.onNodeWithText("—").assertExists()
    }

    // §12
    @Test
    fun aRefreshNoticeReportsPolitely() {
        setContent(testLibraryState(notice = "The server is unreachable."))

        composeRule.onNodeWithText("The server is unreachable.").assert(isPoliteLiveRegion())
    }

    @Test
    fun theSortButtonAnnouncesItsOrderAndItsAction() {
        setContent()

        composeRule.onNodeWithContentDescription("Sort order")
            .assert(
                SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "A to Z"),
            )
            .assertHasClickAction()
    }

    @Test
    fun theCountSpeaksTheActiveFilter() {
        setContent(
            testLibraryState(
                tab = LibraryTab.Liked,
                grid = IglooRailState.Loaded(testMovieGridItems.take(3)),
                total = 3,
                append = AppendState.End,
            ),
        )

        composeRule.onNodeWithTag("movies_count")
            .assertContentDescriptionEquals("Showing 3 of 3 liked movies")
    }

    @Test
    fun anEmptyGenreViewAnnouncesItself() {
        setContent(
            testLibraryState(
                tab = LibraryTab.Genres,
                genre = LibraryFilter.Genre(id = 7, tag = "Action"),
                grid = IglooRailState.Loaded(emptyList()),
            ),
        )

        composeRule.onNodeWithContentDescription("No Action movies in your library.")
            .assertIsFocused()
    }
}
