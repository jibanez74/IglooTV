package com.igloo.blindpenguincoder.feature.library

import com.igloo.blindpenguincoder.core.ui.countNoun
import com.igloo.blindpenguincoder.feature.shared.TabPresentation

/** Movies and TV Shows share one screen (§11.4); the kind carries everything that differs. */
enum class LibraryKind(
    val heading: String,
    val singular: String,
    val libraryPhrase: String,
    val tagPrefix: String,
    /** The Movies grid keeps the tag Home's rails use. */
    private val cardTagPrefix: String,
) {
    Movies(
        heading = "Movies",
        singular = "movie",
        libraryPhrase = "the movie library",
        tagPrefix = "movies",
        cardTagPrefix = "poster_card",
    ),
    Shows(
        heading = "TV Shows",
        singular = "show",
        libraryPhrase = "the TV show library",
        tagPrefix = "shows",
        cardTagPrefix = "show_card",
    );

    val plural: String get() = singular + "s"

    fun noun(count: Long): String = countNoun(count, singular)

    fun cardTag(id: Long): String = "${cardTagPrefix}_$id"

    val loadingLabel: String get() = "Loading $plural"

    fun emptyMessage(filter: LibraryFilter): String = when (filter) {
        LibraryFilter.All -> "No $plural found in your library."
        LibraryFilter.Liked ->
            "No liked $plural yet. Like a $singular from its details page and it will appear here."
        is LibraryFilter.Genre -> "No ${filter.tag} $plural in your library."
    }

    fun presentation(tab: LibraryTab): TabPresentation = when (tab) {
        LibraryTab.All -> TabPresentation(
            label = "All ${plural.replaceFirstChar { it.uppercase() }}",
            semanticLabel = "All $plural",
            key = "${tagPrefix}_tab_all",
        )
        LibraryTab.Genres -> TabPresentation("Genres", "Genres", "${tagPrefix}_tab_genres")
        LibraryTab.Liked -> TabPresentation("Liked", "Liked $plural", "${tagPrefix}_tab_liked")
    }
}
