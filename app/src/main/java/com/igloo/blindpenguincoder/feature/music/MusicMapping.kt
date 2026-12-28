package com.igloo.blindpenguincoder.feature.music

import com.igloo.blindpenguincoder.data.api.TracksCursor
import com.igloo.blindpenguincoder.data.model.SimpleAlbum
import com.igloo.blindpenguincoder.data.model.SimpleMusician
import com.igloo.blindpenguincoder.data.model.TrackListItem
import com.igloo.blindpenguincoder.feature.shared.TrackRowUi
import com.igloo.blindpenguincoder.feature.shared.letterBucket
import com.igloo.blindpenguincoder.feature.shared.spokenLetterHeader
import com.igloo.blindpenguincoder.feature.shared.trackSubtitle
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.MusicQueueSource
import com.igloo.blindpenguincoder.playback.queue.toMusicPlayTrack

data class MusicianCardUi(
    val id: Long,
    val name: String,
    // Verbatim: the scanner stores an absolute URL or nothing; there is no music image proxy.
    val thumbUrl: String?,
    val countsLine: String,
    val spoken: String,
)

data class AlbumCardUi(
    val id: Long,
    val title: String,
    val subtitle: String?,
    val coverUrl: String?,
)

sealed interface TracksEntry {
    data class Letter(val letter: String) : TracksEntry
    data class Track(val track: TrackRowUi) : TracksEntry
}

internal fun SimpleMusician.toCardUi(): MusicianCardUi {
    val albums = countLine(albumCount, "album")
    val tracks = countLine(trackCount, "track")
    val cardName = name.ifBlank { UNKNOWN_ARTIST }
    return MusicianCardUi(
        id = id,
        name = cardName,
        thumbUrl = thumb.orNullIfBlank(),
        countsLine = "$albums · $tracks",
        spoken = "$cardName. $albums, $tracks.",
    )
}

internal fun SimpleAlbum.toCardUi(): AlbumCardUi = AlbumCardUi(
    id = id,
    title = title.ifBlank { UNTITLED_ALBUM },
    subtitle = musician.orNullIfBlank(),
    // Absolute, or with the server's Download images setting a `/api/static` path the image loader
    // resolves against the server origin.
    coverUrl = cover.orNullIfBlank(),
)

// The server orders by bucket then title, so recomputing over the whole list after every append
// keeps the headers monotonic. §11.5.1
internal fun tracksEntries(tracks: List<TrackListItem>): List<TracksEntry> {
    val entries = ArrayList<TracksEntry>(tracks.size + 27)
    var currentLetter: String? = null
    tracks.forEach { track ->
        val letter = letterBucket(track.title)
        val folded = letter != currentLetter
        if (folded) {
            entries += TracksEntry.Letter(letter)
            currentLetter = letter
        }
        entries += TracksEntry.Track(track.toRowUi(prefix = spokenLetterHeader(letter).takeIf { folded }))
    }
    return entries
}

internal fun TrackListItem.toRowUi(prefix: String? = null): TrackRowUi = musicTrackRow(
    id = id,
    title = title,
    subtitle = trackSubtitle(musicianName.orNull(), albumTitle.orNull()),
    durationMs = duration,
    albumId = albumId.orNull(),
    musicianId = musicianId.orNull(),
    spokenPrefix = prefix,
    coverUrl = albumCover.orNullIfBlank(),
)

// Web parity.
internal fun trackListPlayRequest(loaded: List<TrackListItem>, trackId: Long): MusicPlayRequest? {
    val startIndex = loaded.indexOfFirst { it.id == trackId }
    if (startIndex < 0) return null
    return MusicPlayRequest(
        source = MusicQueueSource.TrackList,
        startIndex = startIndex,
        tracks = loaded.map { it.toMusicPlayTrack() },
    )
}

internal fun playAllRequest(loaded: List<TrackListItem>, next: TracksCursor?, total: Long): MusicPlayRequest? {
    if (loaded.isEmpty()) return null
    return MusicPlayRequest(
        source = MusicQueueSource.LibraryInOrder(next, total),
        startIndex = 0,
        tracks = loaded.map { it.toMusicPlayTrack() },
    )
}

internal fun shuffleAllRequest(batch: List<TrackListItem>): MusicPlayRequest? {
    if (batch.isEmpty()) return null
    return MusicPlayRequest(
        source = MusicQueueSource.LibraryShuffle,
        startIndex = 0,
        tracks = batch.map { it.toMusicPlayTrack() }.distinctBy { it.id },
    )
}
