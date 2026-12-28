package com.igloo.blindpenguincoder.playback.media3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectPlayExtractorsTest {
    private val header = "WEBVTT\n\n00:00:00.000 --> 00:00:01.500\n"

    @Test
    fun aCueLosesItsIdentifierAndSettingsAndKeepsEveryLineOfText() {
        assertEquals(
            header + "One\nsecond line",
            webmCueToWebVtt(header + "intro\nalign:start position:0%\nOne\nsecond line"),
        )
    }

    @Test
    fun theEmptyIdentifierAndSettingsOfMostCuesDoNotEndTheCue() {
        assertEquals(header + "One", webmCueToWebVtt(header + "\n\nOne"))
    }

    @Test
    fun theHardSpaceFFmpegLeavesInTheTextShowsAsOne() {
        assertEquals(header + "Ten 10\u00A0000", webmCueToWebVtt(header + "\n\nTen 10\\h000"))
    }

    @Test
    fun aBlockWithoutBothLinesIsNoCue() {
        assertNull(webmCueToWebVtt(header + "One"))
    }
}
