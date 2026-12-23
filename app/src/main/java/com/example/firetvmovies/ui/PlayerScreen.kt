package com.example.firetvmovies.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import com.example.firetvmovies.AppViewModel
import com.example.firetvmovies.data.Episode
import com.example.firetvmovies.data.Movie

@Composable
fun PlayerScreen(vm: AppViewModel, movie: Movie, url: String, startAt: Long, episode: Episode? = null) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }

    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(url), startAt)
            // A movie set to repeat starts again by itself; episodes move on to the next one instead.
            if (episode == null && vm.repeat) repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
            prepare()
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "This movie couldn't be played (${e.errorCodeName}). Press Back to return."
            }
        }
        player.addListener(listener)
        // An episode that plays to its end hands over to the next one.
        val ended = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && episode != null) vm.episodeEnded(movie, episode)
            }

            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                // Looping back to the start means the movie was watched to the end.
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT && episode == null) vm.markWatched(movie)
            }
        }
        player.addListener(ended)
        onDispose {
            val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L
            if (episode != null) vm.saveEpisodePosition(movie, episode, player.currentPosition, duration)
            else vm.savePosition(movie.streamId, player.currentPosition, duration)
            player.removeListener(ended)
            player.removeListener(listener)
            player.release()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                    keepScreenOn = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    isFocusable = true
                    isFocusableInTouchMode = true
                    requestFocus()
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        error?.let {
            Text(
                it,
                color = Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(48.dp),
            )
        }
    }
}
