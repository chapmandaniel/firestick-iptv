package com.example.firetvmovies

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.firetvmovies.data.Category
import com.example.firetvmovies.data.Credentials
import com.example.firetvmovies.data.Movie
import com.example.firetvmovies.data.MovieDetails
import com.example.firetvmovies.data.XtreamClient
import com.example.firetvmovies.data.XtreamUrls
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Login : Screen
    data object Browse : Screen
    data class Details(val movie: Movie) : Screen
    data class Player(val movie: Movie, val url: String) : Screen
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("account", Context.MODE_PRIVATE)
    private val positions = app.getSharedPreferences("positions", Context.MODE_PRIVATE)
    private val client = XtreamClient()

    var credentials by mutableStateOf(loadCredentials())
        private set
    var screen by mutableStateOf<Screen>(if (credentials == null) Screen.Login else Screen.Browse)
        private set

    // Login
    var loginBusy by mutableStateOf(false)
        private set
    var loginError by mutableStateOf<String?>(null)
        private set

    // Browse
    var categories by mutableStateOf<List<Category>>(emptyList())
        private set
    var selectedCategory by mutableStateOf<Category?>(null)
        private set
    var movies by mutableStateOf<List<Movie>>(emptyList())
        private set
    var browseBusy by mutableStateOf(false)
        private set
    var browseError by mutableStateOf<String?>(null)
        private set
    var lastOpenedMovieId by mutableStateOf<Int?>(null)
        private set

    // Details
    var details by mutableStateOf<MovieDetails?>(null)
        private set
    var detailsBusy by mutableStateOf(false)
        private set

    private val movieCache = HashMap<String, List<Movie>>()
    private var moviesJob: Job? = null
    private var detailsJob: Job? = null

    init {
        if (credentials != null) loadCategories()
    }

    private fun loadCredentials(): Credentials? {
        val server = prefs.getString("server", null) ?: return null
        val user = prefs.getString("username", null) ?: return null
        val pass = prefs.getString("password", null) ?: return null
        return Credentials(server, user, pass)
    }

    fun login(server: String, username: String, password: String) {
        if (loginBusy) return
        if (server.isBlank() || username.isBlank() || password.isBlank()) {
            loginError = "Fill in all three fields"
            return
        }
        val c = Credentials(XtreamUrls.normalizeServer(server), username.trim(), password.trim())
        loginBusy = true
        loginError = null
        viewModelScope.launch {
            try {
                client.login(c)
                prefs.edit()
                    .putString("server", c.server)
                    .putString("username", c.username)
                    .putString("password", c.password)
                    .apply()
                credentials = c
                screen = Screen.Browse
                loadCategories()
            } catch (e: Exception) {
                loginError = e.message ?: "Sign-in failed"
            } finally {
                loginBusy = false
            }
        }
    }

    fun signOut() {
        moviesJob?.cancel()
        prefs.edit().clear().apply()
        credentials = null
        categories = emptyList()
        movies = emptyList()
        selectedCategory = null
        movieCache.clear()
        browseError = null
        screen = Screen.Login
    }

    fun loadCategories() {
        val c = credentials ?: return
        browseBusy = true
        browseError = null
        viewModelScope.launch {
            try {
                categories = client.categories(c)
                browseBusy = false
                categories.firstOrNull()?.let { selectCategory(it) }
            } catch (e: Exception) {
                browseBusy = false
                browseError = e.message ?: "Couldn't load categories"
            }
        }
    }

    fun selectCategory(category: Category) {
        val c = credentials ?: return
        if (selectedCategory == category && movies.isNotEmpty()) return
        selectedCategory = category
        lastOpenedMovieId = null
        moviesJob?.cancel()
        movieCache[category.id]?.let {
            movies = it
            browseBusy = false
            browseError = null
            return
        }
        movies = emptyList()
        browseBusy = true
        browseError = null
        moviesJob = viewModelScope.launch {
            try {
                val list = client.movies(c, category.id)
                movieCache[category.id] = list
                movies = list
                browseBusy = false
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                browseBusy = false
                browseError = e.message ?: "Couldn't load movies"
            }
        }
    }

    fun openDetails(movie: Movie) {
        val c = credentials ?: return
        lastOpenedMovieId = movie.streamId
        details = null
        detailsBusy = true
        screen = Screen.Details(movie)
        detailsJob?.cancel()
        detailsJob = viewModelScope.launch {
            try {
                details = client.details(c, movie.streamId)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                details = null // The details page still works without extra info.
            }
            detailsBusy = false
        }
    }

    fun play(movie: Movie) {
        val c = credentials ?: return
        val ext = details?.extension ?: movie.extension
        screen = Screen.Player(movie, XtreamUrls.movieStream(c, movie.streamId, ext))
    }

    /** Returns true if the back press was handled inside the app. */
    fun back(): Boolean = when (val s = screen) {
        is Screen.Player -> { screen = Screen.Details(s.movie); true }
        is Screen.Details -> { screen = Screen.Browse; true }
        else -> false
    }

    fun savedPosition(streamId: Int): Long = positions.getLong(streamId.toString(), 0L)

    fun savePosition(streamId: Int, positionMs: Long, durationMs: Long) {
        // Forget the position once the film is basically finished or barely started.
        val finished = durationMs > 0 && positionMs > durationMs * 0.95
        if (finished || positionMs < 30_000) positions.edit().remove(streamId.toString()).apply()
        else positions.edit().putLong(streamId.toString(), positionMs).apply()
    }
}
