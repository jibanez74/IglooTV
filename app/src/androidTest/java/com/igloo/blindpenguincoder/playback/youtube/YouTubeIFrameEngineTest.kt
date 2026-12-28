package com.igloo.blindpenguincoder.playback.youtube

import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.igloo.blindpenguincoder.ReleaseOnMainRule
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// The base URL points at dead space and the network is blocked, so nothing depends on YouTube.
@RunWith(AndroidJUnit4::class)
class YouTubeIFrameEngineTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @get:Rule
    val releases = ReleaseOnMainRule()

    private fun engine(): TrailerPlayerEngine = releases.track({ it.release() }) {
        youTubeIFrameEngine(context, "abc123", "https://example.invalid").also {
            it.webView().settings.blockNetworkLoads = true
        }
    }

    private fun surface(): FrameLayout = engine().surface() as FrameLayout

    private fun surfaceWebView(): WebView = surface().getChildAt(0) as WebView

    private fun TrailerPlayerEngine.webView(): WebView = (surface() as FrameLayout).getChildAt(0) as WebView

    private fun WebView.evaluate(script: String): String {
        val result = CompletableFuture<String>()
        instrumentation.runOnMainSync { evaluateJavascript(script, result::complete) }
        return result.get(5, TimeUnit.SECONDS)
    }

    @Test
    fun theSurfaceWrapsTheWebViewSoComposeHostingCanCompositeVideo() {
        // Shield: as the direct child of AndroidView's holder, the WebView decodes audio but
        // never draws a frame. The view-group wrapper (and a WebChromeClient) keeps video visible.
        val surface = surface()
        instrumentation.runOnMainSync {
            assertTrue(surface.getChildAt(0) is WebView)
            assertNotNull((surface.getChildAt(0) as WebView).webChromeClient)
        }
    }

    @Test
    fun theSurfaceAllowsScriptedMediaPlaybackAndNeverTakesFocus() {
        val webView = surfaceWebView()
        instrumentation.runOnMainSync {
            // The embed autoplays from script; a user-gesture requirement would strand it paused.
            assertFalse(webView.settings.mediaPlaybackRequiresUserGesture)
            assertFalse(webView.isFocusable)
            assertFalse(webView.isFocusableInTouchMode)
        }
    }

    @Test
    fun aPlayerThatArrivesInStandbyStaysPaused() {
        val engine = engine()
        val webView = engine.webView()
        runBlocking {
            withTimeout(15_000) { while (webView.evaluate("typeof igloo") != "\"object\"") delay(50) }
        }
        instrumentation.runOnMainSync { engine.onHostPaused() }

        val calls = webView.evaluate(
            """
            var calls = [];
            window.YT = { Player: function (id, options) {
              calls.push('autoplay ' + options.playerVars.autoplay);
              options.events.onReady({ target: {
                getDuration: function () { return 90; },
                playVideo: function () { calls.push('play'); },
                pauseVideo: function () { calls.push('pause'); }
              } });
            } };
            onYouTubeIframeAPIReady();
            calls.join();
            """.trimIndent(),
        )

        assertEquals("\"autoplay 0,pause\"", calls)
        val state = runBlocking {
            withTimeout(5_000) { engine.events.first { it is TrailerPlayerEvent.StateChange } }
        }
        assertEquals(TrailerPlayerEvent.StateChange(2), state)
    }

    @Test
    fun aRendererThatDiesTakesOnlyItsWebViewWithIt() {
        val engine = engine()
        val surface = engine.surface() as FrameLayout
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContentView(surface)
                engine.webView().loadUrl("chrome://crash")
            }

            val error = runBlocking {
                withTimeout(15_000) { engine.events.first { it is TrailerPlayerEvent.Error } }
            }
            assertEquals(TrailerPlayerEvent.Error(TrailerPlayerState.WEB_VIEW_UNAVAILABLE), error)
            scenario.onActivity {
                assertEquals(0, surface.childCount)
                // The screen keeps driving the engine behind its Retry card.
                engine.onHostPaused()
                engine.onHostResumed()
                engine.play()
            }
        }
    }
}
