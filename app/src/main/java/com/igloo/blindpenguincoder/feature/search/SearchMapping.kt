package com.igloo.blindpenguincoder.feature.search

import com.igloo.blindpenguincoder.core.ui.countPhrase
import com.igloo.blindpenguincoder.core.ui.formatCount
import com.igloo.blindpenguincoder.data.model.SearchAllData
import com.igloo.blindpenguincoder.data.model.TrackListItem
import com.igloo.blindpenguincoder.feature.movies.toPosterItem
import com.igloo.blindpenguincoder.feature.music.AlbumCardUi
import com.igloo.blindpenguincoder.feature.music.MusicianCardUi
import com.igloo.blindpenguincoder.feature.music.TracksEntry
import com.igloo.blindpenguincoder.feature.music.toCardUi
import com.igloo.blindpenguincoder.feature.music.toRowUi
import com.igloo.blindpenguincoder.feature.shared.PosterItem
import com.igloo.blindpenguincoder.feature.shared.TrackRowUi
import com.igloo.blindpenguincoder.feature.shows.toPosterItem

// §11.6: a search result is drawn exactly as the same row is drawn in its home pane.

sealed interface SearchSectionUi {
    val kind: SearchKind
    val total: Long
    val shownCount: Int

    data class Movies(val items: List<PosterItem>, override val total: Long) : SearchSectionUi {
        override val kind: SearchKind get() = SearchKind.Movies
        override val shownCount: Int get() = items.size
    }

    data class Shows(val items: List<PosterItem>, override val total: Long) : SearchSectionUi {
        override val kind: SearchKind get() = SearchKind.Shows
        override val shownCount: Int get() = items.size
    }

    data class Albums(val items: List<AlbumCardUi>, override val total: Long) : SearchSectionUi {
        override val kind: SearchKind get() = SearchKind.Albums
        override val shownCount: Int get() = items.size
    }

    data class Musicians(val items: List<MusicianCardUi>, override val total: Long) : SearchSectionUi {
        override val kind: SearchKind get() = SearchKind.Musicians
        override val shownCount: Int get() = items.size
    }

    /** Rows plus the wire tracks they came from, because a row's Play queues the rows shown. */
    data class Tracks(
        val rows: List<TrackRowUi>,
        val tracks: List<TrackListItem>,
        override val total: Long,
    ) : SearchSectionUi {
        override val kind: SearchKind get() = SearchKind.Tracks
        override val shownCount: Int get() = rows.size
    }

    val hasMore: Boolean get() = total > shownCount
}

internal fun SearchAllData.toSections(apiBaseUrl: String): List<SearchSectionUi> = listOf(
    SearchSectionUi.Movies(movies.results.map { it.toPosterItem(apiBaseUrl) }, movies.total),
    SearchSectionUi.Shows(shows.results.map { it.toPosterItem(apiBaseUrl) }, shows.total),
    SearchSectionUi.Albums(albums.results.map { it.toCardUi() }, albums.total),
    SearchSectionUi.Musicians(musicians.results.map { it.toCardUi() }, musicians.total),
    SearchSectionUi.Tracks(
        // TV TalkBack never reaches the heading's plain text, so the first row folds it in.
        rows = tracks.results.mapIndexed { index, track ->
            track.toRowUi(prefix = sectionTitle(SearchKind.Tracks, tracks.total).takeIf { index == 0 })
        },
        tracks = tracks.results,
        total = tracks.total,
    ),
)

internal fun sectionTitle(kind: SearchKind, total: Long): String = "${kind.title} (${formatCount(total)})"

/** No letter headers: the server's order is relevance. */
internal fun TrackListItem.toSearchEntry(): TracksEntry = TracksEntry.Track(toRowUi())

internal fun List<SearchSectionUi>.totalMatches(): Long = sumOf { it.total }

internal fun resultsCountLine(total: Long, query: String): String =
    if (total == 0L) "No results for “$query”" else "${countPhrase(total, "result")} for “$query”"

internal fun spokenResultsSummary(sections: List<SearchSectionUi>, query: String): String {
    val total = sections.totalMatches()
    if (total == 0L) return "No results for $query."
    val breakdown = sections.filter { it.total > 0 }
        .joinToString(", ") { "${formatCount(it.total)} ${it.kind.noun(it.total)}" }
    return "${countPhrase(total, "result")} for $query: $breakdown."
}

internal fun seeAllLabel(kind: SearchKind, total: Long): String =
    "See all ${formatCount(total)} ${kind.noun(total)}"
