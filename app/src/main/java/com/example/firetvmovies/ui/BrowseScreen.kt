package com.example.firetvmovies.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import com.example.firetvmovies.AppViewModel
import com.example.firetvmovies.data.Movie

private val Panel = Color(0xFF161922)

@Composable
fun BrowseScreen(vm: AppViewModel) {
    val gridState = rememberLazyGridState()
    val firstCategory = remember { FocusRequester() }
    val lastOpened = remember { FocusRequester() }

    // Coming back from a movie: put focus on the poster that was opened.
    // First visit: put focus on the category list once it has loaded.
    LaunchedEffect(vm.categories.isNotEmpty()) {
        if (vm.categories.isEmpty()) return@LaunchedEffect
        val restored = vm.lastOpenedMovieId != null && runCatching { lastOpened.requestFocus() }.isSuccess
        if (!restored) runCatching { firstCategory.requestFocus() }
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(240.dp).fillMaxHeight().background(Panel).padding(vertical = 24.dp)) {
            Text(
                "Movies",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(Modifier.height(12.dp))
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(vm.categories, key = { it.id }) { category ->
                    val isFirst = category == vm.categories.firstOrNull()
                    ListItem(
                        selected = category == vm.selectedCategory,
                        onClick = { vm.selectCategory(category) },
                        headlineContent = { Text(category.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = if (isFirst) Modifier.focusRequester(firstCategory) else Modifier,
                    )
                }
            }
            OutlinedButton(onClick = vm::signOut, modifier = Modifier.padding(start = 24.dp, top = 12.dp)) {
                Text("Sign out")
            }
        }

        Column(Modifier.weight(1f).fillMaxHeight().padding(start = 32.dp, end = 32.dp, top = 24.dp)) {
            Text(
                vm.selectedCategory?.name ?: "",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (vm.movies.isNotEmpty()) {
                Text(
                    "${vm.movies.size} movies",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.6f),
                )
            }
            Spacer(Modifier.height(12.dp))

            val error = vm.browseError
            when {
                error != null -> Message(error) {
                    Button(onClick = {
                        val selected = vm.selectedCategory
                        if (selected == null) vm.loadCategories() else vm.selectCategory(selected)
                    }) { Text("Try again") }
                }
                vm.browseBusy -> Message("Loading…")
                vm.categories.isEmpty() -> Message("This account has no movie categories.")
                vm.movies.isEmpty() -> Message("No movies in this category.")
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(5),
                    state = gridState,
                    contentPadding = PaddingValues(top = 16.dp, bottom = 48.dp, start = 12.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(vm.movies, key = { it.streamId }) { movie ->
                        Poster(
                            movie = movie,
                            onClick = { vm.openDetails(movie) },
                            modifier = if (movie.streamId == vm.lastOpenedMovieId) {
                                Modifier.focusRequester(lastOpened)
                            } else Modifier,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Poster(movie: Movie, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Card(
            onClick = onClick,
            scale = CardDefaults.scale(focusedScale = 1.06f),
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
        ) {
            Box(Modifier.fillMaxSize().background(Color(0xFF232733)), contentAlignment = Alignment.Center) {
                // The title sits underneath so something shows when there is no artwork.
                Text(
                    movie.name,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    color = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.padding(8.dp),
                )
                if (movie.poster != null) {
                    AsyncImage(
                        model = movie.poster,
                        contentDescription = movie.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            movie.name,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Message(text: String, action: @Composable () -> Unit = {}) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(text, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
            action()
        }
    }
}
