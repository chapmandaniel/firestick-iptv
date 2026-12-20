package com.example.firetvmovies.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.example.firetvmovies.AppViewModel
import com.example.firetvmovies.Background
import com.example.firetvmovies.data.Movie

@Composable
fun DetailsScreen(vm: AppViewModel, movie: Movie) {
    val details = vm.details
    val play = remember { FocusRequester() }
    val resumeAt = remember(movie.streamId) { vm.savedPosition(movie.streamId) }

    LaunchedEffect(Unit) { runCatching { play.requestFocus() } }

    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = details?.backdrop ?: movie.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.75f,
            modifier = Modifier.fillMaxSize(),
        )
        // Darkens the left side and the bottom so the text stays readable.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Background, Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Background)))

        Column(
            Modifier.fillMaxHeight().fillMaxWidth(0.7f).padding(start = 56.dp, bottom = 48.dp, top = 48.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            Text(movie.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(8.dp))

            val facts = listOfNotNull(
                details?.releaseDate?.take(4),
                details?.duration,
                (details?.rating ?: movie.rating)?.let { "★ $it" },
                details?.genre,
            )
            if (facts.isNotEmpty()) {
                Text(facts.joinToString("   •   "), color = Color.White.copy(alpha = 0.8f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(16.dp))
            }

            val plot = details?.plot ?: if (vm.detailsBusy) "Loading details…" else null
            if (plot != null) {
                Text(plot, style = MaterialTheme.typography.bodyLarge, maxLines = 6, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
            }
            details?.cast?.let { Credit("Cast", it) }
            details?.director?.let { Credit("Director", it) }
            Spacer(Modifier.height(24.dp))

            val isFavorite = movie.streamId in vm.favorites
            val isWatched = movie.streamId in vm.watched
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.play(movie) }, modifier = Modifier.focusRequester(play)) {
                    Text(if (resumeAt > 0) "Resume from ${formatTime(resumeAt)}" else "Play")
                }
                if (resumeAt > 0) {
                    OutlinedButton(onClick = { vm.play(movie, fromStart = true) }) { Text("Start over") }
                }
                OutlinedButton(onClick = { vm.toggleFavorite(movie) }) {
                    Text(if (isFavorite) "♥ In favourites" else "♡ Favourite")
                }
                OutlinedButton(onClick = { vm.toggleWatched(movie) }) {
                    Text(if (isWatched) "✓ Watched" else "Mark watched")
                }
            }
        }
    }
}

@Composable
private fun Credit(label: String, value: String) {
    Text(
        "$label: $value",
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.7f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
