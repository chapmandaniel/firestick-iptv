package com.example.firetvmovies.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.example.firetvmovies.AppViewModel
import com.example.firetvmovies.data.Movie

private val Backdrop = Color(0xFF0E1015)

/** A TV show's page: what it is about on the left, its seasons and episodes on the right. */
@Composable
fun ShowScreen(vm: AppViewModel, movie: Movie) {
    val show = vm.show
    val play = remember { FocusRequester() }
    val current = vm.currentEpisode(movie)
    val mark = vm.showProgress[movie.streamId]
    var season by rememberSaveable(movie.streamId) { mutableStateOf<Int?>(null) }
    val seasons = show?.seasons.orEmpty()
    val shownSeason = season ?: current?.season ?: seasons.firstOrNull()?.first

    LaunchedEffect(Unit) { runCatching { play.requestFocus() } }

    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = show?.backdrop ?: movie.poster, contentDescription = null,
            contentScale = ContentScale.Crop, alpha = 0.55f, modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Backdrop, Color.Transparent))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.2f to Color.Transparent, 1f to Backdrop)))

        Row(Modifier.fillMaxSize().padding(start = 56.dp, end = 40.dp, top = 40.dp, bottom = 32.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight().padding(end = 32.dp), verticalArrangement = Arrangement.Bottom) {
                Text(movie.name, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                val facts = listOfNotNull(
                    show?.releaseDate?.take(4),
                    seasons.size.takeIf { it > 0 }?.let { if (it == 1) "1 season" else "$it seasons" },
                    (show?.rating ?: movie.rating)?.let { "★ $it" },
                    show?.genre,
                )
                if (facts.isNotEmpty()) {
                    Text(facts.joinToString("   •   "), color = Color.White.copy(alpha = 0.8f), maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                }
                show?.plot?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))
                }
                show?.cast?.let { Credit("Cast", it) }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = { current?.let { vm.playEpisode(movie, it) } },
                        enabled = current != null,
                        modifier = Modifier.focusRequester(play),
                    ) {
                        Text(
                            when {
                                current == null -> if (vm.showBusy) "Loading…" else "No episodes"
                                mark != null -> "Resume ${current.label}"
                                else -> "Play ${current.label}"
                            },
                        )
                    }
                    OutlinedButton(onClick = { vm.watchTrailer(movie) }) { Text("Trailer") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { vm.toggleFavorite(movie) }) {
                        Text(if (vm.isFavorite(movie)) "♥ In favourites" else "♡ Favourite")
                    }
                    OutlinedButton(onClick = { vm.askAi(movie) }, enabled = !vm.aiBusy) {
                        Text(if (vm.aiBusy) "Asking…" else "Ask AI")
                    }
                }
                (vm.trailerError ?: vm.showError)?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = Color(0xFFFF8A80), style = MaterialTheme.typography.bodySmall)
                }
            }

            Column(
                Modifier.fillMaxWidth(0.42f).fillMaxHeight()
                    .background(Backdrop.copy(alpha = 0.8f), RoundedCornerShape(12.dp)).padding(12.dp),
            ) {
                if (vm.aiVerdict != null || vm.aiError != null || vm.aiBusy) {
                    AiPanel(vm, Modifier.fillMaxWidth())
                    return@Column
                }
                if (seasons.size > 1) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    ) {
                        items(seasons, key = { it.first }) { (number, _) ->
                            if (number == shownSeason) Button(onClick = { season = number }) { Text("Season $number") }
                            else OutlinedButton(onClick = { season = number }) { Text("Season $number") }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                val episodes = seasons.firstOrNull { it.first == shownSeason }?.second.orEmpty()
                if (episodes.isEmpty()) {
                    Text(
                        if (vm.showBusy) "Loading episodes…" else "No episodes listed.",
                        color = Color.White.copy(alpha = 0.7f), modifier = Modifier.padding(12.dp),
                    )
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(episodes, key = { it.id }) { ep ->
                        val at = vm.episodePosition(movie, ep)
                        ListItem(
                            selected = ep.id == mark?.episodeId,
                            onClick = { vm.playEpisode(movie, ep) },
                            onLongClick = { vm.toggleEpisodeWatched(ep) },
                            headlineContent = {
                                Text("${ep.number}. ${ep.title}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            supportingContent = {
                                val note = listOfNotNull(
                                    ep.duration,
                                    if (at > 0) "resume ${formatTime(at)}" else null,
                                ).joinToString("  •  ")
                                if (note.isNotEmpty()) Text(note, maxLines = 1)
                            },
                            trailingContent = { if (ep.id in vm.watchedEpisodes) Text("✓") },
                        )
                    }
                }
            }
        }
    }
}
