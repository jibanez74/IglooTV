package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.unit.Dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_CONTROL_FILL
import com.igloo.blindpenguincoder.core.design.focusFill
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.SectionHeading
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.hiddenFromAccessibilityIf
import com.igloo.blindpenguincoder.core.ui.pinnedSideways
import com.igloo.blindpenguincoder.core.ui.rememberSpokenAccessibilityEnabled

/**
 * No focus scale because there is no action. [description] includes the heading so the
 * announcement stands alone.
 */
@Composable
internal fun Modifier.readingStopTarget(
    tag: String,
    focused: Boolean,
    requester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    onFocusChanged: (Boolean) -> Unit,
    description: String,
    radius: Dp = IglooTheme.radius.xl,
): Modifier {
    return readingStopRing(focused, radius, overMedia = false)
        .readingStopFocus(tag, requester, upRequester, downRequester, onFocusChanged, description)
}

@Composable
internal fun Modifier.readingStopRing(
    focused: Boolean,
    radius: Dp,
    overMedia: Boolean,
    restBorder: Boolean = true,
): Modifier {
    val colors = IglooTheme.colors
    return focusRing(
        focused = focused,
        radius = radius,
        fill = when {
            !focused -> Color.Transparent
            overMedia -> OVER_MEDIA_CONTROL_FILL
            else -> colors.focusFill()
        },
        scaleOnFocus = false,
        restBorder = restBorder,
    )
}

internal fun Modifier.readingStopFocus(
    tag: String,
    requester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    onFocusChanged: (Boolean) -> Unit,
    description: String,
): Modifier = testTag(tag)
    .focusRequester(requester)
    .pinnedSideways(up = upRequester, down = downRequester)
    .onFocusChanged { onFocusChanged(it.isFocused) }
    .focusable()
    .clearAndSetSemantics { contentDescription = description }

@Composable
internal fun ReadingStopColumn(
    enabled: Boolean,
    tag: String,
    requester: FocusRequester,
    upRequester: FocusRequester?,
    downRequester: FocusRequester?,
    description: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier = modifier.then(
            if (enabled) {
                Modifier.readingStopTarget(
                    tag = tag,
                    focused = focused,
                    requester = requester,
                    upRequester = upRequester,
                    downRequester = downRequester,
                    onFocusChanged = { focused = it },
                    description = description,
                )
            } else {
                Modifier
            },
        ),
        verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
        content = content,
    )
}

data class FactUi(
    val label: String,
    val value: String,
)

/**
 * The heading sits outside the panel so it aligns with the other section headings; the rows are
 * one focus stop and one node, since five two-word announcements would be noise.
 */
@Composable
internal fun FactsSection(
    heading: String,
    tag: String,
    facts: List<FactUi>,
    description: String,
    requester: FocusRequester,
    upRequester: FocusRequester?,
    valueMaxLines: Int,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    var focused by remember { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm)) {
        SectionHeading(heading, Modifier.hiddenFromAccessibilityIf(rememberSpokenAccessibilityEnabled()))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .readingStopTarget(
                    tag = tag,
                    focused = focused,
                    requester = requester,
                    upRequester = upRequester,
                    downRequester = null,
                    onFocusChanged = { focused = it },
                    description = description,
                )
                .padding(IglooTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(IglooTheme.spacing.xs),
        ) {
            facts.forEach { fact ->
                Row(horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm)) {
                    IglooText(
                        text = "${fact.label}:",
                        style = IglooTheme.typography.label,
                        color = colors.mutedForeground,
                        maxLines = 1,
                    )
                    IglooText(
                        text = fact.value,
                        style = IglooTheme.typography.bodyMedium,
                        color = colors.foreground,
                        maxLines = valueMaxLines,
                    )
                }
            }
        }
    }
}
