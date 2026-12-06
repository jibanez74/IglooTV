package com.igloo.blindpenguincoder.playback.queue

import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.data.api.MusicApi
import com.igloo.blindpenguincoder.data.repository.MusicQueueFetcher
import com.igloo.blindpenguincoder.playback.model.MAX_QUEUE_TRACKS
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack
import com.igloo.blindpenguincoder.playback.model.MusicQueueSource
import com.igloo.blindpenguincoder.playback.model.isEndless
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class MusicQueueState(
    val request: MusicPlayRequest,
    val exhausted: Boolean = false,
    val notice: String? = null,
)

/**
 * One fetch in flight at a time; cancelling [keepFilled] is the generation guard. Nothing is
 * trimmed
 * from the head (§11.8.2): stable indices keep the reducer and ExoPlayer agreeing.
 */
class MusicQueueController(
    initial: MusicPlayRequest,
    private val fetcher: MusicQueueFetcher,
) {
    private val _state = MutableStateFlow(MusicQueueState(initial))
    val state: StateFlow<MusicQueueState> = _state.asStateFlow()

    private val _appended = MutableSharedFlow<List<MusicPlayTrack>>(extraBufferCapacity = 8)

    /** Hot, so a rebuilt engine is seeded from [state]. */
    val appended: SharedFlow<List<MusicPlayTrack>> = _appended.asSharedFlow()

    suspend fun keepFilled(currentIndex: StateFlow<Int>) {
        currentIndex.collect { index ->
            if (shouldRefill(index)) refillOnce()
        }
    }

    private fun shouldRefill(index: Int): Boolean {
        val current = _state.value
        val tracks = current.request.tracks
        val remaining = tracks.size - index
        return current.request.source.isEndless &&
            !current.exhausted &&
            index >= 0 &&
            remaining < REFILL_WHEN_REMAINING_BELOW &&
            tracks.size + BATCH_SIZE <= MAX_QUEUE_TRACKS
    }

    private suspend fun refillOnce() {
        when (val source = _state.value.request.source) {
            is MusicQueueSource.LibraryInOrder -> refillInOrder(source)
            MusicQueueSource.LibraryShuffle -> refillShuffle()
            else -> Unit
        }
    }

    private suspend fun refillInOrder(source: MusicQueueSource.LibraryInOrder) {
        when (val result = fetcher.tracks(BATCH_SIZE.toLong(), source.nextOffset)) {
            is ApiResult.Success -> {
                val page = result.value
                val fresh = freshTracks(page.tracks.map { it.toMusicPlayTrack() })
                val nextOffset = source.nextOffset + page.tracks.size
                _state.update {
                    it.copy(
                        request = it.request.copy(
                            source = source.copy(nextOffset = nextOffset, total = page.total),
                            tracks = it.request.tracks + fresh,
                        ),
                        exhausted = !page.hasMore || page.tracks.isEmpty() || nextOffset >= page.total,
                        notice = null,
                    )
                }
                if (fresh.isNotEmpty()) _appended.emit(fresh)
            }

            is ApiResult.Failure -> reportFailure()
        }
    }

    private suspend fun refillShuffle() {
        val exclude = _state.value.request.tracks.map { it.id }.takeLast(MusicApi.SHUFFLE_MAX_EXCLUDE)
        when (val result = fetcher.shuffleTracks(BATCH_SIZE.toLong(), exclude)) {
            is ApiResult.Success -> {
                val batch = result.value.tracks
                val fresh = freshTracks(batch.map { it.toMusicPlayTrack() })
                _state.update {
                    it.copy(
                        request = it.request.copy(tracks = it.request.tracks + fresh),
                        // Only an empty response is exhaustion; a batch of known tracks isn't,
                        // and the next track change retries.
                        exhausted = batch.isEmpty(),
                        notice = if (batch.isEmpty()) EXHAUSTED_NOTICE else null,
                    )
                }
                if (fresh.isNotEmpty()) _appended.emit(fresh)
            }

            is ApiResult.Failure -> reportFailure()
        }
    }

    private fun freshTracks(batch: List<MusicPlayTrack>): List<MusicPlayTrack> {
        val known = _state.value.request.tracks.mapTo(HashSet()) { it.id }
        return batch.distinctBy { it.id }.filterNot { it.id in known }
    }

    private fun reportFailure() {
        _state.update { it.copy(notice = FAILURE_NOTICE) }
    }

    companion object {
        const val BATCH_SIZE = 50
        const val REFILL_WHEN_REMAINING_BELOW = 10
        const val FAILURE_NOTICE = "Couldn't load more tracks. The queue will play out."
        const val EXHAUSTED_NOTICE = "That's every track in the library."
    }
}
