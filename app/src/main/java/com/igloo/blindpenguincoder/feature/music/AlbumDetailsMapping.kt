package com.igloo.blindpenguincoder.feature.music

import com.igloo.blindpenguincoder.core.ui.formatReleaseDate
import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.core.ui.joinedLine
import com.igloo.blindpenguincoder.data.model.AlbumDetailsData
import com.igloo.blindpenguincoder.data.model.AlbumTrack
import com.igloo.blindpenguincoder.feature.shared.FactUi
import com.igloo.blindpenguincoder.feature.shared.TrackRowUi
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack
import com.igloo.blindpenguincoder.playback.model.MusicQueueSource
import java.util.Locale
import kotlin.math.roundToInt

// §11.5.1, web parity with `routes/_auth/music/album.$id.tsx`.

data class AlbumDetailsUi(
    val id: Long,
    val title: String,
    val artistName: String?,
    // The scanner stores an absolute Spotify URL or nothing; there is no proxy.
    val coverUrl: String?,
    val releaseDateText: String?,
    val trackCountText: String,
    val totalDurationText: String,
    val genresLine: String?,
    val artists: List<AlbumArtistUi>,
    val discs: List<AlbumDiscUi>,
    val hasMultipleDiscs: Boolean,
    val facts: List<FactUi>,
    // §11.4.1
    val factsDescription: String,
    val heroInfoDescription: String,
)

data class AlbumArtistUi(
    val id: Long?,
    val name: String,
)

data class AlbumDiscUi(
    val disc: Long,
    val tracks: List<TrackRowUi>,
)

internal fun toAlbumDetailsUi(data: AlbumDetailsData): AlbumDetailsUi {
    val album = data.album
    val title = album.title.ifBlank { UNTITLED_ALBUM }
    val artistName = album.musician.orNullIfBlank()
    val releaseDateText = album.releaseDate.orNullIfBlank()?.let(::formatReleaseDate)
        ?: album.year.orNull()?.toString()
    val trackCountText = countLine(data.tracks.size.toLong(), "track")
    val totalDurationText = formatAlbumDuration(data.totalDuration)
    val artists = data.artists.filter { it.name.isNotBlank() }.map { AlbumArtistUi(it.id, it.name) }
    val artistNames = artists.map { it.name }.ifEmpty { listOfNotNull(artistName) }
    val artistNamesLine = joinedLine(artistNames, ", ")
    val discs = discs(data.tracks, trackGenres = data.trackGenres.groupBy({ it.trackId }, { it.tag }))
    val hasMultipleDiscs = discs.size > 1
    val audioQuality = audioQualitySummary(data.tracks)
    val facts = buildList {
        // Web parity: the facts row shows nothing for a bare year.
        album.releaseDate.orNullIfBlank()?.let(::formatReleaseDate)
            ?.let { add(FactUi("Release date", it)) }
        add(FactUi("Total tracks", "${data.tracks.size}"))
        add(FactUi("Total duration", totalDurationText))
        artistNamesLine?.let { add(FactUi("Artist", it)) }
        joinedLine(data.albumGenres, ", ")?.let { add(FactUi("Genres", it)) }
        if (hasMultipleDiscs) add(FactUi("Discs", "${discs.size}"))
        audioQuality?.let { add(FactUi("Audio quality", it)) }
    }
    return AlbumDetailsUi(
        id = album.id,
        title = title,
        artistName = artistName,
        coverUrl = album.cover.orNullIfBlank(),
        releaseDateText = releaseDateText,
        trackCountText = trackCountText,
        totalDurationText = totalDurationText,
        genresLine = joinedLine(data.albumGenres, " · "),
        artists = artists.ifEmpty { listOfNotNull(artistName?.let { AlbumArtistUi(id = null, name = it) }) },
        discs = discs,
        hasMultipleDiscs = hasMultipleDiscs,
        facts = facts,
        factsDescription = factsDescription("Album details", facts),
        heroInfoDescription = heroInfoDescription(
            title = title,
            artistName = artistName,
            artistNames = artistNames,
            trackCountText = trackCountText,
            totalDurationSpoken = formatSpokenTime(data.totalDuration / 1000.0),
            genres = data.albumGenres,
        ),
    )
}

internal fun toMusicPlayRequest(album: AlbumDetailsUi, startIndex: Int = 0): MusicPlayRequest =
    MusicPlayRequest(
        source = MusicQueueSource.Album(albumId = album.id, title = album.title),
        startIndex = startIndex,
        tracks = album.discs.flatMap { disc ->
            disc.tracks.map { track ->
                MusicPlayTrack(
                    id = track.id,
                    title = track.title,
                    durationSec = track.durationSec,
                    artistName = album.artistName,
                    albumTitle = album.title,
                    coverUrl = album.coverUrl,
                )
            }
        },
    )

// A disc of 0 or below is disc 1, the web's `track.disc || 1`.
private fun discs(
    tracks: List<AlbumTrack>,
    trackGenres: Map<Long, List<String>>,
): List<AlbumDiscUi> {
    val byDisc = tracks.groupBy { discNumber(it) }.toSortedMap()
    val hasMultipleDiscs = byDisc.size > 1
    return byDisc.map { (disc, discTracks) ->
        AlbumDiscUi(
            disc = disc,
            tracks = discTracks
                .sortedWith(compareBy({ it.trackIndex }, { it.id }))
                .mapIndexed { indexInDisc, track ->
                    toTrackUi(
                        track = track,
                        genres = trackGenres[track.id].orEmpty(),
                        // The header is never reached by a TV screen reader, so the disc is spoken
                        // in its first row.
                        discSpoken = disc.takeIf { hasMultipleDiscs && indexInDisc == 0 },
                    )
                },
        )
    }
}

private fun discNumber(track: AlbumTrack): Long = if (track.disc > 0) track.disc else 1

private fun toTrackUi(track: AlbumTrack, genres: List<String>, discSpoken: Long?): TrackRowUi =
    musicTrackRow(
        id = track.id,
        title = track.title,
        subtitle = joinedLine(genres, ", "),
        durationMs = track.duration,
        albumId = null,
        musicianId = track.musicianId.orNull(),
        indexText = "${track.trackIndex}",
        spokenPrefix = listOfNotNull(discSpoken?.let { "Disc $it" }, "Track ${track.trackIndex}")
            .joinToString(". "),
    )

internal fun audioQualitySummary(tracks: List<AlbumTrack>): String? {
    // eachCount keeps first-seen order and maxByOrNull keeps the first maximum.
    val dominantCodec = tracks.map { it.codec }.filter { it.isNotBlank() }
        .groupingBy { it }.eachCount()
        .maxByOrNull { it.value }?.key ?: return null
    val maxBitRate = tracks.maxOfOrNull { it.bitRate } ?: 0
    val uniformLayout = tracks.firstOrNull()?.channelLayout
        ?.takeIf { it.isNotBlank() }
        ?.takeIf { layout -> tracks.all { it.channelLayout == layout } }
    return listOfNotNull(
        dominantCodec.uppercase(Locale.US),
        maxBitRate.takeIf { it > 0 }?.let { "${(it / 1000.0).roundToInt()} kbps" },
        uniformLayout,
    ).joinToString(" · ")
}

private fun heroInfoDescription(
    title: String,
    artistName: String?,
    artistNames: List<String>,
    trackCountText: String,
    totalDurationSpoken: String,
    genres: List<String>,
): String {
    val creditedArtists = joinedLine(artistNames, ", ")
        ?.takeUnless {
            artistNames.size == 1 && artistName != null &&
                artistNames.single().equals(artistName, ignoreCase = true)
        }
        ?.let { "Artists: $it" }
    return listOfNotNull(
        title + (artistName?.let { " by $it" } ?: ""),
        creditedArtists,
        trackCountText,
        "Total duration: $totalDurationSpoken",
        joinedLine(genres, ", ")?.let { "Genres: $it" },
    ).joinToString(". ") + "."
}
