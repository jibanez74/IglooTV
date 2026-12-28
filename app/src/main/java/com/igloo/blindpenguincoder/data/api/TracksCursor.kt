package com.igloo.blindpenguincoder.data.api

import com.igloo.blindpenguincoder.data.model.TracksData
import kotlinx.serialization.Serializable

/**
 * Where a page of the track list starts. [after] is the last answer's `next_cursor`, empty for the
 * first page. A server older than Igloo#494 knows no cursor and reads [offset], which a newer one
 * ignores, so every request carries both.
 */
@Serializable
data class TracksCursor(val after: String = "", val offset: Long = 0)

/**
 * Where the page after this one at [cursor] starts, or null on the last. An empty page is the last
 * whatever `has_more` says: by offset, a shrinking library can do that.
 */
fun TracksData.next(cursor: TracksCursor): TracksCursor? =
    TracksCursor(nextCursor.orEmpty(), cursor.offset + tracks.size)
        .takeIf { hasMore && tracks.isNotEmpty() }
