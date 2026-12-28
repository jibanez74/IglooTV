package com.igloo.blindpenguincoder.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class SimpleAlbum(
    val id: Long,
    val title: String,
    val cover: SqlNullString,
    val musician: SqlNullString,
)

/** [duration] is in **milliseconds**. The album and musician columns are LEFT JOINs. */
@Serializable
data class TrackListItem(
    val id: Long,
    val title: String,
    val duration: Long,
    @SerialName("album_id") val albumId: SqlNullInt64,
    @SerialName("album_title") val albumTitle: SqlNullString,
    @SerialName("album_cover") val albumCover: SqlNullString,
    @SerialName("musician_id") val musicianId: SqlNullInt64,
    @SerialName("musician_name") val musicianName: SqlNullString,
)

@Serializable
data class SimpleMusician(
    val id: Long,
    val name: String,
    val thumb: SqlNullString,
    @SerialName("album_count") val albumCount: Long,
    @SerialName("track_count") val trackCount: Long,
)

@Serializable
data class MusicStats(
    @SerialName("total_albums") val totalAlbums: Long,
    @SerialName("total_tracks") val totalTracks: Long,
    @SerialName("total_musicians") val totalMusicians: Long,
)

@Serializable
data class LatestAlbumsData(
    val albums: List<SimpleAlbum>,
)

@Serializable
data class AlbumsData(
    val albums: List<SimpleAlbum>,
    val total: Long,
    @SerialName("total_pages") val totalPages: Long,
)

@Serializable
data class Album(
    val id: Long,
    val title: String,
    val musician: SqlNullString,
    @SerialName("release_date") val releaseDate: SqlNullString,
    val year: SqlNullInt64,
    val cover: SqlNullString,
)

/** [duration] is in **milliseconds**. */
@Serializable
data class AlbumTrack(
    val id: Long,
    val title: String,
    @SerialName("track_index") val trackIndex: Long,
    val duration: Long,
    val disc: Long,
    val codec: String,
    @SerialName("bit_rate") val bitRate: Long,
    @SerialName("channel_layout") val channelLayout: String,
    @SerialName("musician_id") val musicianId: SqlNullInt64,
)

@Serializable
data class AlbumArtist(
    val id: Long,
    val name: String,
)

@Serializable
data class TrackGenre(
    @SerialName("track_id") val trackId: Long,
    val tag: String,
)

/** [totalDuration] is in milliseconds. */
@Serializable
data class AlbumDetailsData(
    val album: Album,
    val tracks: List<AlbumTrack>,
    val artists: List<AlbumArtist>,
    @SerialName("track_genres") val trackGenres: List<TrackGenre>,
    @SerialName("album_genres") val albumGenres: List<String>,
    @SerialName("total_duration") val totalDuration: Long,
)

@Serializable
data class MusiciansData(
    val musicians: List<SimpleMusician>,
    val total: Long,
    @SerialName("total_pages") val totalPages: Long,
)

@Serializable
data class Musician(
    val id: Long,
    val name: String,
    val summary: SqlNullString,
    val thumb: SqlNullString,
)

@Serializable
data class MusicianAlbum(
    val id: Long,
    val title: String,
    val cover: SqlNullString,
    val year: SqlNullInt64,
)

/** [duration] is in **milliseconds**. */
@Serializable
data class MusicianTrack(
    val id: Long,
    val title: String,
    val duration: Long,
    @SerialName("album_id") val albumId: SqlNullInt64,
    @SerialName("album_title") val albumTitle: SqlNullString,
)

/** [totalDuration] is in milliseconds. */
@Serializable
data class MusicianDetailsData(
    val musician: Musician,
    val albums: List<MusicianAlbum>,
    val tracks: List<MusicianTrack>,
    val genres: List<String>,
    @SerialName("total_duration") val totalDuration: Long,
)

/** [nextCursor] is present exactly while more tracks follow. */
@Serializable
data class TracksData(
    val tracks: List<TrackListItem>,
    val total: Long,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class ShuffleTracksData(
    val tracks: List<TrackListItem>,
)

@Serializable
data class LikedTrackIdsData(
    @SerialName("liked_track_ids") val likedTrackIds: List<Long>,
)
