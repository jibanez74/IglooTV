package com.igloo.blindpenguincoder.data.repository

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.data.model.ShuffleTracksData
import com.igloo.blindpenguincoder.data.model.TracksData

/** A seam so the queue refill rules are testable on the JVM without HTTP. */
interface MusicQueueFetcher {
    suspend fun tracks(limit: Long, after: String): ApiResult<TracksData>
    suspend fun shuffleTracks(limit: Long, exclude: List<Long>): ApiResult<ShuffleTracksData>
}
