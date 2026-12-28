package com.igloo.blindpenguincoder.core.navigation

/** [inLibrary]: §11.2. */
enum class IglooDestination(
    val label: String,
    val inLibrary: Boolean = false,
) {
    Search(label = "Search"),
    Home(label = "Home"),
    WatchRooms(label = "Watch Rooms"),
    Movies(label = "Movies", inLibrary = true),
    TvShows(label = "TV Shows", inLibrary = true),
    Music(label = "Music", inLibrary = true),
    Settings(label = "Settings"),
}
