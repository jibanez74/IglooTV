package com.igloo.blindpenguincoder.feature.shared

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.ui.IglooFilterChip
import com.igloo.blindpenguincoder.core.ui.endsRowForAccessibility
import com.igloo.blindpenguincoder.core.ui.hiddenFromAccessibilityIf
import com.igloo.blindpenguincoder.core.ui.leadingEdgeFade
import com.igloo.blindpenguincoder.core.ui.withRequester

internal data class ChipSpec(
    val key: Long,
    val text: String,
    val semanticLabel: String,
    val actionLabel: String,
    val testTag: String,
)

/**
 * §11.4, §11.4.3. A plain [Row], not a `LazyRow`: the lists are bounded, and every chip staying
 * composed means a neighbour's `up = anchorRequester` never targets a disposed node.
 */
@Composable
internal fun SelectableChipRow(
    chips: List<ChipSpec>,
    selectedKey: Long?,
    anchorRequester: FocusRequester,
    upRequester: FocusRequester,
    downRequester: FocusRequester,
    leftRequester: FocusRequester,
    contentInset: PaddingValues,
    screenReader: Boolean,
    rowTag: String,
    onPress: (Long) -> Unit,
    onChipFocusChanged: (String, Boolean) -> Unit = { _, _ -> },
    item: @Composable (
        chip: ChipSpec,
        selected: Boolean,
        onClick: () -> Unit,
        modifier: Modifier,
    ) -> Unit = { chip, selected, onClick, modifier ->
        IglooFilterChip(
            text = chip.text,
            selected = selected,
            onClick = onClick,
            semanticLabel = chip.semanticLabel,
            actionLabel = chip.actionLabel,
            modifier = modifier,
        )
    },
) {
    val direction = LocalLayoutDirection.current
    // The anchor must always attach somewhere the row actually renders; the first chip does.
    val anchorKey = selectedKey?.takeIf { key -> chips.any { it.key == key } }
        ?: chips.first().key

    var hasFocus by remember { mutableStateOf(false) }
    var anchorOnScreen by remember(anchorKey) { mutableStateOf(false) }

    val insetStart = contentInset.calculateStartPadding(direction)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { hasFocus = it.hasFocus }
            // On the surface, not the scrolled content, so a chip scrolled past the gutter
            // dissolves under the spine instead of being cut off at the physical edge.
            .leadingEdgeFade(insetStart)
            // §8.3: padding after horizontalScroll puts the gutter in the scrolled content, so the
            // last chip can scroll past the panel edge.
            .horizontalScroll(rememberScrollState())
            .padding(
                start = insetStart,
                end = contentInset.calculateEndPadding(direction),
            )
            .testTag(rowTag),
        horizontalArrangement = Arrangement.spacedBy(IglooTheme.spacing.sm),
    ) {
        chips.forEachIndexed { index, chip ->
            item(
                chip,
                chip.key == selectedKey,
                { onPress(chip.key) },
                (if (index == chips.lastIndex) Modifier.endsRowForAccessibility() else Modifier)
                    // §6.3: from outside, TalkBack finds only the chip the d-pad would enter on,
                    // unless the row was left scrolled away from it.
                    .hiddenFromAccessibilityIf(
                        screenReader && !hasFocus && anchorOnScreen && chip.key != anchorKey,
                    )
                    .then(
                        if (screenReader && chip.key == anchorKey) {
                            Modifier.onVisibilityChanged(minFractionVisible = 0.5f) { anchorOnScreen = it }
                        } else {
                            Modifier
                        },
                    )
                    .withRequester(anchorRequester.takeIf { chip.key == anchorKey })
                    .onFocusChanged { onChipFocusChanged(chip.testTag, it.isFocused) }
                    .focusProperties {
                        // The rows above and below are this surface's siblings: wired, not spatial.
                        up = upRequester
                        down = downRequester
                        if (index == 0) left = leftRequester
                        if (index == chips.lastIndex) right = FocusRequester.Cancel
                    }
                    .testTag(chip.testTag),
            )
        }
    }
}
