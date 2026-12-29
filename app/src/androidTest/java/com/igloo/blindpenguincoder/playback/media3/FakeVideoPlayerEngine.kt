package com.igloo.blindpenguincoder.playback.media3

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.igloo.blindpenguincoder.playback.RecordingFakeEngine
import com.igloo.blindpenguincoder.playback.model.RoomPlayback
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

    class RoomFollowed(val room: RoomPlayback, val positionSec: Double, val paused: Boolean)

    /** What the room played last: at the start, or as followed since. */
    var room: RoomPlayback? = null
        private set
    override var sourceSettingsVersion = 0L
        private set
    val roomFollows = mutableListOf<RoomFollowed>()
    val seeksAwaitingRoom = mutableListOf<Double>()

    override fun startPlayback(
        startPositionSec: Double?,
        initialPlayWhenReady: Boolean,
        rewindOnResume: Boolean,
        room: RoomPlayback?,
    ) {
        if (released) return
        this.room = room
        sourceSettingsVersion = room?.settingsVersion ?: 0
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

    override fun followRoom(room: RoomPlayback, positionSec: Double, paused: Boolean) {
        // As the real engine: one that has failed takes nothing more.
        if (released || events.replayCache.any { it is VideoPlayerEvent.Error }) return
        val last = this.room
        this.room = room
        currentSubtitleTypeIndex = room.subtitleTypeIndex
        if (room != last) roomFollows += RoomFollowed(room, positionSec, paused)
        if (room.mode != last?.mode || room.stream != last.stream) sourceSettingsVersion = room.settingsVersion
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
