package com.igloo.blindpenguincoder.playback.queue

import com.igloo.blindpenguincoder.data.model.TrackListItem
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack
import com.igloo.blindpenguincoder.playback.model.millisToSeconds
import kotlin.random.Random

fun TrackListItem.toMusicPlayTrack(): MusicPlayTrack = MusicPlayTrack(
    id = id,
    title = title,
    durationSec = millisToSeconds(duration),
    artistName = musicianName.orNullIfBlank(),
    albumTitle = albumTitle.orNullIfBlank(),
    coverUrl = albumCover.orNullIfBlank(),
)

/**
 * Over a copy, never the cached list; duplicate ids dropped so the queue cannot hold one track
 * twice.
 */
fun List<MusicPlayTrack>.shuffledQueue(random: Random = Random.Default): List<MusicPlayTrack> =
    distinctBy { it.id }.shuffled(random)

fun MusicPlayRequest.shuffled(random: Random = Random.Default): MusicPlayRequest =
    copy(tracks = tracks.shuffledQueue(random))
