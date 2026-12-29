package com.igloo.blindpenguincoder.playback.model

// Spelled once so a failure reads the same whichever layer (preflight, retry budget, player) saw
// it.

const val PLAYBACK_UNAUTHORIZED_MESSAGE =
    "Your session has expired. Sign in again to keep watching."

const val PLAYBACK_SESSION_LOST_MESSAGE =
    "The playback session was lost and could not be recreated."

const val PLAYBACK_SERVER_BUSY_MESSAGE =
    "The server is busy converting other streams. Try again shortly."

const val PLAYBACK_SERVER_UNREACHABLE_MESSAGE =
    "The server could not be reached. Check the connection and try again."

/** A solo HLS manifest's 409: not the file that this `playback_session` began with. */
const val PLAYBACK_FILE_CHANGED_MESSAGE =
    "This video's file was changed on the server, so playback stopped. " +
        "Start it again to watch the new version."

/** A rescan replaced a room's movie file and moved the tracks the room plays. */
internal const val WATCH_ROOM_TRACKS_CHANGED_STATUS = 409

const val WATCH_ROOM_TRACKS_CHANGED_MESSAGE =
    "This room's movie file was replaced. The host has to save the room's playback settings again."

fun playbackServerRefusedMessage(httpStatus: Int): String =
    "The server refused the stream (HTTP $httpStatus)."

const val HLS_WAITING_FOR_CAPACITY_MESSAGE = "Waiting for the server to free up…"

const val HLS_RECONNECTING_MESSAGE = "Reconnecting to the stream…"

const val HLS_AUDIO_CONVERSION_UNAVAILABLE_MESSAGE =
    "Audio conversion unavailable — using standard audio."

const val SUBTITLES_UNAVAILABLE_MESSAGE = "Subtitles unavailable for this track."
