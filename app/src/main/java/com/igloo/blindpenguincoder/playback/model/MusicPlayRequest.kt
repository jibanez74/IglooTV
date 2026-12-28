package com.igloo.blindpenguincoder.playback.model

import com.igloo.blindpenguincoder.data.api.TracksCursor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MusicPlayRequest(
    val source: MusicQueueSource,
    val startIndex: Int,
    val tracks: List<MusicPlayTrack>,
)

/**
 * [durationSec] bridges the seek bar while ExoPlayer reports `TIME_UNSET` at an item transition.
 */
@Serializable
data class MusicPlayTrack(
    val id: Long,
    val title: String,
    val durationSec: Double,
    val artistName: String? = null,
    val albumTitle: String? = null,
    /** Verbatim absolute URL or null; never proxied. */
    val coverUrl: String? = null,
)

internal fun millisToSeconds(ms: Long): Double = if (ms > 0) ms / 1000.0 else 0.0

@Serializable
sealed interface MusicQueueSource {
    val title: String

    /** The media session id's middle: `music-<sessionKey>-<instance>`. */
    val sessionKey: String

    @Serializable
    @SerialName("album")
    data class Album(val albumId: Long, override val title: String) : MusicQueueSource {
        override val sessionKey: String get() = "album-$albumId"
    }

    @Serializable
    @SerialName("musician")
    data class Musician(val musicianId: Long, override val title: String) : MusicQueueSource {
        override val sessionKey: String get() = "musician-$musicianId"
    }

    @Serializable
    @SerialName("tracks")
    data object TrackList : MusicQueueSource {
        override val title: String get() = "Tracks"
        override val sessionKey: String get() = "tracks"
    }

    @Serializable
    @SerialName("library")
    data class LibraryInOrder(
        /** Where the queue goes on in the library, or null when it holds the rest of it. */
        val next: TracksCursor?,
        val total: Long,
    ) : MusicQueueSource {
        override val title: String get() = "All tracks"
        override val sessionKey: String get() = "library"
    }

    @Serializable
    @SerialName("shuffle")
    data object LibraryShuffle : MusicQueueSource {
        override val title: String get() = "Shuffle"
        override val sessionKey: String get() = "shuffle"
    }
}

val MusicQueueSource.isEndless: Boolean
    get() = this is MusicQueueSource.LibraryInOrder || this is MusicQueueSource.LibraryShuffle

/**
 * An endless source stops refilling here; a longer queue isn't saved across recreation (§11.8.2).
 */
const val MAX_QUEUE_TRACKS = 500
