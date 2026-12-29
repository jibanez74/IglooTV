package com.igloo.blindpenguincoder.feature.watchrooms

import com.igloo.blindpenguincoder.data.model.PlaybackMode
import com.igloo.blindpenguincoder.data.model.UpdateWatchRoomSettingsRequest
import com.igloo.blindpenguincoder.data.model.WatchRoomSettings
import com.igloo.blindpenguincoder.data.model.audioStream
import com.igloo.blindpenguincoder.data.model.subtitle
import com.igloo.blindpenguincoder.data.model.technical
import com.igloo.blindpenguincoder.data.model.videoStream
import com.igloo.blindpenguincoder.feature.movies.roomPlaybackSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RoomSettingsTest {
    private fun file(mimeType: String = "video/mp4") = technical(
        mimeType = mimeType,
        video = listOf(videoStream()),
        audio = listOf(
            audioStream(10, 1, "aac", channels = 6, channelLayout = "5.1", language = "eng", isDefault = true),
            audioStream(11, 2, "aac", channels = 2, channelLayout = "stereo", language = "spa", isDefault = false),
        ),
        subtitles = listOf(subtitle(20, 3), subtitle(21, 4)),
    )

    private fun choices(mode: String = "remux", audio: Long = 0, subtitle: Long? = null) =
        RoomChoices(file(), WatchRoomSettings(mode, audio, subtitle))

    @Test
    fun `the dialog opens on the room's own choices`() {
        val settings = roomPlaybackSettings(file(), choices("720p_3mbps", audio = 1, subtitle = 1).selection)

        assertEquals(PlaybackMode.P720Mbps3, settings.selectedMode)
        assertEquals(11L, settings.selectedAudioId)
        assertEquals(21L, settings.selectedSubtitleId)
        assertEquals(UpdateWatchRoomSettingsRequest("720p_3mbps", 1, 1, 11, 21), settings.toRoomRequest(file()))
    }

    @Test
    fun `Direct and another audio track give way to the last one chosen`() {
        val spanish = roomPlaybackSettings(file(), choices("direct").selection).withRoomAudio(file(), 11)
        assertEquals(PlaybackMode.Remux to 11L, spanish.selectedMode to spanish.selectedAudioId)

        val direct = spanish.withRoomMode(file(), PlaybackMode.Direct)
        assertEquals(PlaybackMode.Direct to 10L, direct.selectedMode to direct.selectedAudioId)
        // A solo player would remux multichannel AAC; a direct room plays the file.
        assertFalse(direct.explanation, "adjusted automatically" in direct.explanation)
    }

    @Test
    fun `Direct is offered only where the server allows a direct room`() {
        fun offered(mimeType: String) =
            roomPlaybackSettings(file(mimeType), choices().selection).modes.map { it.mode }

        assertEquals(PlaybackMode.entries.toList(), offered("video/mp4"))
        assertEquals(PlaybackMode.entries - PlaybackMode.Direct, offered("video/x-matroska"))
    }

    @Test
    fun `a direct room whose file no longer allows it opens on what a save would send`() {
        val replaced = file("video/x-matroska")
        val settings = roomPlaybackSettings(replaced, RoomChoices(replaced, WatchRoomSettings("direct", 0, null)).selection)

        assertEquals(PlaybackMode.Remux, settings.selectedMode)
        assertEquals("remux", settings.toRoomRequest(replaced).mode)
    }

    @Test
    fun `a change is told by what moved`() {
        assertEquals("Audio changed to Spanish · Stereo", choices().changeTo(choices(audio = 1)))
        assertEquals("Subtitles turned off", choices(subtitle = 0).changeTo(choices()))
        assertEquals("a track these details do not have", "Subtitles changed", choices().changeTo(choices(subtitle = 9)))
        assertEquals("Quality changed", choices().changeTo(choices(mode = "a_newer_servers")))
    }
}
