package com.igloo.blindpenguincoder.playback.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Movie and episode id spaces overlap, so the kind travels with the id everywhere. */
@Serializable
sealed interface PlaybackMediaRef {
    val id: Long

    @Serializable
    @SerialName("movie")
    data class Movie(override val id: Long) : PlaybackMediaRef

    @Serializable
    @SerialName("episode")
    data class Episode(override val id: Long) : PlaybackMediaRef
}

val PlaybackMediaRef.noun: String
    get() = when (this) {
        is PlaybackMediaRef.Movie -> "movie"
        is PlaybackMediaRef.Episode -> "episode"
    }
