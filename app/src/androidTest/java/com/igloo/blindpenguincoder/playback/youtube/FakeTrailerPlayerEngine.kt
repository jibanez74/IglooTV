package com.igloo.blindpenguincoder.playback.youtube

import android.view.View
import com.igloo.blindpenguincoder.playback.RecordingFakeEngine

/**
 * The test-side [TrailerPlayerEngine]: records the commands the chrome sends and lets a test
 * emit the events a real embed would, so player suites run without touching youtube.com.
 */
class FakeTrailerPlayerEngine : RecordingFakeEngine<TrailerPlayerEvent>(), TrailerPlayerEngine {

    override fun surface(): View? = null

    override fun play() {
        commands += "play"
    }

    override fun pause() {
        commands += "pause"
    }

    override fun seekTo(seconds: Double) {
        commands += "seek:$seconds"
    }

    override fun onHostPaused() {
        commands += "hostPaused"
    }

    override fun onHostResumed() {
        commands += "hostResumed"
    }
}
