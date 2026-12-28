package com.igloo.blindpenguincoder.feature.shared

import com.igloo.blindpenguincoder.core.ui.IglooRailState

/**
 * §11.4: Idle and Loading draw the same skeletons, so a prefetch never reflows under a focused
 * cell.
 */
sealed interface AppendState {
    data object Idle : AppendState
    data object Loading : AppendState
    data class Error(val message: String) : AppendState
    data object End : AppendState
}

internal val AppendState.showsPlaceholders: Boolean
    get() = this == AppendState.Idle || this == AppendState.Loading

/** Tabs select on focus, so without this a slide across the strip requests every tab it passes. */
internal const val TAB_SWITCH_DEBOUNCE_MS = 300L

internal const val DUPLICATE_PAGE_BACKOFF_MS = 250L

internal const val FIRST_PAGE = 1L

/** A superseded request's Loading tail must not outlive the request it belonged to. */
internal fun AppendState.resetIfLoading(): AppendState =
    if (this == AppendState.Loading) AppendState.Idle else this

/**
 * `total_pages` is authoritative, but an empty page stops the list regardless: a library
 * shrinking between requests can return nothing for page N while still claiming more exist.
 */
internal fun pageAppendState(page: Long, totalPages: Long, empty: Boolean): AppendState =
    if (page >= totalPages || empty) AppendState.End else AppendState.Idle

data class PagedState<T>(
    val content: IglooRailState<T> = IglooRailState.Loading,
    val append: AppendState = AppendState.Idle,
    val total: Long? = null,
    /** Bumped after every successful append, even when every returned id was already loaded. */
    val appendGeneration: Int = 0,
    /**
     * Bumped on wholesale replacement (scroll to top, re-anchor), never on append. A field, not an
     * event: scrolling to top must survive a recomposition mid-refresh.
     */
    val contentGeneration: Int = 0,
)

internal fun <T> PagedState<T>.loadedItems(): List<T>? = (content as? IglooRailState.Loaded)?.items
