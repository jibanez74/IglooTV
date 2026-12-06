@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.igloo.blindpenguincoder.playback.hls.HLS_CAPACITY_RETRY_MAX_ATTEMPTS
import com.igloo.blindpenguincoder.playback.hls.hlsLoadRetryDelayMs
import com.igloo.blindpenguincoder.playback.hls.isVideoHlsRequestPath
import com.igloo.blindpenguincoder.playback.hls.retryAfterSecondsFrom

/**
 * The server's 503 means "not encoded yet / no capacity", not broken: retry patiently, honoring
 * `Retry-After`.
 */
internal class HlsLoadErrorPolicy : DefaultLoadErrorHandlingPolicy() {

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val http = httpErrorCause(loadErrorInfo.exception)
        val defaultDelayMs = super.getRetryDelayMsFor(loadErrorInfo)
        val requestPath = http?.requestPath
        val videoHlsResponseCode = http?.responseCode?.takeIf {
            isVideoHlsRequestPath(requestPath)
        }
        val delayMs = hlsLoadRetryDelayMs(
            responseCode = videoHlsResponseCode,
            requestPath = requestPath,
            retryAfterSec = retryAfterSecondsFrom(http?.headerFields),
            errorCount = loadErrorInfo.errorCount,
            defaultRetryCount = super.getMinimumLoadableRetryCount(loadErrorInfo.mediaLoadData.dataType),
            defaultRetryDelayMs = defaultDelayMs.takeUnless { it == C.TIME_UNSET },
        )
        return delayMs ?: C.TIME_UNSET
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        maxOf(super.getMinimumLoadableRetryCount(dataType), HLS_CAPACITY_RETRY_MAX_ATTEMPTS)
}
