package com.igloo.blindpenguincoder.data.repository

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.error.map
import com.igloo.blindpenguincoder.data.api.MusicApi
import com.igloo.blindpenguincoder.data.api.TracksCursor
import com.igloo.blindpenguincoder.data.model.AlbumDetailsData
import com.igloo.blindpenguincoder.data.model.AlbumsData
import com.igloo.blindpenguincoder.data.model.LatestAlbumsData
import com.igloo.blindpenguincoder.data.model.LikedTrackIdsData
import com.igloo.blindpenguincoder.data.model.MusicStats
import com.igloo.blindpenguincoder.data.model.MusicianDetailsData
import com.igloo.blindpenguincoder.data.model.MusiciansData
import com.igloo.blindpenguincoder.data.model.ShuffleTracksData
import com.igloo.blindpenguincoder.data.model.SimpleAlbum
import com.igloo.blindpenguincoder.data.model.LikedData
import com.igloo.blindpenguincoder.data.model.TracksData

class MusicRepository(
    private val api: MusicApi,
) : MusicQueueFetcher {
    suspend fun latestAlbums(): ApiResult<List<SimpleAlbum>> =
        envelopeData<LatestAlbumsData>("latest albums") { api.latestAlbums() }.map { it.albums }

    suspend fun albums(page: Long, perPage: Long): ApiResult<AlbumsData> =
        envelopeData("albums") { api.albums(page, perPage) }

    suspend fun albumDetails(id: Long): ApiResult<AlbumDetailsData> =
        envelopeData("album details") { api.albumDetails(id) }

    suspend fun musicians(page: Long, perPage: Long): ApiResult<MusiciansData> =
        envelopeData("musicians") { api.musicians(page, perPage) }

    suspend fun musicianDetails(id: Long): ApiResult<MusicianDetailsData> =
        envelopeData("musician details") { api.musicianDetails(id) }

    override suspend fun tracks(limit: Long, cursor: TracksCursor): ApiResult<TracksData> =
        envelopeData("tracks") { api.tracks(limit, cursor) }

    override suspend fun shuffleTracks(limit: Long, exclude: List<Long>): ApiResult<ShuffleTracksData> =
        envelopeData("shuffle tracks") { api.shuffleTracks(limit, exclude) }

    suspend fun likedTrackIds(): ApiResult<Set<Long>> =
        envelopeData<LikedTrackIdsData>("liked track ids") { api.likedTrackIds() }
            .map { it.likedTrackIds.toSet() }

    suspend fun toggleTrackLike(id: Long): ApiResult<LikedData> =
        envelopeData("track like toggle") { api.toggleTrackLike(id) }

    suspend fun musicStats(): ApiResult<MusicStats> =
        envelopeData("music stats") { api.musicStats() }

    fun trackStreamUrl(id: Long): String = api.trackStreamUrl(id)

    fun artworkUrl(stored: String?): String? = api.artworkUrl(stored)
}
