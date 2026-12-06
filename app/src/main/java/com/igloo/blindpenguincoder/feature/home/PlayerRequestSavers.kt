package com.igloo.blindpenguincoder.feature.home

import com.igloo.blindpenguincoder.core.ui.jsonSaver
import com.igloo.blindpenguincoder.playback.model.MAX_QUEUE_TRACKS
import com.igloo.blindpenguincoder.playback.model.MusicPlayRequest
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest

// A request that no longer parses restores as no overlay; the screen underneath restores anyway.

internal val VideoPlayRequestSaver = jsonSaver<VideoPlayRequest>()

/**
 * A queue past [MAX_QUEUE_TRACKS] is not saved: a truncated one would desync the saved position.
 */
internal val MusicPlayRequestSaver =
    jsonSaver<MusicPlayRequest> { it.tracks.size <= MAX_QUEUE_TRACKS }

internal val TrailerRequestSaver = jsonSaver<TrailerRequest>()
