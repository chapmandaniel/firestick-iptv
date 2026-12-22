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
