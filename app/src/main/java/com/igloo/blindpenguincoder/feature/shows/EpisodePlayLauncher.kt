package com.igloo.blindpenguincoder.feature.shows

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.feature.auth.toFailureNotice
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

// Repeat presses on the same episode coalesce; a press on another episode abandons the earlier
// preparation.
internal class EpisodePlayLauncher(
    private val scope: CoroutineScope,
    private val preparer: EpisodePlayPreparer,
    private val onNotice: (String?) -> Unit,
) {
    private val playRequestChannel = Channel<VideoPlayRequest>(Channel.CONFLATED)

    val playRequests: Flow<VideoPlayRequest> = playRequestChannel.receiveAsFlow()

    private var episodeId: Long? = null
    private var job: Job? = null

    fun launch(episodeId: Long, promptForResume: Boolean) {
        if (this.episodeId == episodeId && job?.isActive == true) return
        job?.cancel()
        this.episodeId = episodeId
        onNotice(null)
        job = scope.launch {
            when (val prepared = preparer.prepare(episodeId, promptForResume)) {
                is ApiResult.Success -> playRequestChannel.trySend(prepared.value)
                is ApiResult.Failure -> onNotice(prepared.error.toFailureNotice("prepare playback"))
            }
        }
    }

    // Also drops an undelivered request, which a recreated host would otherwise pick up.
    fun reset() {
        job?.cancel()
        job = null
        episodeId = null
        playRequestChannel.tryReceive()
        onNotice(null)
    }
}
