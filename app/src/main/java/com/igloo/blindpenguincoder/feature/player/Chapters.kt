package com.igloo.blindpenguincoder.feature.player

import com.igloo.blindpenguincoder.core.ui.formatSpokenTime
import com.igloo.blindpenguincoder.playback.model.PlaybackChapter

/** Assumes [chapters] ascend by start time; the request mapping sorts them. */
internal fun activeChapterIndex(chapters: List<PlaybackChapter>, currentTimeSec: Double): Int =
    chapters.indexOfLast { it.startTimeSec <= currentTimeSec }

internal fun chapterLabel(chapter: PlaybackChapter, index: Int): String =
    chapter.title.trim().ifEmpty { "Chapter ${index + 1}" }

// No "current chapter" suffix: the row's radio semantics already speak the selected state.
internal fun chapterSpokenLabel(chapter: PlaybackChapter, index: Int, count: Int): String {
    val title = chapter.title.trim()
    return listOfNotNull(
        "Chapter ${index + 1} of $count",
        title.ifEmpty { null },
        "starts at ${formatSpokenTime(chapter.startTimeSec)}",
    ).joinToString(", ")
}
