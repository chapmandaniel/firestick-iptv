package com.example.firetvmovies

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.firetvmovies.data.Accounts
import com.example.firetvmovies.data.AiClient
import com.example.firetvmovies.data.AiException
import com.example.firetvmovies.data.SecretBox
import com.example.firetvmovies.data.XtreamException
import com.example.firetvmovies.data.AiKeyStore
import com.example.firetvmovies.data.AiVerdict
import com.example.firetvmovies.data.AppConfig
import com.example.firetvmovies.data.CatalogCache
import com.example.firetvmovies.data.Category
import com.example.firetvmovies.data.CategoryRules
import com.example.firetvmovies.data.ConfigException
import com.example.firetvmovies.data.ConfigParser
import com.example.firetvmovies.data.ConfigStore
import com.example.firetvmovies.data.Credentials
import com.example.firetvmovies.data.DisplayCategory
import com.example.firetvmovies.data.Library
import com.example.firetvmovies.data.Movie
import com.example.firetvmovies.data.MovieDetails
import com.example.firetvmovies.data.MovieListDef
import com.example.firetvmovies.data.NameMatcher
import com.example.firetvmovies.data.Playlist
import com.example.firetvmovies.data.Progress
import com.example.firetvmovies.data.TitleCleaner
import com.example.firetvmovies.data.Episode
import com.example.firetvmovies.data.ShowDetails
import com.example.firetvmovies.data.ShowProgress
import com.example.firetvmovies.data.TitleMatcher
import com.example.firetvmovies.data.Trailers
import com.example.firetvmovies.data.UpdateInfo
import com.example.firetvmovies.data.Updater
import com.example.firetvmovies.data.VersionGroups
import com.example.firetvmovies.data.XtreamClient
import com.example.firetvmovies.data.XtreamUrls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

sealed interface Screen {
    /** Typing in an account on the device. */
    data object Login : Screen
    /** Entering the password for a playlist that comes from the config file. */
    data class Password(val playlist: Playlist) : Screen
    data object Main : Screen
    data class Details(val movie: Movie) : Screen
    /** A TV show's page, with its seasons and episodes. */
    data class Show(val movie: Movie) : Screen
    /** Playing a movie, or one episode of the show in [movie]. */
    data class Player(val movie: Movie, val url: String, val startAt: Long, val episode: Episode? = null) : Screen
    /** A trailer playing inside the app. */
    data class Trailer(val movie: Movie, val videoId: String) : Screen
}

sealed interface Section {
    data object Home : Section
    data object Search : Section
    data object Favorites : Section
    data class CategoryView(val name: String) : Section
    /** A curated playlist from config/lists/. */
    data class ListView(val id: String) : Section
    /** The front page of the TV shows side of the app. */
    data object ShowsHome : Section
    data class ShowCategory(val name: String) : Section
    data object Playlists : Section
    data object Settings : Section
}

/** The orders a grid of posters can be put in from its header. */
enum class GridSort(val label: String) {
    Default("Default"), Name("A–Z"), Newest("Newest"), Rating("Top rated");

    fun apply(list: List<Movie>): List<Movie> = when (this) {
        Default -> list
        Name -> list.sortedBy { it.name.lowercase() }
        Newest -> list.sortedByDescending { it.added }
        // Titles without a rating go last, in the order they had.
        Rating -> list.sortedByDescending { it.rating?.toDoubleOrNull() ?: -1.0 }
    }
}

data class HomeRow(val id: String, val title: String, val movies: List<Movie>)

/** One of the provider's copies of a film, with what tells it apart from the others. */
data class Version(val movie: Movie, val originalName: String, val category: String)

/** A curated playlist with the movies from the current catalogue that belong to it. */
data class MovieList(val id: String, val name: String, val movies: List<Movie>)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val accounts = Accounts(app)
    private val configStore = ConfigStore(app)
    private val client = XtreamClient()

    // Config
    var config by mutableStateOf(AppConfig())
        private set
    var configStatus by mutableStateOf("")
        private set
    var configError by mutableStateOf<String?>(null)
        private set
    var configBusy by mutableStateOf(false)
        private set

    // Accounts
    var playlists by mutableStateOf<List<Playlist>>(emptyList())
        private set
    var active by mutableStateOf<Playlist?>(null)
        private set

    // Navigation
    var screen by mutableStateOf<Screen>(Screen.Main)
        private set
    var section by mutableStateOf<Section>(Section.Home)
        private set
    /** Which poster was opened last ("row:id"), so focus can return to it. */
    var lastOpenedKey by mutableStateOf<String?>(null)
        private set

    // Sign-in forms
    var loginBusy by mutableStateOf(false)
        private set
    var loginError by mutableStateOf<String?>(null)
        private set

    // Catalogue
    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var catalogUpdatedAt by mutableStateOf(0L)
        private set
    var movies by mutableStateOf<List<Movie>>(emptyList())
        private set
    var categories by mutableStateOf<List<DisplayCategory>>(emptyList())
        private set
    var homeRows by mutableStateOf<List<HomeRow>>(emptyList())
        private set
    /** Curated playlists, in the order the config lists them. */
    var lists by mutableStateOf<List<MovieList>>(emptyList())
        private set
    /** How much the config is hiding, shown under Settings so rules can be checked. */
    var hiddenCategoryCount by mutableStateOf(0)
        private set
    var hiddenMovieCount by mutableStateOf(0)
        private set

    // Per-playlist personal data
    var favorites by mutableStateOf<Set<Int>>(emptySet())
        private set
    var watched by mutableStateOf<Set<Int>>(emptySet())
        private set
    var progress by mutableStateOf<Map<Int, Progress>>(emptyMap())
        private set

    // TV shows
    var shows by mutableStateOf<List<Movie>>(emptyList())
        private set
    var showCategories by mutableStateOf<List<DisplayCategory>>(emptyList())
        private set
    var showHomeRows by mutableStateOf<List<HomeRow>>(emptyList())
        private set
    /** True while the menu lists TV show categories in place of the movie ones. */
    var showsMode by mutableStateOf(false)
        private set
    var showFavorites by mutableStateOf<Set<Int>>(emptySet())
        private set
    var showProgress by mutableStateOf<Map<Int, ShowProgress>>(emptyMap())
        private set
    var watchedEpisodes by mutableStateOf<Set<Int>>(emptySet())
        private set
    /** The seasons and episodes of the show whose page is open. */
    var show by mutableStateOf<ShowDetails?>(null)
        private set
    var showBusy by mutableStateOf(false)
        private set
    var showError by mutableStateOf<String?>(null)
        private set
    private var rawShowCategories: List<Category> = emptyList()
    private var rawShows: List<Movie> = emptyList()
    private var showById: Map<Int, Movie> = emptyMap()
    private var showOriginalNames: Map<Int, String> = emptyMap()
    private val showCategoryMovies = HashMap<String, List<Movie>>()
    private var showsJob: Job? = null

    // Search
    var query by mutableStateOf("")
        private set
    var searchResults by mutableStateOf<List<Movie>>(emptyList())
        private set

    // Details
    var details by mutableStateOf<MovieDetails?>(null)
        private set
    var detailsBusy by mutableStateOf(false)
        private set

    // Ask AI
    private val aiKeys = AiKeyStore(app)
    private val aiAnswers = HashMap<String, AiVerdict>()
    private var aiJob: Job? = null
    /** The end of the saved OpenRouter key, enough to recognise it; null when there is none. */
    var aiKeyHint by mutableStateOf(keyHint(aiKeys.key()))
        private set
    var aiVerdict by mutableStateOf<AiVerdict?>(null)
        private set
    var aiBusy by mutableStateOf(false)
        private set
    var aiError by mutableStateOf<String?>(null)
        private set

    // App updates
    /** The newest published build, once it has been looked up. */
    var update by mutableStateOf<UpdateInfo?>(null)
        private set
    var updateBusy by mutableStateOf(false)
        private set
    var updateStatus by mutableStateOf<String?>(null)
        private set

    private var rawCategories: List<Category> = emptyList()
    private var rawMovies: List<Movie> = emptyList()
    private var byId: Map<Int, Movie> = emptyMap()
    /** Which film each catalogue entry is a copy of, and how well it suits being the one shown. */
    private var groupOf: Map<Int, String> = emptyMap()
    private var groupMembers: Map<String, List<Movie>> = emptyMap()
    private var rankOf: Map<Int, Int> = emptyMap()
    private var originalNames: Map<Int, String> = emptyMap()
    /** The film whose page is open; playing another copy of it must come back to the same page. */
    private var detailsMovie: Movie? = null
    /** How many films the catalogue holds once copies are counted once. */
    var filmCount by mutableStateOf(0)
        private set
    private val categoryMovies = HashMap<String, List<Movie>>()
    private var library: Library? = null
    private var catalogJob: Job? = null
    private var detailsJob: Job? = null
    private var searchJob: Job? = null
    private var listDefs: Map<String, MovieListDef> = emptyMap()
    private var listsJob: Job? = null
    private var listFetchJob: Job? = null

    init {
        val (local, source) = configStore.local()
        config = local
        configStatus = "Using the $source"
        rebuildPlaylists()
        loadLists()

        val start = playlists.firstOrNull { it.id == accounts.activeId && hasPassword(it) }
            ?: playlists.firstOrNull { hasPassword(it) }
        when {
            start != null -> activate(start)
            playlists.isNotEmpty() -> section = Section.Playlists
            else -> screen = Screen.Login
        }
        reloadConfig()
        checkForUpdate(quiet = true)
    }

    // ---------- Ask AI ----------

    private fun keyHint(key: String?): String? = key?.let { "…" + it.takeLast(4) }

    /** Saves the OpenRouter key on this device; a blank one removes it. */
    fun saveAiKey(key: String) {
        aiKeys.save(key)
        aiKeyHint = keyHint(aiKeys.key())
        aiError = null
    }

    var aiPullBusy by mutableStateOf(false)
        private set
    var aiPullStatus by mutableStateOf<String?>(null)
        private set
    /** True once a passphrase has opened the keys, so pulling again needs nothing typed. */
    var aiHasPassphrase by mutableStateOf(aiKeys.passphrase() != null)
        private set

    /**
     * Fetches the encrypted keys from the repository and opens them with the passphrase: the one
     * typed now, or the one that worked before.
     */
    fun pullSecrets(typed: String) {
        if (aiPullBusy) return
        val passphrase = typed.trim().ifEmpty { aiKeys.passphrase().orEmpty() }
        if (passphrase.isEmpty()) {
            aiPullStatus = "Type the passphrase first."
            return
        }
        aiPullBusy = true
        aiPullStatus = "Fetching…"
        viewModelScope.launch {
            try {
                val text = client.text(ConfigStore.secretsUrl())
                val secrets = withContext(Dispatchers.Default) { SecretBox.open(text, passphrase) }
                val key = secrets["openrouter"]?.takeIf { it.isNotBlank() }
                    ?: throw AiException("The keys file has no OpenRouter key in it")
                aiKeys.savePassphrase(passphrase)
                aiHasPassphrase = true
                saveAiKey(key)
                aiPullStatus = "Key pulled from GitHub and saved."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                aiPullStatus = if (e is XtreamException && "404" in (e.message ?: "")) {
                    "No encrypted keys are published yet. Run \"Publish encrypted keys\" on GitHub first."
                } else e.message ?: "The keys couldn't be pulled."
            } finally {
                aiPullBusy = false
            }
        }
    }

    /** Looks up the review scores and consensus for the film whose page is open. */
    fun askAi(movie: Movie) {
        if (aiBusy) return
        val key = aiKeys.key()
        if (key == null) {
            aiError = "Add your OpenRouter key under Settings → Ask AI first."
            return
        }
        // The provider's own title still has the year that clean-up removes from the name on screen.
        val year = yearOf(movie)
        val cacheKey = "${config.aiModel}|" + if (movie.isSeries) movie.key else (groupOf[movie.streamId] ?: movie.streamId)
        aiAnswers[cacheKey]?.let { aiVerdict = it; aiError = null; return }
        aiBusy = true
        aiError = null
        aiJob = viewModelScope.launch {
            try {
                val verdict = AiClient.ask(key, config.aiModel, config.aiWebSearch, movie.name, year, movie.isSeries)
                aiAnswers[cacheKey] = verdict
                aiVerdict = verdict
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                aiError = e.message ?: "The AI couldn't be asked."
            } finally {
                aiBusy = false
            }
        }
    }

    /** The year a film or show came out: from its page when that says, else from the provider's title. */
    private fun yearOf(movie: Movie): String? {
        val date = if (movie.isSeries) show?.releaseDate else details?.releaseDate
        val names = if (movie.isSeries) showOriginalNames else originalNames
        return date?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
            ?: TitleMatcher.key(names[movie.streamId] ?: movie.name).year?.toString()
    }

    private fun trailerOf(movie: Movie): String? =
        if (movie.isSeries) show?.trailer else details?.trailer?.takeIf { movie.streamId == detailsMovie?.streamId }

    private fun pageFor(movie: Movie): Screen = if (movie.isSeries) Screen.Show(movie) else Screen.Details(movie)

    // ---------- Sorting ----------

    /** The order chosen for poster grids; kept while the app is open. */
    var gridSort by mutableStateOf(GridSort.Default)
        private set

    fun sortGrids(by: GridSort) {
        gridSort = by
    }

    // ---------- Repeat ----------

    /** When on, a movie starts again each time it ends. Stays on until turned off or the app closes. */
    var repeat by mutableStateOf(false)
        private set

    fun toggleRepeat() {
        repeat = !repeat
    }

    // ---------- Trailer ----------

    var trailerError by mutableStateOf<String?>(null)
        private set

    /**
     * Opens the trailer in the device's YouTube app, which plays it reliably. Only a device with
     * nothing that can open YouTube falls back to the player built into this app.
     */
    fun watchTrailer(movie: Movie) {
        if (openTrailerInYouTube(movie)) return
        val id = trailerOf(movie) ?: return
        trailerError = null
        screen = Screen.Trailer(movie, id)
    }

    /** Opens the film's trailer in the device's YouTube app, or failing that in whatever opens web links. */
    fun openTrailerInYouTube(movie: Movie): Boolean {
        val uri = android.net.Uri.parse(Trailers.url(trailerOf(movie), movie.name, yearOf(movie)))
        val app = getApplication<Application>()
        // Fire TV's YouTube app first, then Android TV's and the phone one, then anything that takes the link.
        for (pkg in listOf("com.amazon.firetv.youtube", "com.google.android.youtube.tv", "com.google.android.youtube", null)) {
            try {
                app.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
                        .setPackage(pkg)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                trailerError = null
                return true
            } catch (e: android.content.ActivityNotFoundException) {
                // Try the next one.
            } catch (e: SecurityException) {
                // Try the next one.
            }
        }
        trailerError = "No app on this device can open YouTube. Install the YouTube app to watch trailers."
        return false
    }

    // ---------- App updates ----------

    /** Looks up the newest published build. When quiet, a failure says nothing: it isn't what the viewer asked for. */
    fun checkForUpdate(quiet: Boolean = false) {
        if (updateBusy) return
        updateBusy = true
        if (!quiet) updateStatus = "Checking…"
        viewModelScope.launch {
            try {
                val info = Updater.parse(client.text(Updater.infoUrl), Updater.infoUrl)
                update = info
                if (!quiet) updateStatus = if (info.isNewer) null else "This is the newest version."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!quiet) updateStatus = "Couldn't check for updates (${e.message})."
            } finally {
                updateBusy = false
            }
        }
    }

    /** Downloads the newer build and opens the system installer on it. */
    fun installUpdate() {
        val info = update?.takeIf { it.isNewer } ?: return
        if (updateBusy) return
        val app = getApplication<Application>()
        if (!Updater.canInstall(app)) {
            val opened = Updater.openInstallPermission(app)
            updateStatus = (if (opened) "Turn on installs for this app, come back, then press Update again."
            else "Installs from this app are turned off. On the Fire TV go to Settings → My Fire TV → " +
                "Developer options → Install unknown apps, turn this app on, then press Update again.")
            return
        }
        updateBusy = true
        updateStatus = "Downloading…"
        viewModelScope.launch {
            try {
                val file = Updater.download(app, info) { done ->
                    updateStatus = "Downloading… ${(done * 100).toInt()}%"
                }
                Updater.install(app, file)
                updateStatus = "Confirm the install on screen. The app closes while it updates; open it again afterwards."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateStatus = e.message ?: "The update failed."
            } finally {
                updateBusy = false
            }
        }
    }

    // ---------- Config ----------

    fun reloadConfig() {
        if (configBusy) return
        configBusy = true
        viewModelScope.launch {
            try {
                val text = client.text(ConfigStore.remoteUrl)
                val fresh = configStore.accept(text)
                configError = null
                configStatus = "Loaded from GitHub at ${timeNow()}"
                if (fresh != config) applyConfig(fresh) else loadLists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConfigException) {
                configError = e.message
            } catch (e: Exception) {
                configError = "Couldn't download the config (${e.message}). $configStatus."
            } finally {
                configBusy = false
            }
        }
    }

    private fun applyConfig(fresh: AppConfig) {
        config = fresh
        rebuildPlaylists()
        loadLists()
        val current = active
        if (current != null && playlists.none { it.id == current.id }) {
            // The active playlist was removed from the config.
            val next = playlists.firstOrNull { hasPassword(it) }
            if (next != null) activate(next) else deactivate()
        } else {
            // A config playlist may have changed its server or username.
            active = playlists.firstOrNull { it.id == current?.id }
            rebuildCatalogView()
        }
    }

    /** Reads the curated playlists the config names: saved copies first, then fresh ones from GitHub. */
    private fun loadLists() {
        val ids = config.lists
        listDefs = ids.mapNotNull { id -> configStore.localList(id)?.let { id to it } }.toMap()
        rebuildLists()
        listFetchJob?.cancel()
        if (ids.isEmpty()) return
        listFetchJob = viewModelScope.launch {
            var changed = false
            for (id in ids) {
                try {
                    val def = configStore.acceptList(id, client.text(ConfigStore.listUrl(id)))
                    if (listDefs[id] != def) {
                        listDefs = listDefs + (id to def)
                        changed = true
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ConfigException) {
                    configError = e.message
                } catch (e: Exception) {
                    if (id !in listDefs) configError = "Couldn't download the playlist \"$id\" (${e.message})."
                }
            }
            if (changed) rebuildLists()
        }
    }

    /** Works out which catalogue movies belong to each curated playlist. */
    private fun rebuildLists() {
        listsJob?.cancel()
        val defs = config.lists.mapNotNull { listDefs[it] }
        val all = movies
        if (defs.isEmpty()) {
            lists = emptyList()
            rebuildHome()
            return
        }
        // Playlists match against the provider's own titles, before clean-up removes the year.
        val originalNames = originalNames
        listsJob = viewModelScope.launch {
            lists = withContext(Dispatchers.Default) {
                val keys = all.map { TitleMatcher.key(originalNames[it.streamId] ?: it.name) }
                defs.map { def ->
                    val matcher = TitleMatcher(def.titles)
                    val found = ArrayList<Pair<Movie, Int>>()
                    if (!matcher.isEmpty) {
                        all.forEachIndexed { i, movie ->
                            val position = matcher.matchIndex(keys[i])
                            if (position >= 0) found += movie to position
                        }
                    }
                    MovieList(
                        def.id, def.name,
                        when (def.sort.lowercase()) {
                            "added" -> found.sortedByDescending { it.first.added }
                            "provider" -> found
                            "listed" -> found.sortedWith(compareBy({ it.second }, { it.first.name.lowercase() }))
                            else -> found.sortedBy { it.first.name.lowercase() }
                        }.map { it.first }.let { collapse(it) },
                    )
                }
            }
            val s = section
            if (s is Section.ListView && lists.none { it.id == s.id }) section = Section.Home
            rebuildHome()
        }
    }

    fun moviesInList(id: String): List<Movie> = lists.firstOrNull { it.id == id }?.movies ?: emptyList()

    private fun rebuildPlaylists() {
        val fromConfig = config.playlists.map {
            Playlist(it.id, it.name, XtreamUrls.normalizeServer(it.server), it.username, fromConfig = true)
        }
        playlists = listOfNotNull(accounts.devicePlaylist()) + fromConfig.filter { it.id != Accounts.DEVICE_ID }
    }

    // ---------- Accounts ----------

    fun hasPassword(p: Playlist): Boolean = accounts.password(p.id) != null

    private fun credentials(p: Playlist? = active): Credentials? {
        val playlist = p ?: return null
        val password = accounts.password(playlist.id) ?: return null
        return Credentials(playlist.server, playlist.username, password)
    }

    /** Signs in with an account typed on the device. */
    fun login(server: String, username: String, password: String) {
        if (loginBusy) return
        if (server.isBlank() || username.isBlank() || password.isBlank()) {
            loginError = "Fill in all three fields"
            return
        }
        val c = Credentials(XtreamUrls.normalizeServer(server), username.trim(), password.trim())
        checkLogin(c) {
            accounts.saveDevice(c)
            CatalogCache(getApplication(), Accounts.DEVICE_ID).clear()
            rebuildPlaylists()
            playlists.firstOrNull { it.id == Accounts.DEVICE_ID }?.let { activate(it) }
        }
    }

    /** Saves the password for a playlist from the config file, after checking it works. */
    fun submitPassword(playlist: Playlist, password: String) {
        if (loginBusy) return
        if (password.isBlank()) {
            loginError = "Enter the password"
            return
        }
        val c = Credentials(playlist.server, playlist.username, password.trim())
        checkLogin(c) {
            accounts.savePassword(playlist.id, c.password)
            activate(playlist)
        }
    }

    private fun checkLogin(c: Credentials, onSuccess: () -> Unit) {
        loginBusy = true
        loginError = null
        viewModelScope.launch {
            try {
                client.login(c)
                onSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loginError = e.message ?: "Sign-in failed"
            } finally {
                loginBusy = false
            }
        }
    }

    fun choosePlaylist(p: Playlist) {
        loginError = null
        if (hasPassword(p)) activate(p) else screen = Screen.Password(p)
    }

    fun addDeviceAccount() {
        loginError = null
        screen = Screen.Login
    }

    /** Removes the saved password (and, for the device's own account, the account itself). */
    fun forget(p: Playlist) {
        if (p.id == Accounts.DEVICE_ID) accounts.removeDevice() else accounts.forgetPassword(p.id)
        CatalogCache(getApplication(), p.id).clear()
        CatalogCache(getApplication(), p.id, "shows_").clear()
        rebuildPlaylists()
        if (active?.id == p.id) {
            val next = playlists.firstOrNull { hasPassword(it) }
            if (next != null) activate(next) else deactivate()
        }
    }

    private fun activate(p: Playlist) {
        catalogJob?.cancel()
        active = p
        accounts.activeId = p.id
        val lib = Library(getApplication(), p.id)
        library = lib
        favorites = lib.favorites()
        watched = lib.watched()
        progress = lib.progress()
        showFavorites = lib.showFavorites()
        showProgress = lib.showProgress()
        watchedEpisodes = lib.watchedEpisodes()
        showsMode = false
        clearCatalog()
        query = ""
        searchResults = emptyList()
        lastOpenedKey = null
        section = Section.Home
        screen = Screen.Main
        loadCatalog(force = false)
        loadShows(force = false)
    }

    private fun deactivate() {
        catalogJob?.cancel()
        showsJob?.cancel()
        active = null
        library = null
        clearCatalog()
        if (playlists.isEmpty()) screen = Screen.Login
        else {
            section = Section.Playlists
            screen = Screen.Main
        }
    }

    // ---------- Catalogue ----------

    private fun clearCatalog() {
        rawCategories = emptyList()
        rawMovies = emptyList()
        rawShowCategories = emptyList()
        rawShows = emptyList()
        catalogUpdatedAt = 0
        loadError = null
        loading = false
        refreshing = false
        rebuildCatalogView()
    }

    fun refreshCatalog() {
        loadCatalog(force = true)
        loadShows(force = true)
    }

    /**
     * Loads the account's TV shows beside its movies. An account without any, or a server that
     * fails here, only means the TV Shows entry stays out of the menu.
     */
    private fun loadShows(force: Boolean) {
        val playlist = active ?: return
        val c = credentials(playlist) ?: return
        showsJob?.cancel()
        showsJob = viewModelScope.launch {
            val cache = CatalogCache(getApplication(), playlist.id, "shows_")
            if (rawShows.isEmpty()) {
                val cached = withContext(Dispatchers.IO) { cache.load() }
                if (cached != null && cached.second.isNotEmpty()) {
                    rawShowCategories = cached.first
                    rawShows = cached.second
                    rebuildShows()
                }
            }
            val ageHours = (System.currentTimeMillis() - cache.savedAt()) / 3_600_000.0
            if (!force && rawShows.isNotEmpty() && ageHours < config.catalogRefreshHours) return@launch
            try {
                val freshCategories = client.showCategories(c)
                val fresh = client.allShows(c).filter { it.isSeries }
                rawShowCategories = freshCategories
                rawShows = fresh
                rebuildShows()
                withContext(Dispatchers.IO) { cache.save(freshCategories, fresh) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The shows already on screen, if any, stay.
            }
        }
    }

    /** Applies the same category and title rules to the shows as to the movies. */
    private fun rebuildShows() {
        val shown = CategoryRules.apply(rawShowCategories, config)
        val hiddenIds = rawShowCategories.mapTo(HashSet()) { it.id } - shown.flatMapTo(HashSet()) { it.ids }
        val cleaner = TitleCleaner(config.titleCleanup)
        val hiddenTitles = NameMatcher(config.hideTitles)
        val cleaned = rawShows.mapNotNull { m ->
            if (m.categoryId in hiddenIds) return@mapNotNull null
            if (!hiddenTitles.isEmpty && hiddenTitles.matches(m.name)) return@mapNotNull null
            val name = cleaner.clean(m.name)
            if (name == m.name) m else m.copy(name = name)
        }
        val used = cleaned.mapNotNullTo(HashSet()) { it.categoryId }
        shows = cleaned
        showById = cleaned.associateBy { it.streamId }
        showOriginalNames = rawShows.associate { it.streamId to it.name }
        showCategories = shown.filter { c -> c.ids.any { it in used } }
        showCategoryMovies.clear()
        val s = section
        if (s is Section.ShowCategory && showCategories.none { it.name == s.name }) section = Section.ShowsHome
        if (cleaned.isEmpty() && showsMode) {
            showsMode = false
            if (section == Section.ShowsHome) section = Section.Home
        }
        rebuildShowHome()
        if (query.isNotBlank()) runSearch(immediate = true)
    }

    fun showsIn(categoryName: String): List<Movie> = showCategoryMovies.getOrPut(categoryName) {
        val ids = showCategories.firstOrNull { it.name == categoryName }?.ids ?: return@getOrPut emptyList()
        shows.filter { it.categoryId in ids }
    }

    fun favoriteShows(): List<Movie> = showFavorites.mapNotNull { showById[it] }

    private fun rebuildShowHome() {
        val limit = config.rowLimit
        val rows = ArrayList<HomeRow>()
        rows += HomeRow(
            "shows-continue", "Continue Watching",
            showProgress.entries.sortedByDescending { it.value.updatedAt }.mapNotNull { showById[it.key] }.take(limit),
        )
        rows += HomeRow("shows-favorites", "Favourite Shows", favoriteShows().take(limit))
        if (shows.any { it.added > 0 }) {
            rows += HomeRow("shows-recent", "Recently Updated", shows.sortedByDescending { it.added }.take(limit))
        }
        for (category in showCategories.take(12)) {
            rows += HomeRow("showcat:${category.name}", category.name, showsIn(category.name).take(limit))
        }
        showHomeRows = rows.filter { it.movies.isNotEmpty() }
    }

    private fun loadCatalog(force: Boolean) {
        val playlist = active ?: return
        val c = credentials(playlist) ?: return
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            val cache = CatalogCache(getApplication(), playlist.id)
            loadError = null
            if (rawMovies.isEmpty()) {
                loading = true
                val cached = withContext(Dispatchers.IO) { cache.load() }
                if (cached != null && cached.second.isNotEmpty()) {
                    rawCategories = cached.first
                    rawMovies = cached.second
                    catalogUpdatedAt = cache.savedAt()
                    rebuildCatalogView()
                    loading = false
                }
            }
            val ageHours = (System.currentTimeMillis() - catalogUpdatedAt) / 3_600_000.0
            if (!force && rawMovies.isNotEmpty() && ageHours < config.catalogRefreshHours) return@launch

            refreshing = true
            try {
                val freshCategories = client.categories(c)
                val freshMovies = client.allMovies(c)
                rawCategories = freshCategories
                rawMovies = freshMovies
                catalogUpdatedAt = System.currentTimeMillis()
                rebuildCatalogView()
                withContext(Dispatchers.IO) { cache.save(freshCategories, freshMovies) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                loadError = e.message ?: "Couldn't load the catalogue"
            } finally {
                loading = false
                refreshing = false
            }
        }
    }

    /** Re-applies the config's rules to the downloaded catalogue. */
    private fun rebuildCatalogView() {
        val shown = CategoryRules.apply(rawCategories, config)
        // Movies in a hidden category must not appear anywhere: not in rows, search or favourites.
        val hiddenIds = rawCategories.mapTo(HashSet()) { it.id } - shown.flatMapTo(HashSet()) { it.ids }
        val cleaner = TitleCleaner(config.titleCleanup)
        val hiddenTitles = NameMatcher(config.hideTitles)
        val cleaned = rawMovies.mapNotNull { m ->
            if (m.categoryId in hiddenIds) return@mapNotNull null
            if (!hiddenTitles.isEmpty && hiddenTitles.matches(m.name)) return@mapNotNull null
            val name = cleaner.clean(m.name)
            if (name == m.name) m else m.copy(name = name)
        }
        val used = cleaned.mapNotNullTo(HashSet()) { it.categoryId }
        movies = cleaned
        byId = cleaned.associateBy { it.streamId }
        categories = shown.filter { c -> c.ids.any { it in used } }
        originalNames = rawMovies.associate { it.streamId to it.name }
        if (config.groupVersions) {
            val keys = VersionGroups.keys(cleaned.map { originalNames[it.streamId] ?: it.name })
            groupOf = cleaned.indices.associate { cleaned[it].streamId to keys[it] }
            val prefer = config.preferVersions.map { NameMatcher(listOf(it)) }
            val categoryNames = rawCategories.associate { it.id to it.name }
            rankOf = if (prefer.isEmpty()) emptyMap() else cleaned.associate { m ->
                val name = originalNames[m.streamId] ?: m.name
                val category = categoryNames[m.categoryId] ?: ""
                val at = prefer.indexOfFirst { it.matches(name) || it.matches(category) }
                m.streamId to (if (at < 0) prefer.size else at)
            }
            groupMembers = cleaned.groupBy { groupOf.getValue(it.streamId) }
                .mapValues { (_, copies) -> copies.sortedBy { rankOf[it.streamId] ?: 0 } }
            filmCount = groupMembers.size
        } else {
            groupOf = emptyMap()
            groupMembers = emptyMap()
            rankOf = emptyMap()
            filmCount = cleaned.size
        }
        hiddenCategoryCount = hiddenIds.size
        hiddenMovieCount = rawMovies.size - cleaned.size
        categoryMovies.clear()

        val s = section
        if (s is Section.CategoryView && categories.none { it.name == s.name }) section = Section.Home
        rebuildHome()
        rebuildLists()
        rebuildShows()
    }

    fun moviesIn(categoryName: String): List<Movie> = categoryMovies.getOrPut(categoryName) {
        val ids = categories.firstOrNull { it.name == categoryName }?.ids ?: return@getOrPut emptyList()
        collapse(movies.filter { it.categoryId in ids })
    }

    fun favoriteMovies(): List<Movie> = collapse(favorites.mapNotNull { byId[it] })

    /**
     * Keeps one entry per film, at the place its first copy held in the list. Of the copies in
     * the list, the one the config prefers stands for the film.
     */
    private fun collapse(list: List<Movie>): List<Movie> {
        if (groupOf.isEmpty()) return list
        val best = LinkedHashMap<String, Movie>()
        for (m in list) {
            val group = groupOf[m.streamId] ?: "#${m.streamId}"
            val held = best[group]
            if (held == null || (rankOf[m.streamId] ?: 0) < (rankOf[held.streamId] ?: 0)) best[group] = m
        }
        return if (best.size == list.size) list else best.values.toList()
    }

    /** Every copy of this film in the catalogue, the preferred ones first. */
    private fun copies(movie: Movie): List<Movie> =
        groupOf[movie.streamId]?.let { groupMembers[it] } ?: listOf(movie)

    /** The copies of a film to choose from on its page. */
    fun versions(movie: Movie): List<Version> {
        val names = categories.flatMap { c -> c.ids.map { it to c.name } }.toMap()
        return copies(movie).map { Version(it, originalNames[it.streamId] ?: it.name, names[it.categoryId] ?: "") }
    }

    fun isFavorite(movie: Movie): Boolean =
        if (movie.isSeries) movie.streamId in showFavorites else copies(movie).any { it.streamId in favorites }

    fun isWatched(movie: Movie): Boolean = !movie.isSeries && copies(movie).any { it.streamId in watched }

    /** The copy of this film that was being watched most recently, if any. */
    fun inProgress(movie: Movie): Movie? =
        copies(movie).filter { it.streamId in progress }.maxByOrNull { progress.getValue(it.streamId).updatedAt }

    fun progressOf(movie: Movie): Progress? =
        if (movie.isSeries) showProgress[movie.streamId]?.takeIf { it.position > 0 }
            ?.let { Progress(it.position, it.duration, it.updatedAt) }
        else inProgress(movie)?.let { progress[it.streamId] }

    private fun rebuildHome() {
        val limit = config.rowLimit
        val rows = ArrayList<HomeRow>()
        for (entry in config.homeRows) {
            val key = entry.trim()
            val row = when {
                key.equals("continue", true) -> HomeRow(
                    "continue", "Continue Watching",
                    collapse(progress.entries.sortedByDescending { it.value.updatedAt }.mapNotNull { byId[it.key] }).take(limit),
                )
                key.equals("favorites", true) || key.equals("favourites", true) ->
                    HomeRow("favorites", "Favourites", favoriteMovies().take(limit))
                key.equals("recent", true) -> HomeRow(
                    "recent", "Recently Added",
                    if (movies.any { it.added > 0 }) collapse(movies.sortedByDescending { it.added }.take(limit * 4)).take(limit) else emptyList(),
                )
                key.startsWith("playlist:", true) -> {
                    val wanted = ConfigParser.listId(key.substringAfter(':'))
                    lists.firstOrNull { it.id == wanted }
                        ?.let { HomeRow("playlist:${it.id}", it.name, it.movies.take(limit)) }
                }
                key.startsWith("category:", true) -> {
                    val wanted = key.substringAfter(':').trim()
                    val category = categories.firstOrNull { it.name.equals(wanted, true) }
                    if (category == null) null
                    else HomeRow("category:${category.name}", category.name, moviesIn(category.name).take(limit))
                }
                else -> null
            }
            if (row != null && row.movies.isNotEmpty() && rows.none { it.id == row.id }) rows += row
        }
        homeRows = rows
    }

    // ---------- Navigation ----------

    fun select(s: Section) {
        when (s) {
            Section.ShowsHome, is Section.ShowCategory -> showsMode = true
            Section.Home, is Section.CategoryView, is Section.ListView -> showsMode = false
            else -> {}
        }
        lastOpenedKey = null
        section = s
    }

    fun openDetails(movie: Movie, rowId: String) {
        val c = credentials() ?: return
        lastOpenedKey = "$rowId:${movie.key}"
        details = null
        detailsBusy = !movie.isSeries
        aiJob?.cancel()
        aiBusy = false
        aiVerdict = null
        aiError = null
        trailerError = null
        detailsMovie = movie
        detailsJob?.cancel()
        if (movie.isSeries) {
            show = null
            showError = null
            showBusy = true
            screen = Screen.Show(movie)
            detailsJob = viewModelScope.launch {
                try {
                    show = client.show(c, movie.streamId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    showError = "The episodes couldn't be loaded (${e.message})."
                }
                showBusy = false
            }
            return
        }
        screen = Screen.Details(movie)
        detailsJob = viewModelScope.launch {
            try {
                details = client.details(c, movie.streamId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                details = null // The details page still works without extra info.
            }
            detailsBusy = false
        }
    }

    fun play(movie: Movie, fromStart: Boolean = false) {
        val c = credentials() ?: return
        // The details on screen describe the copy that was opened; another copy has its own file type.
        val ext = details?.extension?.takeIf { movie.streamId == detailsMovie?.streamId } ?: movie.extension
        val startAt = if (fromStart) 0L else savedPosition(movie.streamId)
        screen = Screen.Player(movie, XtreamUrls.movieStream(c, movie.streamId, ext), startAt)
    }

    /** Returns true if the back press was handled inside the app. */
    fun back(): Boolean = when (val s = screen) {
        is Screen.Player -> { screen = pageFor(detailsMovie ?: s.movie); true }
        is Screen.Trailer -> { screen = pageFor(detailsMovie ?: s.movie); true }
        is Screen.Details, is Screen.Show -> { screen = Screen.Main; true }
        is Screen.Password -> { screen = Screen.Main; true }
        Screen.Login -> if (playlists.isNotEmpty()) { screen = Screen.Main; true } else false
        Screen.Main -> when {
            active == null || section == Section.Home -> false
            section is Section.ShowCategory -> { select(Section.ShowsHome); true }
            else -> { select(Section.Home); true }
        }
    }

    // ---------- Episodes ----------

    /** The episode to carry on with: the bookmarked one, or the first. */
    fun currentEpisode(movie: Movie): Episode? {
        val all = show?.episodes ?: return null
        val mark = showProgress[movie.streamId]
        return all.firstOrNull { it.id == mark?.episodeId } ?: all.firstOrNull()
    }

    /** How far into this episode the viewer got, if it is the bookmarked one. */
    fun episodePosition(movie: Movie, episode: Episode): Long =
        showProgress[movie.streamId]?.takeIf { it.episodeId == episode.id }?.position ?: 0L

    fun playEpisode(movie: Movie, episode: Episode, fromStart: Boolean = false) {
        val c = credentials() ?: return
        val startAt = if (fromStart) 0L else episodePosition(movie, episode)
        screen = Screen.Player(movie, XtreamUrls.episodeStream(c, episode.id, episode.extension), startAt, episode)
    }

    private fun nextEpisode(episode: Episode): Episode? {
        val all = show?.episodes ?: return null
        val at = all.indexOfFirst { it.id == episode.id }
        return if (at < 0) null else all.getOrNull(at + 1)
    }

    /** Called when an episode plays to its end: the next one starts, or the show's page returns. */
    fun episodeEnded(movie: Movie, episode: Episode) {
        val next = nextEpisode(episode)
        if (next != null) playEpisode(movie, next, fromStart = true) else back()
    }

    fun saveEpisodePosition(movie: Movie, episode: Episode, positionMs: Long, durationMs: Long) {
        val finished = durationMs > 0 && positionMs > durationMs * 0.95
        val now = System.currentTimeMillis()
        val mark = if (finished) {
            watchedEpisodes = watchedEpisodes + episode.id
            library?.saveWatchedEpisodes(watchedEpisodes)
            // The bookmark moves on to the next episode; after the last one there is nothing to continue.
            nextEpisode(episode)?.let { ShowProgress(it.id, it.season, it.number, 0, 0, now) }
        } else ShowProgress(episode.id, episode.season, episode.number, positionMs, durationMs, now)
        showProgress = if (mark == null) showProgress - movie.streamId else showProgress + (movie.streamId to mark)
        library?.saveShowProgress(movie.streamId, mark)
        rebuildShowHome()
    }

    fun toggleEpisodeWatched(episode: Episode) {
        watchedEpisodes = if (episode.id in watchedEpisodes) watchedEpisodes - episode.id else watchedEpisodes + episode.id
        library?.saveWatchedEpisodes(watchedEpisodes)
    }

    // ---------- Favourites, watched, progress ----------

    fun toggleFavorite(movie: Movie) {
        val id = movie.streamId
        if (movie.isSeries) {
            showFavorites = if (id in showFavorites) showFavorites - id else linkedSetOf(id).apply { addAll(showFavorites) }
            library?.saveShowFavorites(showFavorites)
            rebuildShowHome()
            return
        }
        // A favourite is the film, whichever copy was marked. Newest favourite first.
        favorites = if (isFavorite(movie)) favorites - copies(movie).mapTo(HashSet()) { it.streamId }
        else linkedSetOf(id).apply { addAll(favorites) }
        library?.saveFavorites(favorites)
        rebuildHome()
    }

    fun toggleWatched(movie: Movie) {
        val ids = copies(movie).map { it.streamId }
        if (isWatched(movie)) watched = watched - ids.toSet()
        else {
            watched = watched + movie.streamId
            ids.forEach { clearProgress(it) }
        }
        library?.saveWatched(watched)
    }

    fun markWatched(movie: Movie) {
        if (movie.streamId in watched) return
        watched = watched + movie.streamId
        library?.saveWatched(watched)
    }

    fun savedPosition(streamId: Int): Long = progress[streamId]?.position ?: 0L

    fun savePosition(streamId: Int, positionMs: Long, durationMs: Long) {
        val finished = durationMs > 0 && positionMs > durationMs * 0.95
        when {
            finished -> {
                watched = watched + streamId
                library?.saveWatched(watched)
                clearProgress(streamId)
            }
            // Barely started: not worth a Continue Watching entry.
            positionMs < 30_000 -> clearProgress(streamId)
            else -> {
                val p = Progress(positionMs, durationMs, System.currentTimeMillis())
                progress = progress + (streamId to p)
                library?.saveProgress(streamId, p)
                rebuildHome()
            }
        }
    }

    private fun clearProgress(streamId: Int) {
        if (streamId !in progress) return
        progress = progress - streamId
        library?.saveProgress(streamId, null)
        rebuildHome()
    }

    // ---------- Search ----------

    fun search(text: String) {
        query = text
        runSearch(immediate = false)
    }

    private fun runSearch(immediate: Boolean) {
        searchJob?.cancel()
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) {
            searchResults = emptyList()
            return
        }
        val all = movies
        val allShows = shows
        val showsFirst = showsMode
        searchJob = viewModelScope.launch {
            if (!immediate) delay(250) // wait for typing to pause
            searchResults = withContext(Dispatchers.Default) {
                fun List<Movie>.matching() = filter { m ->
                    val name = m.name.lowercase()
                    words.all { it in name }
                }
                val films = collapse(all.matching()).take(120)
                val series = allShows.matching().take(60)
                if (showsFirst) series + films else films + series
            }
        }
    }

    private fun timeNow(): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date())
}
