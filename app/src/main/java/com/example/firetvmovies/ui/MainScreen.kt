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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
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
import com.example.firetvmovies.BuildConfig
import com.example.firetvmovies.HomeRow
import com.example.firetvmovies.Section
import com.example.firetvmovies.data.ConfigStore
import com.example.firetvmovies.data.Movie
import java.text.DateFormat
import java.util.Date

private val Panel = Color(0xFF161922)
private val Dim = Color.White.copy(alpha = 0.6f)

@Composable
fun MainScreen(vm: AppViewModel) {
    val selectedItem = remember { FocusRequester() }
    val lastOpened = remember { FocusRequester() }

    // Coming back from a movie: focus the poster that was opened. Otherwise: the menu.
    LaunchedEffect(Unit) {
        val restored = vm.lastOpenedKey != null && runCatching { lastOpened.requestFocus() }.isSuccess
        if (!restored) runCatching { selectedItem.requestFocus() }
    }

    Row(Modifier.fillMaxSize()) {
        Sidebar(vm, selectedItem)
        Box(Modifier.weight(1f).fillMaxHeight().padding(start = 32.dp, end = 24.dp, top = 24.dp)) {
            when (val s = vm.section) {
                Section.Home -> HomeSection(vm, vm.homeRows, lastOpened)
                Section.ShowsHome -> HomeSection(vm, vm.showHomeRows, lastOpened)
                is Section.ShowCategory -> GridSection(
                    vm, s.name, "showcat:${s.name}", vm.showsIn(s.name), lastOpened,
                    empty = "No shows in this category.", noun = "shows",
                )
                Section.Search -> SearchSection(vm, lastOpened)
                Section.Favorites -> GridSection(
                    vm, "Favourites", "favorites",
                    if (vm.showsMode) vm.favoriteShows() + vm.favoriteMovies() else vm.favoriteMovies() + vm.favoriteShows(),
                    lastOpened,
                    empty = "Nothing here yet. Open a movie or a show and choose Favourite.", noun = "titles",
                )
                is Section.CategoryView -> GridSection(
                    vm, s.name, "category:${s.name}", vm.moviesIn(s.name), lastOpened,
                    empty = "No movies in this category.",
                )
                is Section.ListView -> GridSection(
                    vm, vm.lists.firstOrNull { it.id == s.id }?.name ?: "Playlist", "playlist:${s.id}",
                    vm.moviesInList(s.id), lastOpened,
                    empty = "None of this playlist's movies are in your catalogue.",
                )
                Section.Playlists -> PlaylistsSection(vm)
                Section.Settings -> SettingsSection(vm)
            }
        }
    }
}

// ---------- Menu ----------

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Sidebar(vm: AppViewModel, selectedItem: FocusRequester) {
    Column(Modifier.width(240.dp).fillMaxHeight().background(Panel).padding(top = 24.dp)) {
        androidx.compose.foundation.Image(
            painter = androidx.compose.ui.res.painterResource(com.example.firetvmovies.R.drawable.logo),
            contentDescription = vm.config.appTitle,
            alignment = Alignment.CenterStart,
            modifier = Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(36.dp),
        )
        vm.active?.let {
            Text(
                it.name, style = MaterialTheme.typography.bodySmall, color = Dim, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            // Moving Left into the menu lands on the entry you were last on, or the selected one,
            // rather than whichever entry happens to be level with the poster.
            modifier = Modifier.focusRestorer { selectedItem },
        ) {
            val fixed = buildList {
                if (vm.active != null) {
                    add("Home" to Section.Home)
                    if (vm.shows.isNotEmpty()) add("TV Shows" to Section.ShowsHome)
                    add("Search" to Section.Search)
                    add("Favourites" to Section.Favorites)
                }
                add("Accounts" to Section.Playlists)
                add("Settings" to Section.Settings)
            }
            items(fixed, key = { "menu:${it.first}" }) { (label, target) ->
                MenuItem(label, vm.section == target, selectedItem) { vm.select(target) }
            }
            if (vm.lists.isNotEmpty() && vm.active != null && !vm.showsMode) {
                item(key = "label:playlists") {
                    Text(
                        "PLAYLISTS", style = MaterialTheme.typography.labelSmall, color = Dim,
                        modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(vm.lists, key = { "playlist:${it.id}" }) { list ->
                    val target = Section.ListView(list.id)
                    MenuItem(list.name, vm.section == target, selectedItem) { vm.select(target) }
                }
            }
            val menuCategories = if (vm.showsMode) vm.showCategories else vm.categories
            if (menuCategories.isNotEmpty()) {
                item(key = "label:categories") {
                    Text(
                        if (vm.showsMode) "TV SHOW CATEGORIES" else "CATEGORIES", style = MaterialTheme.typography.labelSmall, color = Dim,
                        modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
            }
            items(menuCategories, key = { (if (vm.showsMode) "showcat:" else "category:") + it.name }) { category ->
                val target = if (vm.showsMode) Section.ShowCategory(category.name) else Section.CategoryView(category.name)
                MenuItem(category.name, vm.section == target, selectedItem) { vm.select(target) }
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, selected: Boolean, selectedItem: FocusRequester, onClick: () -> Unit) {
    ListItem(
        selected = selected,
        onClick = onClick,
        headlineContent = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        modifier = if (selected) Modifier.focusRequester(selectedItem) else Modifier,
    )
}

// ---------- Home ----------

@Composable
private fun HomeSection(vm: AppViewModel, rows: List<HomeRow>, lastOpened: FocusRequester) {
    if (rows.isEmpty()) {
        CatalogMessage(vm, "Pick a category on the left to start browsing.")
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(rows, key = { it.id }) { row ->
            Column {
                Text(row.title, style = MaterialTheme.typography.titleMedium)
                LazyRow(
                    contentPadding = PaddingValues(start = 8.dp, end = 24.dp, top = 14.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(row.movies, key = { it.key }) { movie ->
                        Poster(vm, movie, row.id, lastOpened, Modifier.width(108.dp))
                    }
                }
            }
        }
    }
}

// ---------- Grids ----------

@Composable
private fun GridSection(
    vm: AppViewModel,
    title: String,
    rowId: String,
    movies: List<Movie>,
    lastOpened: FocusRequester,
    empty: String,
    noun: String = "movies",
) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (movies.isNotEmpty()) Text("${movies.size} $noun", style = MaterialTheme.typography.bodySmall, color = Dim)
            }
            if (movies.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 16.dp, end = 12.dp)) {
                    for (sort in com.example.firetvmovies.GridSort.entries) {
                        val padding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        if (sort == vm.gridSort) {
                            androidx.tv.material3.Button(onClick = { vm.sortGrids(sort) }, contentPadding = padding) {
                                Text(sort.label, style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            androidx.tv.material3.OutlinedButton(onClick = { vm.sortGrids(sort) }, contentPadding = padding) {
                                Text(sort.label, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        val sorted = remember(movies, vm.gridSort) { vm.gridSort.apply(movies) }
        if (movies.isEmpty()) CatalogMessage(vm, empty) else MovieGrid(vm, rowId, sorted, lastOpened)
    }
}

@Composable
private fun MovieGrid(vm: AppViewModel, rowId: String, movies: List<Movie>, lastOpened: FocusRequester) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(vm.config.posterColumns),
        contentPadding = PaddingValues(top = 16.dp, bottom = 48.dp, start = 12.dp, end = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(movies, key = { it.key }) { movie -> Poster(vm, movie, rowId, lastOpened) }
    }
}

@Composable
private fun Poster(vm: AppViewModel, movie: Movie, rowId: String, lastOpened: FocusRequester, modifier: Modifier = Modifier) {
    val isLastOpened = vm.lastOpenedKey == "$rowId:${movie.key}"
    val progress = vm.progressOf(movie)
    Column(if (isLastOpened) modifier.focusRequester(lastOpened) else modifier) {
        Card(
            onClick = { vm.openDetails(movie, rowId) },
            scale = CardDefaults.scale(focusedScale = 1.06f),
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
        ) {
            Box(Modifier.fillMaxSize().background(Color(0xFF232733)), contentAlignment = Alignment.Center) {
                // The title sits underneath so something shows when there is no artwork.
                Text(
                    movie.name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                    color = Dim, modifier = Modifier.padding(8.dp),
                )
                if (movie.poster != null) {
                    AsyncImage(
                        model = movie.poster, contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                }
                val badge = when {
                    vm.isWatched(movie) -> "✓"
                    vm.isFavorite(movie) -> "♥"
                    else -> null
                }
                if (badge != null) {
                    Text(
                        badge, style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                            .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                if (progress != null) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = 0.6f))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(progress.fraction).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(movie.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// ---------- Search ----------

@Composable
private fun SearchSection(vm: AppViewModel, lastOpened: FocusRequester) {
    val focus = LocalFocusManager.current
    val accent = MaterialTheme.colorScheme.primary
    var field by remember { mutableStateOf(TextFieldValue(vm.query, TextRange(vm.query.length))) }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = field,
            onValueChange = {
                field = it
                if (it.text != vm.query) vm.search(it.text)
            },
            label = {
                androidx.compose.material3.Text(
                    "Search ${vm.filmCount} movies" + if (vm.shows.isEmpty()) "" else " and ${vm.shows.size} shows",
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Search),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                focusedBorderColor = accent, focusedLabelColor = accent, cursorColor = accent,
                unfocusedBorderColor = Color.White.copy(alpha = 0.4f), unfocusedLabelColor = Dim,
            ),
            // Text boxes swallow the remote's arrow keys, so hand focus on by hand:
            // Down goes to the results, Left (at the start of the text) goes to the menu.
            modifier = Modifier.fillMaxWidth(0.7f).onPreviewKeyEvent { event ->
                val direction = when {
                    event.key == Key.DirectionDown -> FocusDirection.Down
                    event.key == Key.DirectionLeft && field.selection.start == 0 -> FocusDirection.Left
                    else -> null
                }
                if (direction == null) false
                else {
                    if (event.type == KeyEventType.KeyDown) focus.moveFocus(direction)
                    true
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        when {
            vm.query.isBlank() -> CatalogMessage(vm, "Type part of a title.")
            vm.searchResults.isEmpty() -> CatalogMessage(vm, "No titles match \"${vm.query.trim()}\".")
            else -> MovieGrid(vm, "search", vm.searchResults, lastOpened)
        }
    }
}

// ---------- Playlists ----------

@Composable
private fun PlaylistsSection(vm: AppViewModel) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Text("Accounts", style = MaterialTheme.typography.titleLarge)
            Text(
                "Provider accounts from the config file, plus any account typed in on this device.",
                style = MaterialTheme.typography.bodySmall, color = Dim,
            )
            Spacer(Modifier.height(8.dp))
        }
        if (vm.playlists.isEmpty()) {
            item { Text("No accounts yet.", color = Dim) }
        }
        items(vm.playlists, key = { it.id }) { p ->
            val state = when {
                vm.active?.id == p.id -> "In use"
                vm.hasPassword(p) -> "Ready"
                else -> "Needs password"
            }
            ListItem(
                selected = vm.active?.id == p.id,
                onClick = { vm.choosePlaylist(p) },
                headlineContent = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    Text("${p.username} at ${p.server}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                trailingContent = { Text(state) },
                modifier = Modifier.fillMaxWidth(0.9f),
            )
        }
        item {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = vm::addDeviceAccount) {
                    Text(if (vm.playlists.any { !it.fromConfig }) "Replace this device's account" else "Add an account on this device")
                }
                vm.active?.let { active ->
                    OutlinedButton(onClick = { vm.forget(active) }) {
                        Text(if (active.fromConfig) "Forget the password in use" else "Remove this device's account")
                    }
                }
            }
        }
    }
}

// ---------- Settings ----------

@Composable
private fun SettingsSection(vm: AppViewModel) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
        }
        item {
            Text("App", style = MaterialTheme.typography.titleMedium)
            val newer = vm.update?.takeIf { it.isNewer }
            Text(
                if (newer != null) "Version ${newer.versionName} is available. You have ${BuildConfig.VERSION_NAME}."
                else "Version ${BuildConfig.VERSION_NAME}",
                color = Dim,
            )
            vm.updateStatus?.let { Text(it, color = Dim) }
            Spacer(Modifier.height(8.dp))
            if (newer != null) {
                Button(onClick = vm::installUpdate, enabled = !vm.updateBusy) { Text("Update to ${newer.versionName}") }
            } else {
                Button(onClick = { vm.checkForUpdate() }, enabled = !vm.updateBusy) { Text("Check for updates") }
            }
            Spacer(Modifier.height(16.dp))
        }
        item {
            Text("Config file", style = MaterialTheme.typography.titleMedium)
            Text(vm.configStatus, color = Dim)
            Text(ConfigStore.remoteUrl, style = MaterialTheme.typography.bodySmall, color = Dim)
            vm.configError?.let { Text(it, color = Color(0xFFFF8A80)) }
            Spacer(Modifier.height(8.dp))
            Button(onClick = vm::reloadConfig, enabled = !vm.configBusy) {
                Text(if (vm.configBusy) "Checking…" else "Reload config now")
            }
            Spacer(Modifier.height(16.dp))
        }
        item {
            Text("Catalogue", style = MaterialTheme.typography.titleMedium)
            val updated = if (vm.catalogUpdatedAt > 0) {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(vm.catalogUpdatedAt))
            } else "never"
            Text("${vm.filmCount} movies in ${vm.categories.size} categories. Last updated: $updated.", color = Dim)
            if (vm.shows.isNotEmpty()) {
                Text("${vm.shows.size} TV shows in ${vm.showCategories.size} categories.", color = Dim)
            }
            if (vm.filmCount < vm.movies.size) {
                Text("${vm.movies.size - vm.filmCount} extra copies are grouped under their movie.", color = Dim)
            }
            Text(
                "Hidden by the config: ${vm.hiddenCategoryCount} categories, ${vm.hiddenMovieCount} movies.",
                color = Dim,
            )
            vm.loadError?.let { Text(it, color = Color(0xFFFF8A80)) }
            Spacer(Modifier.height(8.dp))
            Button(onClick = vm::refreshCatalog, enabled = vm.active != null && !vm.refreshing) {
                Text(if (vm.refreshing) "Updating…" else "Update catalogue now")
            }
            Spacer(Modifier.height(16.dp))
        }
        item {
            Text("Ask AI", style = MaterialTheme.typography.titleMedium)
            var typed by remember { mutableStateOf("") }
            val hint = vm.aiKeyHint
            Text(
                if (hint != null) "OpenRouter key saved (ends $hint). Model: ${vm.config.aiModel}."
                else "Paste an OpenRouter key to turn on the Ask AI button on each movie's page. " +
                    "It stays on this device. Model: ${vm.config.aiModel}.",
                color = Dim,
            )
            Spacer(Modifier.height(8.dp))
            val focus = LocalFocusManager.current
            Field(
                label = "OpenRouter key, or the passphrase for the keys on GitHub",
                value = typed, onChange = { typed = it }, hidden = true,
                modifier = Modifier.width(520.dp),
                onNext = { focus.moveFocus(FocusDirection.Down) },
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { vm.saveAiKey(typed); typed = "" }, enabled = typed.isNotBlank()) { Text("Save key") }
                Button(
                    onClick = { vm.pullSecrets(typed); typed = "" },
                    enabled = !vm.aiPullBusy && (typed.isNotBlank() || vm.aiHasPassphrase),
                ) { Text(if (vm.aiPullBusy) "Pulling…" else "Pull key from GitHub") }
                if (hint != null) Button(onClick = { vm.saveAiKey("") }) { Text("Remove key") }
            }
            vm.aiPullStatus?.let { Text(it, color = Dim) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** A centred message that reflects loading and errors before falling back to [idle]. */
@Composable
private fun CatalogMessage(vm: AppViewModel, idle: String) {
    val error = vm.loadError
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when {
                vm.loading || (vm.refreshing && vm.movies.isEmpty()) ->
                    Text("Loading your catalogue…", color = Color.White.copy(alpha = 0.8f))
                error != null && vm.movies.isEmpty() -> {
                    Text(error, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
                    Button(onClick = vm::refreshCatalog) { Text("Try again") }
                }
                vm.active == null -> Text("Choose an account to start.", color = Color.White.copy(alpha = 0.8f))
                else -> Text(idle, color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center)
            }
        }
    }
}
