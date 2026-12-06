package com.igloo.blindpenguincoder.core.navigation

/** [supportingText] shows only for a destination with no screen yet. [inLibrary]: §11.2. */
enum class IglooDestination(
    val label: String,
    val supportingText: String,
    val inLibrary: Boolean = false,
) {
    Search(
        label = "Search",
        supportingText = "Find movies, shows, albums, musicians and tracks across your library.",
    ),
    Home(
        label = "Home",
        supportingText = "Your media center starts here.",
    ),
    WatchRooms(
        label = "Watch Rooms",
        supportingText = "Rooms you host or were invited to, for watching a movie together.",
    ),
    Movies(
        label = "Movies",
        supportingText = "Browse every movie in your library.",
        inLibrary = true,
    ),
    TvShows(
        label = "TV Shows",
        supportingText = "Browse every show in your library.",
        inLibrary = true,
    ),
    Music(
        label = "Music",
        supportingText = "Musicians, albums and tracks in your library.",
        inLibrary = true,
    ),
    Settings(
        label = "Settings",
        supportingText = "Server, profile, theme, and playback settings will live here.",
    ),
}
