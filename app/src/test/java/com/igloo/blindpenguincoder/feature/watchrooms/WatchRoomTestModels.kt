package com.igloo.blindpenguincoder.feature.watchrooms

import com.igloo.blindpenguincoder.data.model.WatchRoomEventType
import com.igloo.blindpenguincoder.data.model.WatchRoomPlaybackState
import com.igloo.blindpenguincoder.data.model.WatchRoomServerEvent
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.model.WatchRoomStream

/** The room's state as the server sends it on connect, with who is [connected]. */
internal fun snapshot(
    paused: Boolean,
    position: Double,
    connected: List<Long>,
    changedAt: String? = null,
    stream: WatchRoomStream? = null,
    settings: WatchRoomSettings? = null,
) = WatchRoomServerEvent(
    type = WatchRoomEventType.RoomSnapshot,
    playback = WatchRoomPlaybackState(paused, position, changedAt),
    stream = stream,
    connectedUserIds = connected,
    settings = settings,
)
