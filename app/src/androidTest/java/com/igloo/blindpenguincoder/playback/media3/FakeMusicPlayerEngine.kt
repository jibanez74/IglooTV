package com.igloo.blindpenguincoder.playback.media3

import com.igloo.blindpenguincoder.playback.RecordingFakeEngine
import com.igloo.blindpenguincoder.playback.model.MusicPlayTrack
import com.igloo.blindpenguincoder.playback.model.MusicPlayerEvent

class FakeMusicPlayerEngine(
    /** Empty means unknown, which the reducer treats as "keep what you have". */
    private val trackDurationsSec: List<Double> = emptyList(),
) : RecordingFakeEngine<MusicPlayerEvent>(), MusicPlayerEngine {

    override fun startPlayback(
        startTrackIndex: Int,
        startPositionSec: Double,
        initialPlayWhenReady: Boolean,
    ) {
        if (released) return
        commands += "start:$startTrackIndex:$startPositionSec:$initialPlayWhenReady"
        emit(MusicPlayerEvent.PlayWhenReadyChanged(initialPlayWhenReady))
        // Setting a playlist is an item transition, so the real engine reports the start index.
        emit(
            MusicPlayerEvent.TrackChanged(
                index = startTrackIndex,
                durationSec = trackDurationsSec.getOrNull(startTrackIndex) ?: 0.0,
            ),
        )
    }

    override fun appendTracks(tracks: List<MusicPlayTrack>) {
        if (released) return
        commands += "append:" + tracks.joinToString(",") { it.id.toString() }
    }

    override fun play() {
        if (released || !hostActive) return
        commands += "play"
        emit(MusicPlayerEvent.PlayWhenReadyChanged(true))
    }

    override fun pause() {
        if (released) return
        commands += "pause"
        emit(MusicPlayerEvent.PlayWhenReadyChanged(false))
    }

    override fun seekTo(seconds: Double) {
        if (released) return
        commands += "seek:$seconds"
    }

    override fun skipToNext() {
        if (released) return
        commands += "next"
    }

    override fun skipToPrevious() {
        if (released) return
        commands += "previous"
    }

    override fun onHostPaused() {
        if (released) return
        hostActive = false
        commands += "hostPaused"
        emit(MusicPlayerEvent.PlayWhenReadyChanged(false))
    }

    override fun onHostResumed() {
        if (released) return
        hostActive = true
        commands += "hostResumed"
    }
}
