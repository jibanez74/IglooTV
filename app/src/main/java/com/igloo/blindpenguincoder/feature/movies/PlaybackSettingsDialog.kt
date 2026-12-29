package com.igloo.blindpenguincoder.feature.movies

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooListDialog
import com.igloo.blindpenguincoder.core.ui.IglooRadioRow
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.data.model.PlaybackMode

/**
 * §11.4.1. Selection is not dismissal: OK keeps focus so the user hears the explanation. A watch
 * room (§11.10.1) adds its own [header] and [buttons].
 */
@Composable
internal fun PlaybackSettingsDialog(
    settings: PlaybackSettingsUi,
    onSelectMode: (PlaybackMode) -> Unit,
    onSelectAudio: (Long) -> Unit,
    onSelectSubtitle: (Long?) -> Unit,
    onDismiss: () -> Unit,
    header: @Composable ColumnScope.() -> Unit = {},
    buttons: (@Composable ColumnScope.(entry: FocusRequester, up: FocusRequester?) -> Unit)? = null,
) {
    val rowCount = settings.modes.size + settings.audioTracks.size + settings.subtitleTracks.size
    IglooListDialog(
        title = "Playback Settings",
        paneTitle = "Playback settings",
        rowCount = rowCount,
        entryIndex = settings.modes.indexOfFirst { it.mode == settings.selectedMode }
            .coerceAtLeast(0),
        onDismiss = onDismiss,
        testTag = "playback_settings_dialog",
        doneTestTag = "playback_settings_done",
        header = header,
        buttons = buttons,
        footer = {
            // Polite live region: the consequence of an OK press is exactly what the radio state
            // alone cannot tell a TalkBack user.
            IglooText(
                text = settings.explanation,
                style = IglooTheme.typography.bodyMedium,
                color = IglooTheme.colors.cardForeground,
                modifier = Modifier
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("playback_settings_explanation"),
            )
        },
    ) { rowFocus ->
        var row = 0
        DialogGroupLabel("Playback")
        settings.modes.forEach { option ->
            IglooRadioRow(
                label = option.label,
                selected = option.mode == settings.selectedMode,
                onSelect = { onSelectMode(option.mode) },
                modifier = Modifier
                    .rowFocus(row++)
                    .testTag("playback_mode_${option.mode.wireId}"),
            )
        }

        DialogGroupLabel("Audio")
        settings.audioTracks.forEach { track ->
            IglooRadioRow(
                label = track.label,
                selected = track.id == settings.selectedAudioId,
                onSelect = track.id?.let { id -> { onSelectAudio(id) } },
                modifier = Modifier
                    .rowFocus(row++)
                    .testTag(
                        track.id?.let { "audio_track_$it" } ?: "audio_track_default",
                    ),
            )
        }

        DialogGroupLabel("Subtitles")
        settings.subtitleTracks.forEach { track ->
            IglooRadioRow(
                label = track.label,
                selected = track.id == settings.selectedSubtitleId,
                onSelect = { onSelectSubtitle(track.id) },
                modifier = Modifier
                    .rowFocus(row++)
                    .testTag(track.id?.let { "subtitle_$it" } ?: "subtitle_none"),
            )
        }
    }
}

@Composable
private fun DialogGroupLabel(text: String) {
    IglooText(
        text = text,
        style = IglooTheme.typography.label,
        color = IglooTheme.colors.mutedForeground,
        modifier = Modifier
            .padding(
                start = IglooTheme.spacing.md,
                top = IglooTheme.spacing.sm,
                bottom = IglooTheme.spacing.xs,
            )
            .semantics { heading() },
    )
}
