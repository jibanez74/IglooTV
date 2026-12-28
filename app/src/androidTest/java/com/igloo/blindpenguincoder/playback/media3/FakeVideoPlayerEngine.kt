package com.igloo.blindpenguincoder.playback.media3

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.WatchRoomStream
import com.igloo.blindpenguincoder.playback.RecordingFakeEngine
import com.igloo.blindpenguincoder.playback.model.VideoPlayerEvent

class FakeVideoPlayerEngine : RecordingFakeEngine<VideoPlayerEvent>(), VideoPlayerEngine {

    override var currentAudioTypeIndex: Int? = null
        private set
    override var currentSubtitleTypeIndex: Int? = null
        private set

    val audioTypeIndices = mutableMapOf<String, Int>()
    val subtitleTypeIndices = mutableMapOf<String, Int>()
    var surfaceCreateCount = 0
        private set

    @Composable
    override fun VideoSurface(modifier: Modifier) {
        AndroidView(
            factory = { context ->
                surfaceCreateCount++
                View(context)
            },
            modifier = modifier,
        )
    }

    /** Whether each [startPlayback] was a genuine resume point; kept off [commands]. */
    val startRewinds = mutableListOf<Boolean>()
    val startRoomStreams = mutableListOf<WatchRoomStream?>()
    val roomStreams = mutableListOf<Pair<WatchRoomStream?, Double>>()
    val roomModes = mutableListOf<PlaybackMode>()
    val seeksAwaitingRoom = mutableListOf<Double>()

    override fun startPlayback(
        startPositionSec: Double?,
        initialPlayWhenReady: Boolean,
        rewindOnResume: Boolean,
        roomStream: WatchRoomStream?,
    ) {
        if (released) return
        startRoomStreams += roomStream
        startRewinds += rewindOnResume
        commands += "start:$startPositionSec:$initialPlayWhenReady"
        emit(VideoPlayerEvent.PlayWhenReadyChanged(initialPlayWhenReady))
    }

    override fun play() {
        if (released || !hostActive) return
        commands += "play"
        emit(VideoPlayerEvent.PlayWhenReadyChanged(true))
    }

    override fun pause() {
        if (released) return
        commands += "pause"
        emit(VideoPlayerEvent.PlayWhenReadyChanged(false))
    }

    override fun seekTo(seconds: Double, awaitsRoom: Boolean) {
        if (released) return
        commands += "seek:$seconds"
        if (awaitsRoom) seeksAwaitingRoom += seconds
    }

    override fun followRoomStream(mode: PlaybackMode, stream: WatchRoomStream?, positionSec: Double): Boolean {
        if (released) return false
        val restarts = stream != (roomStreams.lastOrNull()?.first ?: startRoomStreams.lastOrNull())
        roomModes += mode
        roomStreams += stream to positionSec
        return restarts
    }

    override fun selectAudioTrack(optionId: String) {
        if (released) return
        audioTypeIndices[optionId]?.let { currentAudioTypeIndex = it }
        commands += "audio:$optionId"
    }

    override fun selectSubtitleTrack(optionId: String?) {
        if (released) return
        // As the real engine: null is an explicit "off"; an unresolvable id keeps the choice.
        if (optionId == null) {
            currentSubtitleTypeIndex = null
        } else {
            subtitleTypeIndices[optionId]?.let { currentSubtitleTypeIndex = it }
        }
        commands += "subtitle:$optionId"
    }

    override fun selectRoomSubtitle(typeIndex: Int?, isBitmap: Boolean) {
        if (released || typeIndex == currentSubtitleTypeIndex) return
        currentSubtitleTypeIndex = typeIndex
        commands += "roomSubtitle:$typeIndex"
    }

    fun setCurrentTrackSelection(audioTypeIndex: Int?, subtitleTypeIndex: Int?) {
        currentAudioTypeIndex = audioTypeIndex
        currentSubtitleTypeIndex = subtitleTypeIndex
    }

    override fun selectPlaybackMode(optionId: String) {
        if (released) return
        commands += "quality:$optionId"
    }

    override fun onHostPaused() {
        if (released) return
        hostActive = false
        commands += "hostPaused"
        emit(VideoPlayerEvent.PlayWhenReadyChanged(false))
    }

    override fun onHostResumed() {
        if (released) return
        hostActive = true
        commands += "hostResumed"
    }
}
