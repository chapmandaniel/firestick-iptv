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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
    // Resume whichever copy of the film was being watched.
    val main = remember(movie.streamId) { vm.inProgress(movie) ?: movie }
    val resumeAt = remember(movie.streamId) { vm.savedPosition(main.streamId) }
    val versions = remember(movie.streamId) { vm.versions(movie) }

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

            val isFavorite = vm.isFavorite(movie)
            val isWatched = vm.isWatched(movie)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.play(main) }, modifier = Modifier.focusRequester(play)) {
                    Text(if (resumeAt > 0) "Resume from ${formatTime(resumeAt)}" else "Play")
                }
                if (resumeAt > 0) {
                    OutlinedButton(onClick = { vm.play(main, fromStart = true) }) { Text("Start over") }
                }
                OutlinedButton(onClick = { vm.watchTrailer(movie) }) { Text("Trailer") }
                OutlinedButton(onClick = { vm.toggleRepeat() }) { Text(if (vm.repeat) "Repeat: On" else "Repeat: Off") }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { vm.toggleFavorite(movie) }) {
                    Text(if (isFavorite) "♥ In favourites" else "♡ Favourite")
                }
                OutlinedButton(onClick = { vm.toggleWatched(movie) }) {
                    Text(if (isWatched) "✓ Watched" else "Mark watched")
                }
                OutlinedButton(onClick = { vm.askAi(movie) }, enabled = !vm.aiBusy) {
                    Text(if (vm.aiBusy) "Asking…" else "Ask AI")
                }
            }
            vm.trailerError?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Color(0xFFFF8A80), style = MaterialTheme.typography.bodySmall)
            }

            if (versions.size > 1) {
                Spacer(Modifier.height(20.dp))
                Text("${versions.size} versions", style = MaterialTheme.typography.titleSmall,
                    color = Color.White.copy(alpha = 0.8f))
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(versions, key = { it.movie.streamId }) { v ->
                        OutlinedButton(onClick = { vm.play(v.movie) }) {
                            Column(Modifier.widthIn(max = 260.dp)) {
                                Text(v.originalName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val at = vm.savedPosition(v.movie.streamId)
                                val note = listOfNotNull(
                                    v.category.takeIf { it.isNotEmpty() },
                                    if (at > 0) "resume ${formatTime(at)}" else null,
                                ).joinToString("  •  ")
                                if (note.isNotEmpty()) {
                                    Text(note, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
        AiPanel(vm, Modifier.align(Alignment.CenterEnd).padding(end = 40.dp).fillMaxWidth(0.27f))
    }
}

/** What the AI reported, shown beside the film's own details. */
@Composable
internal fun AiPanel(vm: AppViewModel, modifier: Modifier) {
    val verdict = vm.aiVerdict
    val error = vm.aiError
    if (verdict == null && error == null && !vm.aiBusy) return
    Column(
        modifier
            .background(Background.copy(alpha = 0.86f), RoundedCornerShape(12.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Ask AI", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        when {
            vm.aiBusy -> Text("Looking up reviews…", color = Color.White.copy(alpha = 0.8f))
            error != null -> Text(error, color = Color(0xFFFF8A80))
            verdict != null -> {
                for ((label, value) in verdict.scores) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, color = Color.White.copy(alpha = 0.75f))
                        Text(value, style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (verdict.scores.isEmpty()) Text("No scores found.", color = Color.White.copy(alpha = 0.75f))
                verdict.consensus?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 12, overflow = TextOverflow.Ellipsis)
                }
                Text("From an AI model; scores can be wrong.", style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.5f))
            }
        }
    }
}

@Composable
internal fun Credit(label: String, value: String) {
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
