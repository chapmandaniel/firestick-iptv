package com.example.firetvmovies.data

import android.content.Context
import java.io.File

/** A provider account the app can browse: either typed in on the device or listed in the config file. */
data class Playlist(
    val id: String,
    val name: String,
    val server: String,
    val username: String,
    val fromConfig: Boolean,
)

data class Progress(val position: Long, val duration: Long, val updatedAt: Long) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

/** Accounts and passwords. Passwords only ever live here, on the device. */
class Accounts(context: Context) {
    private val prefs = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    /** The account typed in on the sign-in screen, if any. */
    fun devicePlaylist(): Playlist? {
        val server = prefs.getString("server", null) ?: return null
        val user = prefs.getString("username", null) ?: return null
        if (prefs.getString("password", null) == null) return null
        return Playlist(DEVICE_ID, "This device's account", server, user, fromConfig = false)
    }

    fun saveDevice(c: Credentials) {
        prefs.edit().putString("server", c.server).putString("username", c.username)
            .putString("password", c.password).apply()
    }

    fun removeDevice() {
        prefs.edit().remove("server").remove("username").remove("password").apply()
    }

    fun password(playlistId: String): String? =
        if (playlistId == DEVICE_ID) prefs.getString("password", null) else prefs.getString("pw_$playlistId", null)

    fun savePassword(playlistId: String, password: String) {
        prefs.edit().putString("pw_$playlistId", password).apply()
    }

    fun forgetPassword(playlistId: String) {
        prefs.edit().remove("pw_$playlistId").apply()
    }

    var activeId: String?
        get() = prefs.getString("active", null)
        set(value) { prefs.edit().putString("active", value).apply() }

    companion object {
        const val DEVICE_ID = "device"
    }
}

/** Favourites, watch progress and watched marks for one playlist. */
/** Where the viewer is in a show: the episode to carry on with, and how far into it. */
data class ShowProgress(
    val episodeId: Int,
    val season: Int,
    val number: Int,
    val position: Long,
    val duration: Long,
    val updatedAt: Long,
) {
    val fraction: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

class Library(context: Context, playlistId: String) {
    private val prefs = context.getSharedPreferences("library_$playlistId", Context.MODE_PRIVATE)

    fun favorites(): Set<Int> = ids("favorites")
    fun saveFavorites(ids: Set<Int>) = saveIds("favorites", ids)

    fun watched(): Set<Int> = ids("watched")
    fun saveWatched(ids: Set<Int>) = saveIds("watched", ids)

    fun progress(): Map<Int, Progress> {
        val out = HashMap<Int, Progress>()
        for ((key, value) in prefs.all) {
            if (!key.startsWith("p_") || value !is String) continue
            val id = key.removePrefix("p_").toIntOrNull() ?: continue
            val parts = value.split(',').mapNotNull { it.toLongOrNull() }
            if (parts.size == 3) out[id] = Progress(parts[0], parts[1], parts[2])
        }
        return out
    }

    fun saveProgress(id: Int, progress: Progress?) {
        val e = prefs.edit()
        if (progress == null) e.remove("p_$id")
        else e.putString("p_$id", "${progress.position},${progress.duration},${progress.updatedAt}")
        e.apply()
    }

    fun showFavorites(): Set<Int> = ids("show_favorites")
    fun saveShowFavorites(ids: Set<Int>) = saveIds("show_favorites", ids)

    fun watchedEpisodes(): Set<Int> = ids("watched_episodes")
    fun saveWatchedEpisodes(ids: Set<Int>) = saveIds("watched_episodes", ids)

    fun showProgress(): Map<Int, ShowProgress> {
        val out = HashMap<Int, ShowProgress>()
        for ((key, value) in prefs.all) {
            if (!key.startsWith("sp_") || value !is String) continue
            val id = key.removePrefix("sp_").toIntOrNull() ?: continue
            val n = value.split(',').mapNotNull { it.toLongOrNull() }
            if (n.size == 6) out[id] = ShowProgress(n[0].toInt(), n[1].toInt(), n[2].toInt(), n[3], n[4], n[5])
        }
        return out
    }

    fun saveShowProgress(showId: Int, p: ShowProgress?) {
        val e = prefs.edit()
        if (p == null) e.remove("sp_$showId")
        else e.putString("sp_$showId", "${p.episodeId},${p.season},${p.number},${p.position},${p.duration},${p.updatedAt}")
        e.apply()
    }

    private fun ids(key: String): Set<Int> =
        prefs.getString(key, "").orEmpty().split(',').mapNotNull { it.toIntOrNull() }.toSet()

    private fun saveIds(key: String, ids: Set<Int>) = prefs.edit().putString(key, ids.joinToString(",")).apply()
}

/** The last downloaded catalogue for one playlist, kept on disk so the app opens instantly. */
class CatalogCache(context: Context, playlistId: String, prefix: String = "") {
    private val safeId = playlistId.replace(Regex("[^A-Za-z0-9_-]"), "_")
    private val movieFile = File(context.filesDir, "${prefix}catalog_$safeId.json")
    private val categoryFile = File(context.filesDir, "${prefix}categories_$safeId.tsv")

    fun savedAt(): Long = if (movieFile.exists() && categoryFile.exists()) movieFile.lastModified() else 0L

    fun load(): Pair<List<Category>, List<Movie>>? {
        if (savedAt() == 0L) return null
        return try {
            val categories = categoryFile.readLines().mapNotNull { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) null else Category(line.substring(0, tab), line.substring(tab + 1))
            }
            val movies = movieFile.bufferedReader().use { XtreamParser.parseMovies(it) }
            categories to movies
        } catch (e: Exception) {
            null
        }
    }

    fun save(categories: List<Category>, movies: List<Movie>) {
        try {
            categoryFile.writeText(categories.joinToString("\n") { "${it.id}\t${it.name.replace('\n', ' ')}" })
            val tmp = File(movieFile.path + ".tmp")
            tmp.bufferedWriter().use { XtreamParser.writeMovies(movies, it) }
            tmp.renameTo(movieFile)
        } catch (e: Exception) {
            // A failed save only means the next launch downloads again.
        }
    }

    fun clear() {
        movieFile.delete()
        categoryFile.delete()
    }
}

/** Where the config comes from: GitHub when reachable, else the last good copy, else the built-in one. */
class ConfigStore(private val context: Context) {
    private val saved = File(context.filesDir, "config.json")

    /** The best config available without the network, and a word for where it came from. */
    fun local(): Pair<AppConfig, String> {
        if (saved.exists()) {
            runCatching { ConfigParser.parse(saved.readText()) }.getOrNull()?.let { return it to "saved copy" }
        }
        val bundled = runCatching {
            ConfigParser.parse(context.assets.open("app.json").bufferedReader().use { it.readText() })
        }.getOrNull()
        return (bundled ?: AppConfig()) to "built-in copy"
    }

    /** Parses freshly downloaded text and keeps it for next time. Throws if it is broken. */
    fun accept(text: String): AppConfig {
        val config = ConfigParser.parse(text)
        runCatching { saved.writeText(text) }
        return config
    }

    /** The best copy of a curated playlist available without the network, if any. */
    fun localList(id: String): MovieListDef? {
        val file = File(context.filesDir, "list_$id.json")
        if (file.exists()) {
            runCatching { ConfigParser.parseList(id, file.readText()) }.getOrNull()?.let { return it }
        }
        return runCatching {
            ConfigParser.parseList(id, context.assets.open("lists/$id.json").bufferedReader().use { it.readText() })
        }.getOrNull()
    }

    /** Parses a freshly downloaded playlist and keeps it for next time. Throws if it is broken. */
    fun acceptList(id: String, text: String): MovieListDef {
        val def = ConfigParser.parseList(id, text)
        runCatching { File(context.filesDir, "list_$id.json").writeText(text) }
        return def
    }

    companion object {
        /** Tests point this at a fake server. */
        @Volatile
        var remoteUrl: String = com.example.firetvmovies.BuildConfig.CONFIG_URL

        /** Playlist files sit in a lists/ folder next to the config file. */
        /** The encrypted keys sit beside the config file. */
        fun secretsUrl(): String = remoteUrl.substringBeforeLast('/') + "/secrets.enc"

        fun listUrl(id: String): String = remoteUrl.substringBeforeLast('/') + "/lists/$id.json"
    }
}
