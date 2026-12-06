package com.igloo.blindpenguincoder.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.igloo.blindpenguincoder.core.design.IglooTheme
import com.igloo.blindpenguincoder.core.design.MEDIA_FALLBACK_TILE
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_SECONDARY
import com.igloo.blindpenguincoder.core.design.OVER_MEDIA_TILE_BAND
import com.igloo.blindpenguincoder.core.design.overMedia
import com.igloo.blindpenguincoder.core.design.scaled
import com.igloo.blindpenguincoder.core.ui.ArtworkImage
import com.igloo.blindpenguincoder.core.ui.IglooText
import com.igloo.blindpenguincoder.core.ui.focusRing
import com.igloo.blindpenguincoder.core.ui.formatCount
import com.igloo.blindpenguincoder.core.ui.rememberArtworkState
import com.igloo.blindpenguincoder.core.ui.selectableFilter
import com.igloo.blindpenguincoder.feature.shared.ChipSpec
import com.igloo.blindpenguincoder.feature.shared.SelectableChipRow

/**
 * §11.4. If the selected genre vanishes from a refreshed list, [genreRowRequester] falls back to
 * the first tile so the grid's `up` edge always resolves.
 */
@Composable
internal fun LibraryGenreRow(
    kind: LibraryKind,
    genres: List<LibraryGenre>,
    selected: LibraryFilter.Genre?,
    contentInset: PaddingValues,
    genreRowRequester: FocusRequester,
    navigationRequester: FocusRequester,
    tabRowRequester: FocusRequester,
    contentStartRequester: FocusRequester,
    onSelectGenre: (LibraryFilter.Genre) -> Unit,
    onFocusChanged: (String, Boolean) -> Unit,
) {
    // Genre identity is the id: a renamed tag on a refreshed list must not deselect the tile.
    val chips = remember(kind, genres) {
        genres.map { genre ->
            ChipSpec(
                key = genre.id,
                text = genre.tag,
                semanticLabel = "${genre.tag}, ${genre.countLine(kind)}",
                actionLabel = "Show ${genre.tag} ${kind.plural}",
                testTag = "${kind.tagPrefix}_genre_${genre.id}",
            )
        }
    }
    val genresById = remember(genres) { genres.associateBy { it.id } }
    SelectableChipRow(
        chips = chips,
        selectedKey = selected?.id,
        anchorRequester = genreRowRequester,
        upRequester = tabRowRequester,
        downRequester = contentStartRequester,
        leftRequester = navigationRequester,
        contentInset = contentInset,
        rowTag = "${kind.tagPrefix}_genre_row",
        onPress = { id ->
            genresById[id]?.let { genre -> onSelectGenre(LibraryFilter.Genre(genre.id, genre.tag)) }
        },
        onChipFocusChanged = onFocusChanged,
    ) { chip, selected, onClick, modifier ->
        val genre = genresById.getValue(chip.key)
        GenreTile(
            name = chip.text,
            countLine = genre.countLine(kind),
            backdropUrl = genre.backdropUrl,
            selected = selected,
            onClick = onClick,
            semanticLabel = chip.semanticLabel,
            actionLabel = chip.actionLabel,
            modifier = modifier,
        )
    }
}

private fun LibraryGenre.countLine(kind: LibraryKind): String =
    "${formatCount(count)} ${kind.noun(count)}"

/** §11.4. A missing backdrop shows the §3.2 missing-media navy, without its glyph. */
@Composable
private fun GenreTile(
    name: String,
    countLine: String,
    backdropUrl: String?,
    selected: Boolean,
    onClick: () -> Unit,
    semanticLabel: String,
    actionLabel: String,
    modifier: Modifier = Modifier,
) {
    val colors = IglooTheme.colors
    val spacing = IglooTheme.spacing
    var focused by remember { mutableStateOf(false) }
    val art = rememberArtworkState(backdropUrl)
    val band = if (selected) colors.primary else OVER_MEDIA_TILE_BAND
    val overPicture = !selected

    Box(
        modifier = modifier
            .width(GENRE_TILE_WIDTH.scaled())
            // A minimum, not a fixed height: the tile holds text (§2.6).
            .heightIn(min = GENRE_TILE_MIN_HEIGHT.scaled())
            .focusRing(
                focused = focused,
                radius = IglooTheme.radius.lg,
                fill = MEDIA_FALLBACK_TILE,
            )
            .onFocusChanged { focused = it.isFocused }
            .clickable(
                interactionSource = null,
                indication = null,
                onClick = onClick,
            )
            .clearAndSetSemantics {
                selectableFilter(semanticLabel, selected, actionLabel, onClick)
            },
        contentAlignment = Alignment.BottomStart,
    ) {
        if (art.showsArtwork) ArtworkImage(art, Modifier.matchParentSize())
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(spacing.sm)
                    // Not Color.Transparent: that is black at zero alpha and would grey the fade.
                    .background(Brush.verticalGradient(listOf(band.copy(alpha = 0f), band))),
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(band)
                    .padding(start = spacing.sm, end = spacing.sm, bottom = spacing.xs),
            ) {
                IglooText(
                    text = name,
                    style = IglooTheme.typography.bodyMedium.overMedia(overPicture),
                    color = if (selected) colors.primaryForeground else Color.White,
                    maxLines = 1,
                )
                IglooText(
                    text = countLine,
                    style = IglooTheme.typography.label.overMedia(overPicture),
                    color = if (selected) {
                        colors.primaryForeground.copy(alpha = SELECTED_COUNT_ALPHA)
                    } else {
                        OVER_MEDIA_SECONDARY
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

private val GENRE_TILE_WIDTH = 176.dp
private val GENRE_TILE_MIN_HEIGHT = 88.dp

private const val SELECTED_COUNT_ALPHA = 0.85f
