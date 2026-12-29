package com.igloo.blindpenguincoder.feature.watchrooms

import androidx.compose.runtime.Composable
import com.igloo.blindpenguincoder.core.ui.IglooPendingRow
import com.igloo.blindpenguincoder.data.model.MovieTechnicalDetailsData
import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.UpdateWatchRoomSettingsRequest
import com.igloo.blindpenguincoder.data.model.WatchRoomDetail
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.model.playbackModeOf
import com.igloo.blindpenguincoder.feature.movies.PlaybackSelection
import com.igloo.blindpenguincoder.feature.movies.PlaybackSettingsDialog
import com.igloo.blindpenguincoder.feature.movies.PlaybackSettingsUi
import com.igloo.blindpenguincoder.feature.movies.SubtitleChoice
import com.igloo.blindpenguincoder.feature.movies.audioTrackLabel
import com.igloo.blindpenguincoder.feature.movies.roomPlaybackSettings
import com.igloo.blindpenguincoder.feature.movies.subtitleTrackLabel
import com.igloo.blindpenguincoder.feature.movies.watchRoomPresets
import com.igloo.blindpenguincoder.playback.model.VideoPlayRequest
import com.igloo.blindpenguincoder.playback.model.playbackModeLabel

data class EditRoomSettingsUi(
    val settings: PlaybackSettingsUi,
    val saving: Boolean = false,
)

internal val WatchRoomDetail.settings: WatchRoomSettings
    get() = WatchRoomSettings(playbackMode, audioTrack, subtitleTrack, settingsVersion)

internal fun WatchRoomDetail.withSettings(settings: WatchRoomSettings) = copy(
    playbackMode = settings.playbackMode,
    audioTrack = settings.audioTrack,
    subtitleTrack = settings.subtitleTrack,
    settingsVersion = settings.version,
)

internal fun VideoPlayRequest.withSettings(settings: WatchRoomSettings) = copy(
    mode = playbackModeOf(settings.playbackMode) ?: PlaybackMode.Remux,
    subtitleTypeIndex = settings.subtitleTrack?.toInt(),
)

/** A room's [settings] on its movie's tracks, which they count in stream_index order (§11.10.1). */
internal class RoomChoices(technical: MovieTechnicalDetailsData, private val settings: WatchRoomSettings) {
    val subtitles = technical.subtitles.sortedBy { it.streamIndex }
    private val audioIndex = settings.audioTrack.toInt()
    private val audio = technical.audioStreams.sortedBy { it.streamIndex }.getOrNull(audioIndex)

    /** Null for a newer server's mode. */
    val mode: PlaybackMode? = playbackModeOf(settings.playbackMode)

    /** The server's number stands, also while [subtitles] are those of a file that was replaced. */
    val subtitleIndex: Int? = settings.subtitleTrack?.toInt()
    private val subtitle = subtitleIndex?.let(subtitles::getOrNull)
    val audioLabel: String? = audio?.let { audioTrackLabel(it, audioIndex) }
    val subtitleLabel: String? = subtitleIndex?.let { index -> subtitle?.let { subtitleTrackLabel(it, index) } }

    val selection: PlaybackSelection
        get() = PlaybackSelection(
            mode = mode ?: PlaybackMode.Remux,
            audioStreamId = audio?.id,
            subtitle = subtitle?.let { SubtitleChoice.Track(it.id) } ?: SubtitleChoice.Off,
        )

    /** What everyone in the room hears about a change to [next]; null after a repair alone. */
    fun changeTo(next: RoomChoices): String? = listOfNotNull(
        ("Quality changed" + next.mode?.let { " to ${playbackModeLabel(it)}" }.orEmpty())
            .takeIf { settings.playbackMode != next.settings.playbackMode },
        ("Audio changed" + next.audioLabel?.let { " to $it" }.orEmpty())
            .takeIf { settings.audioTrack != next.settings.audioTrack },
        ("Subtitles changed" + next.subtitleLabel?.let { " to $it" }.orEmpty())
            .let { if (next.settings.subtitleTrack == null) "Subtitles turned off" else it }
            .takeIf { settings.subtitleTrack != next.settings.subtitleTrack },
    ).joinToString(". ").ifEmpty { null }
}

/** A direct room plays the first audio track only, so the last choice made moves the other. */
internal fun PlaybackSettingsUi.withRoomMode(
    technical: MovieTechnicalDetailsData,
    mode: PlaybackMode,
): PlaybackSettingsUi = roomPlaybackSettings(
    technical,
    selection.copy(
        mode = mode,
        audioStreamId = if (mode == PlaybackMode.Direct) audioTracks.first().id else selectedAudioId,
    ),
)

internal fun PlaybackSettingsUi.withRoomAudio(
    technical: MovieTechnicalDetailsData,
    streamId: Long,
): PlaybackSettingsUi = roomPlaybackSettings(
    technical,
    selection.copy(
        mode = if (selectedMode == PlaybackMode.Direct && streamId != audioTracks.first().id) {
            PlaybackMode.Remux
        } else {
            selectedMode
        },
        audioStreamId = streamId,
    ),
)

internal fun PlaybackSettingsUi.withRoomSubtitle(
    technical: MovieTechnicalDetailsData,
    streamId: Long?,
): PlaybackSettingsUi = roomPlaybackSettings(technical, copy(selectedSubtitleId = streamId).selection)

private val PlaybackSettingsUi.selection: PlaybackSelection
    get() = PlaybackSelection(
        mode = selectedMode,
        audioStreamId = selectedAudioId,
        subtitle = selectedSubtitleId?.let(SubtitleChoice::Track) ?: SubtitleChoice.Off,
    )

internal fun PlaybackSettingsUi.toRoomRequest(technical: MovieTechnicalDetailsData): UpdateWatchRoomSettingsRequest =
    watchRoomPresets(technical, this).let {
        UpdateWatchRoomSettingsRequest(
            mode = it.mode.wireId,
            audioTrack = it.audioTrack,
            subtitleTrack = it.subtitleTrack,
            audioStreamId = selectedAudioId,
            subtitleId = selectedSubtitleId,
        )
    }

// §11.10.1. Save is live without a change: it is also how a room whose file was replaced plays again.
@Composable
fun RoomSettingsDialog(editing: EditRoomSettingsUi, actions: WatchRoomActions) {
    PlaybackSettingsDialog(
        settings = editing.settings,
        onSelectMode = actions.onSelectRoomMode,
        onSelectAudio = actions.onSelectRoomAudio,
        onSelectSubtitle = actions.onSelectRoomSubtitle,
        onDismiss = actions.onDismissSettings,
        header = {
            // One line: the choices need the height at the Large scale.
            DialogProse("Everyone in the room gets these.")
        },
        buttons = { entry, up ->
            if (editing.saving) {
                IglooPendingRow(text = "Saving settings…")
            } else {
                DialogButtons(
                    entry = entry,
                    up = up,
                    onCancel = actions.onDismissSettings,
                    cancelTag = "room_settings_cancel",
                    actionText = "Save for everyone",
                    onAction = { actions.onSaveSettings(editing.settings) },
                    actionTag = "room_settings_save",
                )
            }
        },
    )
}
