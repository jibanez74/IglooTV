package com.igloo.blindpenguincoder.playback.queue

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.data.api.TracksCursor
import com.igloo.blindpenguincoder.data.repository.MusicQueueFetcher
import com.igloo.blindpenguincoder.core.error.AppError
import com.igloo.blindpenguincoder.data.model.ShuffleTracksData
import com.igloo.blindpenguincoder.data.model.TracksData

object InertMusicQueueFetcher : MusicQueueFetcher {
    override suspend fun tracks(limit: Long, cursor: TracksCursor): ApiResult<TracksData> =
        ApiResult.Failure(AppError.Unexpected("inert fetcher"))

    override suspend fun shuffleTracks(limit: Long, exclude: List<Long>): ApiResult<ShuffleTracksData> =
        ApiResult.Failure(AppError.Unexpected("inert fetcher"))
}
