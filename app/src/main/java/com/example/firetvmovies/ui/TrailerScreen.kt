package com.example.firetvmovies.ui

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.Button
import androidx.tv.material3.Text
import com.example.firetvmovies.AppViewModel
import com.example.firetvmovies.data.Movie
import com.example.firetvmovies.data.Trailers

/**
 * Plays a trailer inside the app with YouTube's embedded player. The remote's centre button
 * pauses and resumes, Left and Right skip ten seconds, Back returns to the film's page.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TrailerScreen(vm: AppViewModel, movie: Movie, videoId: String) {
    var problem by remember { mutableStateOf<String?>(null) }
    var web by remember { mutableStateOf<WebView?>(null) }
    val keys = remember { FocusRequester() }
    val fallback = remember { FocusRequester() }

    var playing by remember { mutableStateOf(false) }
    var engine by remember { mutableStateOf("") }
    var lastStep by remember { mutableStateOf("nothing loaded") }
    // A trailer that hasn't started after a while isn't going to: say how far it got.
    // Some devices refuse to start a video nobody pressed. First press the player the way a finger
    // would, and if that isn't enough, start without sound and turn the sound on once it runs.
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(4_000)
        val view = web
        if (!playing && problem == null && view != null) {
            val now = android.os.SystemClock.uptimeMillis()
            val x = view.width / 2f
            val y = view.height / 2f
            for ((offset, action) in listOf(0L to android.view.MotionEvent.ACTION_DOWN, 60L to android.view.MotionEvent.ACTION_UP)) {
                val event = android.view.MotionEvent.obtain(now, now + offset, action, x, y, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                view.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        kotlinx.coroutines.delay(3_000)
        if (!playing && problem == null) web?.evaluateJavascript("try{startMuted()}catch(e){App.step('muted start failed: '+e)}", null)
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(15_000)
        if (!playing && problem == null) problem = "The trailer didn't start inside the app (got as far as: $lastStep; $engine)."
    }

    LaunchedEffect(problem) { runCatching { (if (problem == null) keys else fallback).requestFocus() } }
    DisposableEffect(Unit) {
        onDispose {
            web?.apply {
                loadUrl("about:blank")
                destroy()
            }
        }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).testTag("trailer")
            .focusRequester(keys).focusable()
            .onPreviewKeyEvent { event ->
                if (problem != null) return@onPreviewKeyEvent false
                val script = when (event.key) {
                    Key.DirectionCenter, Key.Enter, Key.MediaPlayPause -> "toggle()"
                    Key.MediaPlay -> "player.playVideo()"
                    Key.MediaPause -> "player.pauseVideo()"
                    Key.DirectionRight, Key.MediaFastForward -> "skip(10)"
                    Key.DirectionLeft, Key.MediaRewind -> "skip(-10)"
                    else -> null
                }
                if (script == null) false
                else {
                    if (event.type == KeyEventType.KeyDown) web?.evaluateJavascript("try{$script}catch(e){}", null)
                    true
                }
            },
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    webChromeClient = WebChromeClient()
                    // YouTube's player sits in a frame from another site and needs its cookies and storage.
                    android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    settings.databaseEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    // Present as a phone browser, but with this device's real browser engine version: Fire TV's
                    // own label gets YouTube's TV page, and a made-up version gets code the engine can't run.
                    val version = Regex("Chrome/([0-9.]+)").find(settings.userAgentString.orEmpty())?.groupValues?.get(1)
                    engine = "browser engine " + (version?.substringBefore('.') ?: "unknown")
                    settings.userAgentString = "Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/${version ?: "100.0.0.0"} Mobile Safari/537.36"
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun onReceivedError(
                            view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError,
                        ) {
                            if (request.url.host?.contains("youtube") == true && !playing) {
                                lastStep = "couldn't reach ${request.url.host} (${error.description})"
                            }
                        }
                    }
                    // The remote is handled above; the page itself never takes focus.
                    isFocusable = false
                    isFocusableInTouchMode = false
                    keepScreenOn = true
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun error(code: Int) {
                            post { problem = "YouTube won't play this trailer inside the app (error $code)." }
                        }

                        @JavascriptInterface
                        fun step(what: String) {
                            post { lastStep = what }
                        }

                        @JavascriptInterface
                        fun playing() {
                            post { playing = true }
                        }

                        @JavascriptInterface
                        fun ended() {
                            post { vm.back() }
                        }
                    }, "App")
                    loadDataWithBaseURL(Trailers.EMBED_ORIGIN, Trailers.embedPage(videoId), "text/html", "utf-8", null)
                    web = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (!playing && problem == null) {
            // Until the picture appears, say what the player is doing; it helps to tell where it stops.
            Text(
                "Loading trailer… $lastStep  •  $engine",
                color = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.BottomStart).padding(24.dp),
            )
        }
        problem?.let {
            Column(
                Modifier.fillMaxSize().background(Color.Black).padding(48.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(it, color = Color.White, textAlign = TextAlign.Center)
                Button(onClick = { vm.openTrailerInYouTube(movie) }, modifier = Modifier.focusRequester(fallback)) {
                    Text("Open in the YouTube app")
                }
            }
        }
    }
}
