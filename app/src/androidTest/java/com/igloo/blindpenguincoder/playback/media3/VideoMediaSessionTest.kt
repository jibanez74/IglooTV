@file:androidx.annotation.OptIn(UnstableApi::class)

package com.igloo.blindpenguincoder.playback.media3

import android.view.KeyEvent
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.igloo.blindpenguincoder.ReleaseOnMainRule
import com.igloo.blindpenguincoder.onMain
import com.igloo.blindpenguincoder.playback.model.PlaybackMediaRef
import com.igloo.blindpenguincoder.readOnMain
import com.igloo.blindpenguincoder.testVideoPlayRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VideoMediaSessionTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @get:Rule
    val releases = ReleaseOnMainRule()

    // TEST-NET never answers, so playback holds in BUFFERING as it does with a pending autoplay.
    // The pipeline ignores pause keys in IDLE/ERROR, which the app never exposes.
    private fun buildSession(): Pair<MediaSession, ExoPlayer> = releases.track(
        release = { (session, player) ->
            session.release()
            player.release()
        },
    ) {
        val player = ExoPlayer.Builder(context).build()
        player.setMediaItem(
            MediaItem.Builder()
                .setUri("https://203.0.113.1/movie")
                .setMediaMetadata(videoMediaMetadata(testVideoPlayRequest()))
                .build(),
        )
        val session = buildVideoMediaSession(
            context = context,
            player = player,
            request = testVideoPlayRequest(),
            dataSourceFactory = DefaultHttpDataSource.Factory(),
        )
        session to player
    }

    /** The button pipeline is a one-way binder call; a no-op leaves nothing to wait on. */
    private fun letDispatchSettle() = Thread.sleep(500)

    @Test
    fun metadataCarriesTitleArtworkAndMovieType() {
        val withPoster = videoMediaMetadata(
            testVideoPlayRequest(posterUrl = "https://server/api/tmdb/images/w500/heat.jpg"),
        )

        assertEquals("Heat", withPoster.title.toString())
        assertEquals(
            "https://server/api/tmdb/images/w500/heat.jpg",
            withPoster.artworkUri.toString(),
        )
        assertEquals(MediaMetadata.MEDIA_TYPE_MOVIE, withPoster.mediaType)

        assertEquals(null, videoMediaMetadata(testVideoPlayRequest()).artworkUri)
    }

    @Test
    fun anEpisodeIsTypedAsATvShowForTheSystemSurface() {
        val episode = videoMediaMetadata(
            testVideoPlayRequest(media = PlaybackMediaRef.Episode(900))
                .copy(title = "Severance · S1 E3 · In Perpetuity"),
        )

        assertEquals("Severance · S1 E3 · In Perpetuity", episode.title.toString())
        assertEquals(MediaMetadata.MEDIA_TYPE_TV_SHOW, episode.mediaType)
    }

    @Test
    fun dedicatedPlayAndPauseButtonsNeverToggle() {
        val (session, player) = buildSession()

        pressMediaKey(context, session, KeyEvent.KEYCODE_MEDIA_PLAY)
        awaitOnMain(true, "playWhenReady never became true") { player.playWhenReady }
        pressMediaKey(context, session, KeyEvent.KEYCODE_MEDIA_PLAY)
        letDispatchSettle()
        assertTrue("a second dedicated Play must not toggle", readOnMain { player.playWhenReady })

        pressMediaKey(context, session, KeyEvent.KEYCODE_MEDIA_PAUSE)
        awaitOnMain(false, "playWhenReady never became false") { player.playWhenReady }
        pressMediaKey(context, session, KeyEvent.KEYCODE_MEDIA_PAUSE)
        letDispatchSettle()
        assertFalse("a second dedicated Pause must not toggle", readOnMain { player.playWhenReady })
    }

    // The legacy key path counts only STATE_PLAYING as playing, so while buffering the key acts
    // as play. Harmless: the focused player window handles the toggle itself.
    @Test
    fun playPauseButtonActsAsPlayWhilePlaybackIsNotActive() {
        val (session, player) = buildSession()

        pressMediaKey(context, session, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        awaitOnMain(true, "playWhenReady never became true") { player.playWhenReady }

        // Outside the double-tap window, which media3 treats as a skip gesture.
        letDispatchSettle()
        pressMediaKey(context, session, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        letDispatchSettle()
        assertTrue(
            "PLAY_PAUSE while buffering must resolve to play, not toggle",
            readOnMain { player.playWhenReady },
        )
    }

    @Test
    fun pauseBeforeThePlayerIsReadyCancelsPendingAutoplay() {
        val (session, player) = buildSession()
        onMain {
            player.playWhenReady = true
            player.prepare()
        }

        pressMediaKey(context, session, KeyEvent.KEYCODE_MEDIA_PAUSE)
        awaitOnMain(false, "playWhenReady never became false") { player.playWhenReady }
    }
}
