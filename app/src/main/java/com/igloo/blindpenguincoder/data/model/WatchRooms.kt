package com.igloo.blindpenguincoder.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Newest first, never paged. */
@Serializable
data class WatchRoomsData(
    val rooms: List<WatchRoomListItem>,
)

@Serializable
data class WatchRoomListItem(
    val id: Long,
    @SerialName("movie_title") val movieTitle: String,
    // A TMDB path or the server's `/api/static/...` copy; resolve with tmdbImageUrl().
    @SerialName("movie_poster") val moviePoster: String?,
    val owner: UserSummary,
    val members: List<UserSummary>,
    @SerialName("is_owner") val isOwner: Boolean,
)

@Serializable
data class WatchRoomData(
    val room: WatchRoomDetail,
)

@Serializable
data class WatchRoomDetail(
    val id: Long,
    @SerialName("movie_id") val movieId: Long,
    @SerialName("movie_title") val movieTitle: String,
    @SerialName("movie_poster") val moviePoster: String?,
    val owner: UserSummary,
    val members: List<UserSummary>,
    /** A `PlaybackMode` wire id; read it with `playbackModeOf`. */
    @SerialName("playback_mode") val playbackMode: String,
    @SerialName("is_owner") val isOwner: Boolean,
    /** Zero-based position in the movie's audio list. */
    @SerialName("audio_track") val audioTrack: Long,
    /** Zero-based position in the movie's subtitle list, or null for none. */
    @SerialName("subtitle_track") val subtitleTrack: Long?,
    /** [WatchRoomSettings.version] of the three above. */
    @SerialName("settings_version") val settingsVersion: Long = 0,
    /** The room's limit on a position. Null when the server does not know it or is older. */
    @SerialName("movie_duration_sec") val movieDurationSec: Double? = null,
    /** Null for a direct room, and from an older server. */
    val stream: WatchRoomStream? = null,
)

/**
 * The part of the film the room's shared HLS session covers. The server alone chooses it; a client
 * plays the one the room names.
 */
@Serializable
data class WatchRoomStream(
    /** A newer window has the larger number. */
    val window: Long,
    /** Where it was asked to start; copied video starts at the keyframe at or before this. */
    @SerialName("start_sec") val startSec: Int,
)

/**
 * Tracks are list positions, not stream ids; a null [subtitleTrack] is omitted
 * (`explicitNulls = false`), which the server reads as no subtitles.
 */
@Serializable
data class CreateWatchRoomRequest(
    @SerialName("movie_id") val movieId: Long,
    val mode: String,
    @SerialName("audio_track") val audioTrack: Long,
    @SerialName("subtitle_track") val subtitleTrack: Long?,
    @SerialName("invited_user_ids") val invitedUserIds: List<Long>,
)

/** The server drops the owner's own id and duplicates. */
@Serializable
data class UpdateWatchRoomMembersRequest(
    @SerialName("invited_user_ids") val invitedUserIds: List<Long>,
)

/**
 * The server replaces all three, so an omitted (null) [subtitleTrack] turns subtitles off. The ids
 * say which tracks the owner saw there: 409 when another file has replaced them.
 */
@Serializable
data class UpdateWatchRoomSettingsRequest(
    val mode: String,
    @SerialName("audio_track") val audioTrack: Long,
    @SerialName("subtitle_track") val subtitleTrack: Long?,
    @SerialName("audio_stream_id") val audioStreamId: Long? = null,
    @SerialName("subtitle_id") val subtitleId: Long? = null,
)

/** What the room fixes for everyone, with [WatchRoomDetail]'s meanings. */
@Serializable
data class WatchRoomSettings(
    @SerialName("playback_mode") val playbackMode: String,
    @SerialName("audio_track") val audioTrack: Long,
    @SerialName("subtitle_track") val subtitleTrack: Long?,
    /**
     * The larger is the newer. A repair of a room whose file was replaced raises it and can leave
     * the rest as it was. 0 from an older server, which cannot change settings.
     */
    val version: Long = 0,
)

@Serializable
data class CreateWatchRoomData(
    @SerialName("room_id") val roomId: Long,
)

@Serializable
data class InviteUsersData(
    val users: List<UserSummary>,
)

@Serializable
data class UserSummary(
    val id: Long,
    val name: String,
    // Same shapes as AuthUser.avatar; resolve with serverImageUrl().
    val avatar: String?,
)

/** Go's `omitempty` leaves out the fields a [type] doesn't carry. */
@Serializable
data class WatchRoomServerEvent(
    val type: WatchRoomEventType,
    val playback: WatchRoomPlaybackState? = null,
    val stream: WatchRoomStream? = null,
    val member: UserSummary? = null,
    val members: List<UserSummary>? = null,
    @SerialName("connected_user_ids") val connectedUserIds: List<Long>? = null,
    val settings: WatchRoomSettings? = null,
)

@Serializable
enum class WatchRoomEventType {
    @SerialName("room_snapshot") RoomSnapshot,

    /** Includes the sender's own, without saying whose it was. */
    @SerialName("playback_changed") PlaybackChanged,

    /** The window moved without a command, for example because its FFmpeg failed. */
    @SerialName("stream_changed") StreamChanged,

    @SerialName("member_joined") MemberJoined,

    @SerialName("member_left") MemberLeft,

    @SerialName("members_changed") MembersChanged,

    @SerialName("settings_changed") SettingsChanged,

    /** The socket closes next. */
    @SerialName("room_deleted") RoomDeleted,

    /** The socket closes next. */
    @SerialName("room_access_revoked") RoomAccessRevoked,

    /** The TV never sends a JSON `ping`: OkHttp's own pings keep the socket alive. */
    @SerialName("pong") Pong,
}

/**
 * The position moves on in real time from arrival; `updated_at` is not read, so the two devices'
 * clocks never have to agree.
 */
@Serializable
data class WatchRoomPlaybackState(
    val paused: Boolean,
    @SerialName("position_sec") val positionSec: Double,
    /**
     * When somebody last played, paused or sought; absent until then in a room the server has just
     * started or forgotten. Servers before Igloo #474 never send it.
     */
    @SerialName("changed_at") val changedAt: String? = null,
)

/** Every member may send one; the last to arrive wins. */
@Serializable
data class WatchRoomClientEvent(
    val type: WatchRoomCommandType,
    @SerialName("position_sec") val positionSec: Double,
)

@Serializable
enum class WatchRoomCommandType {
    @SerialName("play") Play,
    @SerialName("pause") Pause,
    @SerialName("seek") Seek,
}
