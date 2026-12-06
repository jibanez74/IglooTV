package com.igloo.blindpenguincoder

import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack
import com.igloo.blindpenguincoder.playback.model.MusicQueueSource
import com.igloo.blindpenguincoder.playback.model.PlayableAudioTrack
import com.igloo.blindpenguincoder.playback.model.PlayableSubtitleTrack
import com.igloo.blindpenguincoder.playback.model.PlaybackChapter
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest

/** The two-hour "Heat" request the video player suites start from. */
internal fun testVideoPlayRequest(
    media: PlaybackMediaRef = PlaybackMediaRef.Movie(7),
    posterUrl: String? = null,
    mode: PlaybackMode = PlaybackMode.Direct,
    videoCodec: String? = null,
    audioTypeIndex: Int? = null,
    subtitleTypeIndex: Int? = null,
    audioTracks: List<PlayableAudioTrack> = emptyList(),
    subtitleTracks: List<PlayableSubtitleTrack> = emptyList(),
    resumeAtSec: Double? = null,
    chapters: List<PlaybackChapter> = emptyList(),
) = VideoPlayRequest(
    media = media,
    title = "Heat",
    posterUrl = posterUrl,
    mimeType = "video/x-matroska",
    mode = mode,
    videoCodec = videoCodec,
    audioTypeIndex = audioTypeIndex,
    subtitleTypeIndex = subtitleTypeIndex,
    audioTracks = audioTracks,
    subtitleTracks = subtitleTracks,
    resumeAtSec = resumeAtSec,
    durationSec = 7200.0,
    chapters = chapters,
)

/** The "Help!" album queue the music player suites start from; [trackCount] keeps a prefix. */
internal fun testAlbumPlayRequest(
    source: MusicQueueSource = MusicQueueSource.Album(albumId = 11, title = "Help!"),
    startIndex: Int = 0,
    trackCount: Int = 3,
    artistName: String? = "The Beatles",
    albumTitle: String? = "Help!",
    coverUrl: String? = null,
) = MusicPlayRequest(
    source = source,
    startIndex = startIndex,
    tracks = listOf(
        MusicPlayTrack(901, "Yesterday", 125.0, artistName, albumTitle, coverUrl),
        MusicPlayTrack(902, "Ticket to Ride", 190.0, artistName, albumTitle, coverUrl),
        MusicPlayTrack(903, "Act Naturally", 110.0, artistName, albumTitle, coverUrl),
    ).take(trackCount),
)
