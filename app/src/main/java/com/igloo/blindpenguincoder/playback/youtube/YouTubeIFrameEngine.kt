package com.igloo.blindpenguincoder.playback.youtube

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.AndroidRuntimeException
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.igloo.blindpenguincoder.playback.media3.ENGINE_EVENT_REPLAY
import com.igloo.blindpenguincoder.playback.media3.PlaybackTicker
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/**
 * [embedOrigin] is the Igloo server's origin, used as the page's base URL: a borrowed youtube.com
 * origin is rejected with embed error 152 (device-verified). A device whose WebView is disabled or
 * being updated throws on construction, and gets an engine that only reports the failure.
 */
fun youTubeIFrameEngine(context: Context, videoKey: String, embedOrigin: String): TrailerPlayerEngine =
    try {
        YouTubeIFrameEngine(context, videoKey, embedOrigin)
    } catch (_: AndroidRuntimeException) {
        UnavailableTrailerEngine()
    }

private class UnavailableTrailerEngine : TrailerPlayerEngine {
    override val events = MutableSharedFlow<TrailerPlayerEvent>(replay = 1).apply {
        tryEmit(TrailerPlayerEvent.Error(TrailerPlayerState.WEB_VIEW_UNAVAILABLE))
    }

    override fun surface(): View? = null
    override fun play() = Unit
    override fun pause() = Unit
    override fun seekTo(seconds: Double) = Unit
    override fun onHostPaused() = Unit
    override fun onHostResumed() = Unit
    override fun release() = Unit
}

/**
 * Bridge callbacks arrive on a WebView thread; they are posted to the main thread before emitting.
 */
private class YouTubeIFrameEngine(
    context: Context,
    private val videoKey: String,
    private val embedOrigin: String,
) : TrailerPlayerEngine {

    private val mainHandler = Handler(Looper.getMainLooper())

    private val _events = MutableSharedFlow<TrailerPlayerEvent>(replay = ENGINE_EVENT_REPLAY)
    override val events: SharedFlow<TrailerPlayerEvent> = _events

    /** Asked by the page once YouTube's player exists: until then a command has nothing to act on. */
    @Volatile
    private var playWanted = true

    @SuppressLint("SetJavaScriptEnabled")
    private var webView: WebView? = WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        setBackgroundColor(Color.BLACK)
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        webViewClient = object : WebViewClient() {
            // A click-through to youtube.com/watch would hijack the app; subresource loads never
            // take the true arm.
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean = request.isForMainFrame

            // Unhandled, a renderer that crashed or was killed for memory takes the app with it.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                post(TrailerPlayerEvent.Error(TrailerPlayerState.WEB_VIEW_UNAVAILABLE))
                destroyWebView()
                return true
            }
        }
        // HTML5 <video> only composites frames when a WebChromeClient is installed; without
        // one the embed decodes audio over a black surface.
        webChromeClient = WebChromeClient()
        addJavascriptInterface(Bridge(), JS_INTERFACE)
    }

    // Chromium won't composite HTML5 video when the WebView is AndroidView's direct child (audio
    // over
    // black on the Shield); a FrameLayout in between restores the video layer.
    private val container = FrameLayout(context).apply {
        addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    init {
        // A key outside the backend's charset must not be interpolated into the page's script.
        if (SAFE_KEY.matches(videoKey)) {
            webView?.loadDataWithBaseURL(embedOrigin, playerHtml(videoKey, embedOrigin), "text/html", "utf-8", null)
        } else {
            post(TrailerPlayerEvent.Error(INVALID_VIDEO_ID))
        }
    }

    override fun surface(): View = container

    override fun play() {
        playWanted = true
        command("igloo.play()")
    }

    override fun pause() {
        playWanted = false
        command("igloo.pause()")
    }

    override fun seekTo(seconds: Double) = command("igloo.seek($seconds)")

    override fun onHostPaused() {
        pause()
        webView?.onPause()
    }

    override fun onHostResumed() {
        webView?.onResume()
    }

    override fun release() {
        webView?.run {
            removeJavascriptInterface(JS_INTERFACE)
            stopLoading()
            loadUrl("about:blank")
        }
        destroyWebView()
    }

    private fun destroyWebView() {
        val view = webView ?: return
        webView = null
        // destroy() requires the view out of the hierarchy; destroying an attached WebView crashes
        // its renderer.
        container.removeView(view)
        view.destroy()
    }

    private fun command(script: String) {
        webView?.evaluateJavascript(script, null)
    }

    private fun post(event: TrailerPlayerEvent) {
        mainHandler.post { _events.tryEmit(event) }
    }

    private inner class Bridge {
        @JavascriptInterface
        fun playWanted(): Boolean = playWanted

        @JavascriptInterface
        fun onReady(durationSec: Double) = post(TrailerPlayerEvent.Ready(durationSec))

        @JavascriptInterface
        fun onStateChange(code: Int) = post(TrailerPlayerEvent.StateChange(code))

        @JavascriptInterface
        fun onError(code: Int) = post(TrailerPlayerEvent.Error(code))

        @JavascriptInterface
        fun onTime(currentSec: Double, durationSec: Double) =
            post(TrailerPlayerEvent.Time(currentSec, durationSec))
    }

    companion object {
        private const val JS_INTERFACE = "IglooNative"

        // Must stay under the screen's ready watchdog: an Error is sticky, and this one knows the
        // narrower cause (the API script never arrived).
        private const val API_LOAD_TIMEOUT_MS = 8_000
        private const val INVALID_VIDEO_ID = 2
        private val SAFE_KEY = Regex("^[A-Za-z0-9_-]{1,64}$")

        private fun playerHtml(videoKey: String, embedOrigin: String): String = """
            <!doctype html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              html, body { margin: 0; height: 100%; background: #000; overflow: hidden; }
              #player { position: absolute; inset: 0; width: 100%; height: 100%; }
            </style>
            </head>
            <body>
            <div id="player"></div>
            <script>
              var apiTimeout = setTimeout(function () {
                $JS_INTERFACE.onError(${TrailerPlayerState.API_LOAD_TIMEOUT});
              }, $API_LOAD_TIMEOUT_MS);
              var player = null;
              var timeTimer = null;
              function startTicks() {
                if (timeTimer) return;
                timeTimer = setInterval(function () {
                  if (player && player.getCurrentTime) {
                    $JS_INTERFACE.onTime(player.getCurrentTime(), player.getDuration());
                  }
                }, ${PlaybackTicker.TICK_INTERVAL_MS});
              }
              function stopTicks() {
                if (timeTimer) { clearInterval(timeTimer); timeTimer = null; }
              }
              window.onYouTubeIframeAPIReady = function () {
                clearTimeout(apiTimeout);
                player = new YT.Player('player', {
                  videoId: '$videoKey',
                  width: '100%',
                  height: '100%',
                  playerVars: {
                    autoplay: $JS_INTERFACE.playWanted() ? 1 : 0, controls: 0, playsinline: 1, rel: 0, modestbranding: 1,
                    enablejsapi: 1, disablekb: 1, fs: 0, origin: '$embedOrigin'
                  },
                  events: {
                    onReady: function (e) {
                      $JS_INTERFACE.onReady(e.target.getDuration());
                      if ($JS_INTERFACE.playWanted()) {
                        e.target.playVideo();
                      } else {
                        e.target.pauseVideo();
                        $JS_INTERFACE.onStateChange(2);
                      }
                    },
                    onStateChange: function (e) {
                      if (e.data === 1) startTicks(); else stopTicks();
                      $JS_INTERFACE.onStateChange(e.data);
                    },
                    onError: function (e) { $JS_INTERFACE.onError(e.data); }
                  }
                });
              };
              window.igloo = {
                play: function () { if (player) player.playVideo(); },
                pause: function () { if (player) player.pauseVideo(); },
                seek: function (s) { if (player) player.seekTo(s, true); }
              };
            </script>
            <script src="https://www.youtube.com/iframe_api"></script>
            </body>
            </html>
        """.trimIndent()
    }
}
