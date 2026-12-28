package com.igloo.blindpenguincoder.feature.watchrooms

import com.igloo.blindpenguincoder.core.config.ServerAddress
import com.igloo.blindpenguincoder.core.error.ApiResult
import com.igloo.blindpenguincoder.core.network.ServerUrlProvider
import com.igloo.blindpenguincoder.core.network.withServerAddress
import com.igloo.blindpenguincoder.core.ui.IglooRailState
import com.igloo.blindpenguincoder.core.ui.countPhrase
import com.igloo.blindpenguincoder.core.ui.formatCount
import com.igloo.blindpenguincoder.data.model.Movie
import com.igloo.blindpenguincoder.data.model.MovieTechnicalDetailsData
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.UserSummary
import com.igloo.blindpenguincoder.data.model.WatchRoomDetail
import com.igloo.blindpenguincoder.data.model.WatchRoomListItem
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.repository.WatchRoomLink
import com.igloo.blindpenguincoder.feature.auth.toLibraryDisplayMessage
import com.igloo.blindpenguincoder.feature.movies.primaryVideoStream
import com.igloo.blindpenguincoder.feature.movies.roomSettingsLine
import com.igloo.blindpenguincoder.feature.movies.subtitleTrackLabel
import com.igloo.blindpenguincoder.images.TmdbImageSize
import com.igloo.blindpenguincoder.images.serverImageUrl
import com.igloo.blindpenguincoder.images.tmdbImageUrl
import com.igloo.blindpenguincoder.playback.model.PlayableSubtitleTrack
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest

internal const val ROOM_CARD_MEMBER_LIMIT = 4

data class WatchRoomUi(
    val id: Long,
    val title: String,
    val posterUrl: String?,
    val hostLine: String,
    val members: List<RoomMemberUi>,
    val overflowCount: Int,
    val memberLine: String,
    val description: String,
)

data class RoomMemberUi(
    val id: Long,
    val name: String,
    val avatarUrl: String?,
)

internal fun WatchRoomListItem.toWatchRoomUi(server: ServerAddress): WatchRoomUi {
    val shown = members.take(ROOM_CARD_MEMBER_LIMIT)
    val overflow = members.size - shown.size
    val memberLine = countPhrase(members.size.toLong(), "member")
    return WatchRoomUi(
        id = id,
        title = movieTitle,
        // The library's poster size, so a poster the grid has shown costs no request.
        posterUrl = tmdbImageUrl(server.apiBaseUrl, TmdbImageSize.W500, moviePoster),
        hostLine = hostLine(owner, isOwner),
        members = shown.map { it.toRoomMemberUi(server) },
        overflowCount = overflow,
        memberLine = memberLine,
        description = buildString {
            append(movieTitle)
            append(if (isOwner) ", hosted by you" else ", hosted by ${owner.name}")
            append(", $memberLine")
            if (shown.isNotEmpty()) {
                append(": ")
                append(shown.joinToString(", ") { it.name })
                if (overflow > 0) append(" and ${formatCount(overflow.toLong())} more")
            }
        },
    )
}

// §11.10.1
data class WatchRoomPageUi(
    val id: Long,
    val title: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val ownerId: Long,
    val isOwner: Boolean,
    val hostLine: String,
    val settingsLine: String,
    val members: List<RoomMemberUi>,
    val playRequest: VideoPlayRequest,
)

/**
 * A room's page before its wording: the settings can change while the rest stands. Not a data class,
 * so that a read equal to the last one still arrives: the notice of a change waits for it.
 */
internal class WatchRoomSource(
    val room: WatchRoomDetail,
    val movie: Movie?,
    val technical: MovieTechnicalDetailsData,
    val server: ServerAddress,
) {
    fun toPageUi(settings: WatchRoomSettings?): WatchRoomPageUi =
        toWatchRoomPageUi(settings?.let(room::withSettings) ?: room, movie, technical, server)
}

internal fun toWatchRoomPageUi(
    room: WatchRoomDetail,
    movie: Movie?,
    technical: MovieTechnicalDetailsData,
    server: ServerAddress,
): WatchRoomPageUi {
    val posterUrl = tmdbImageUrl(server.apiBaseUrl, TmdbImageSize.W500, room.moviePoster)
    val choices = RoomChoices(technical, room.settings)
    return WatchRoomPageUi(
        id = room.id,
        title = room.movieTitle,
        posterUrl = posterUrl,
        backdropUrl = tmdbImageUrl(server.apiBaseUrl, TmdbImageSize.W1280, movie?.backdropPath?.orNull()),
        ownerId = room.owner.id,
        isOwner = room.isOwner,
        hostLine = hostLine(room.owner, room.isOwner),
        settingsLine = roomSettingsLine(
            choices.mode,
            choices.audioLabel,
            choices.subtitleLabel,
            subtitlesOn = choices.subtitleIndex != null,
        ),
        members = (listOf(room.owner) + room.members.filter { it.id != room.owner.id })
            .map { it.toRoomMemberUi(server) },
        playRequest = VideoPlayRequest(
            media = PlaybackMediaRef.Movie(room.movieId),
            title = room.movieTitle,
            posterUrl = posterUrl,
            mimeType = technical.movie.mimeType,
            // An unknown future mode still plays: the room's stream is HLS unless it is direct.
            mode = choices.mode ?: PlaybackMode.Remux,
            videoCodec = primaryVideoStream(technical.videoStreams)?.codec,
            // The room's audio is baked into its stream, so the player must not judge a track for
            // Remux.
            audioTypeIndex = null,
            subtitleTypeIndex = choices.subtitleIndex,
            subtitleTracks = choices.subtitles.mapIndexed { index, subtitle ->
                PlayableSubtitleTrack(
                    label = subtitleTrackLabel(subtitle, index),
                    isBitmap = subtitle.codec in BITMAP_SUBTITLE_CODECS,
                )
            },
            resumeAtSec = null,
            durationSec = room.movieDurationSec ?: movie?.duration?.orNull(),
            promptForResume = false,
            watchRoomId = room.id,
        ),
    )
}

/** `subtitles.go`: the codecs the server cannot turn into text. */
private val BITMAP_SUBTITLE_CODECS = setOf("hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle", "xsub")

private fun hostLine(owner: UserSummary, isOwner: Boolean): String =
    if (isOwner) "Hosted by ${owner.name} (you)" else "Hosted by ${owner.name}"

internal fun UserSummary.toRoomMemberUi(server: ServerAddress) = RoomMemberUi(
    id = id,
    name = name,
    avatarUrl = serverImageUrl(server.origin, avatar),
)

internal suspend fun WatchRoomLink.invitablePeople(serverUrl: ServerUrlProvider): IglooRailState<RoomMemberUi> =
    when (val result = inviteUsers().withServerAddress(serverUrl)) {
        is ApiResult.Success -> {
            val (users, server) = result.value
            IglooRailState.Loaded(users.map { it.toRoomMemberUi(server) })
        }
        is ApiResult.Failure -> IglooRailState.Error(result.error.toLibraryDisplayMessage())
    }

internal fun orderedSelection(people: IglooRailState<RoomMemberUi>, selected: Set<Long>): List<Long> {
    val listed = (people as? IglooRailState.Loaded)?.items.orEmpty().map { it.id }
    return listed.filter { it in selected } + (selected - listed.toSet())
}
