package com.igloo.blindpenguincoder.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.navigation.IglooDestination
import com.igloo.blindpenguincoder.core.ui.IglooSwitchRow
import com.igloo.blindpenguincoder.core.ui.SectionHeading
import com.igloo.blindpenguincoder.core.ui.insetHorizontally
import com.igloo.blindpenguincoder.core.ui.rememberRefocusAfterSwap
import com.igloo.blindpenguincoder.core.ui.requestFocusSafely
import com.igloo.blindpenguincoder.feature.shared.PaneTitleHeader

internal const val HEVC_COPY_LABEL = "Keep the original HEVC picture"
internal const val HEVC_COPY_DESCRIPTION =
    "HEVC is the format of most 4K and HDR video. When only a video's sound needs converting, your " +
        "server can keep the original picture. Turn this off if those videos stutter or look " +
        "washed out. Applies to the next video you play."
internal const val HEVC_COPY_UNAVAILABLE =
    "Not available here. It needs a device and a TV that can play 4K HDR10 video. When a video's " +
        "sound needs converting, your server converts an HEVC picture too."

/** §11.7 */
@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    onSetHevcCopy: (Boolean) -> Unit,
    notice: String?,
    noticeTag: String,
    contentInset: PaddingValues,
    contentStartRequester: FocusRequester,
    navigationRequester: FocusRequester,
    spokenAccessibilityEnabled: Boolean,
) {
    val hevcCopy = state.hevcCopy
    val switchable = hevcCopy == HevcCopySetting.On || hevcCopy == HevcCopySetting.Off
    val onRowFocus = rememberRefocusAfterSwap(switchable, spokenAccessibilityEnabled) {
        contentStartRequester.requestFocusSafely()
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.lg),
    ) {
        PaneTitleHeader(
            title = IglooDestination.Settings.label,
            notice = notice,
            noticeTag = noticeTag,
            contentInset = contentInset,
        )
        Column(
            modifier = Modifier
                .insetHorizontally(contentInset)
                .widthIn(max = SETTINGS_COLUMN_MAX_WIDTH.scaled()),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.md),
        ) {
            SectionHeading("Playback")
            IglooSwitchRow(
                label = HEVC_COPY_LABEL,
                description = if (hevcCopy == HevcCopySetting.Unavailable) {
                    HEVC_COPY_UNAVAILABLE
                } else {
                    HEVC_COPY_DESCRIPTION
                },
                checked = hevcCopy == HevcCopySetting.On,
                onToggle = if (switchable) onSetHevcCopy else null,
                modifier = Modifier
                    .focusRequester(contentStartRequester)
                    .focusProperties {
                        left = navigationRequester
                        up = FocusRequester.Cancel
                        right = FocusRequester.Cancel
                        down = FocusRequester.Cancel
                    }
                    .onFocusChanged { onRowFocus(it.isFocused) }
                    .testTag("settings_hevc_copy"),
            )
        }
    }
}

/** A readable measure, and room for the focus scale inside the pane. */
private val SETTINGS_COLUMN_MAX_WIDTH = 560.dp
