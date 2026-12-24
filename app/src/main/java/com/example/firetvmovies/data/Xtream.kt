package com.example.firetvmovies.data

import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Credentials(val server: String, val username: String, val password: String)

data class Category(val id: String, val name: String)

data class Movie(
    val streamId: Int,
    val name: String,
    val poster: String?,
    val rating: String?,
    val extension: String,
    val categoryId: String?,
    val added: Long = 0,
    /** True for a TV show, whose id is a series id and which has episodes instead of one file. */
    val isSeries: Boolean = false,
) {
    /** Tells a movie and a show with the same number apart. */
    val key: String get() = if (isSeries) "s$streamId" else "m$streamId"
}

/** One episode of a show. */
data class Episode(
    val id: Int,
    val season: Int,
    val number: Int,
    val title: String,
    val extension: String,
    val plot: String? = null,
    val image: String? = null,
    val duration: String? = null,
) {
    /** "S2 E5". */
    val label: String get() = "S$season E$number"
}

/** A show's own page: what it is about and its episodes, season by season. */
data class ShowDetails(
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val releaseDate: String?,
    val rating: String?,
    val backdrop: String?,
    val trailer: String?,
    val seasons: List<Pair<Int, List<Episode>>>,
) {
    val episodes: List<Episode> get() = seasons.flatMap { it.second }
}

data class MovieDetails(
    val plot: String?,
    val genre: String?,
    val cast: String?,
    val director: String?,
    val releaseDate: String?,
    val duration: String?,
    val rating: String?,
    val backdrop: String?,
    val extension: String?,
    /** The YouTube id of the trailer, when the provider supplies one. */
    val trailer: String? = null,
)

/** Where a film's trailer can be watched. */
object Trailers {
    private val idInUrl = Regex("(?:v=|youtu\\.be/|/embed/|/shorts/)([A-Za-z0-9_-]{11})")
    private val bareId = Regex("[A-Za-z0-9_-]{11}")

    /** Providers give either a bare YouTube id or one of several kinds of YouTube link. */
    fun youtubeId(text: String?): String? {
        val t = text?.trim().orEmpty()
        if (t.isEmpty()) return null
        idInUrl.find(t)?.let { return it.groupValues[1] }
        return t.takeIf { bareId.matches(it) }
    }

    /** The address the embedded player's page claims as its own; YouTube refuses pages with none. */
    const val EMBED_ORIGIN = "https://firetvmovies.example.com"

    /** A bare page holding YouTube's embedded player, filling the screen and starting by itself. */
    fun embedPage(id: String): String = """
        <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width, initial-scale=1">
        <style>html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
        #p{position:fixed;top:0;left:0;width:100vw;height:100vh;border:0;background:#000}</style></head>
        <body><div id="p"></div>
        <script>
          window.onerror = function (m) { App.step('script error: ' + m); };
          var player;
          function onYouTubeIframeAPIReady() {
            player = new YT.Player('p', {
              width: '100%', height: '100%', videoId: '$id',
              playerVars: {autoplay: 1, controls: 1, rel: 0, playsinline: 1, fs: 0, iv_load_policy: 3, origin: '$EMBED_ORIGIN'},
              events: {
                onReady: function (e) { App.step('player ready'); e.target.playVideo(); },
                onError: function (e) { App.error(e.data); },
                onStateChange: function (e) {
                  App.step('player state ' + e.data);
                  if (e.data === 1) { App.playing(); if (startedMuted) { player.unMute(); player.setVolume(100); startedMuted = false; } }
                  if (e.data === 0) App.ended();
                }
              }
            });
            App.step('player created');
          }
          var startedMuted = false;
          function describe() {
            var f = document.getElementById('p');
            return 'state ' + player.getPlayerState() + ', picture ' + (f ? f.offsetWidth + 'x' + f.offsetHeight : 'missing');
          }
          // Last resort when a start with sound is refused: start silent, then turn the sound on.
          function startMuted() { App.step('trying a muted start (' + describe() + ')'); startedMuted = true; player.mute(); player.playVideo(); }
          function toggle() { if (player.getPlayerState() === 1) player.pauseVideo(); else player.playVideo(); }
          function skip(s) { player.seekTo(Math.max(0, player.getCurrentTime() + s), true); }
          App.step('page loaded');
        </script>
        <script src="https://www.youtube.com/iframe_api" onerror="App.step('YouTube player script failed to load')"></script>
        </body></html>
    """.trimIndent()

    /** The trailer itself when its id is known, otherwise a YouTube search that should find it. */
    fun url(id: String?, title: String, year: String?): String =
        if (id != null) "https://www.youtube.com/watch?v=$id"
        else "https://www.youtube.com/results?search_query=" +
            java.net.URLEncoder.encode(listOfNotNull(title, year, "official trailer").joinToString(" "), "UTF-8")
}

class XtreamException(message: String) : IOException(message)

/** Builds the URLs an Xtream Codes server understands. */
object XtreamUrls {
    /** Accepts "host:port", "http://host:port/", or a pasted player_api.php link. */
    fun normalizeServer(input: String): String {
        var s = input.trim()
        if (s.isEmpty()) return s
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
        s = s.substringBefore('?')
        for (suffix in listOf("/player_api.php", "/get.php")) {
            if (s.endsWith(suffix, true)) s = s.dropLast(suffix.length)
        }
        return s.trimEnd('/')
    }

    fun api(c: Credentials, action: String? = null, params: Map<String, String> = emptyMap()): HttpUrl {
        val base = normalizeServer(c.server).toHttpUrlOrNull()
            ?: throw XtreamException("That server address doesn't look right")
        return base.newBuilder()
            .addPathSegment("player_api.php")
            .addQueryParameter("username", c.username)
            .addQueryParameter("password", c.password)
            .apply {
                if (action != null) addQueryParameter("action", action)
                params.forEach { (k, v) -> addQueryParameter(k, v) }
            }
            .build()
    }

    fun movieStream(c: Credentials, streamId: Int, extension: String): String = stream(c, "movie", streamId, extension)

    fun episodeStream(c: Credentials, episodeId: Int, extension: String): String = stream(c, "series", episodeId, extension)

    private fun stream(c: Credentials, kind: String, streamId: Int, extension: String): String {
        val base = normalizeServer(c.server).toHttpUrlOrNull()
            ?: throw XtreamException("That server address doesn't look right")
        return base.newBuilder()
            .addPathSegment(kind)
            .addPathSegment(c.username)
            .addPathSegment(c.password)
            .addPathSegment("$streamId.${extension.ifBlank { "mp4" }}")
            .build()
            .toString()
    }
}

/**
 * Turns Xtream JSON into models. Providers are inconsistent (numbers arrive as
 * strings, lists as single values, missing fields as null or ""), so every
 * field is read leniently.
 */
object XtreamParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun parse(body: String): JsonElement = try {
        json.parseToJsonElement(body)
    } catch (e: Exception) {
        throw XtreamException("The server sent something that isn't valid data")
    }

    private fun JsonObject.str(key: String): String? {
        val v = this[key] ?: return null
        if (v is JsonNull || v !is JsonPrimitive) return null
        return v.content.trim().takeIf { it.isNotEmpty() }
    }

    private fun JsonObject.firstStr(key: String): String? = when (val v = this[key]) {
        is JsonArray -> v.firstNotNullOfOrNull { e ->
            (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }
        }
        else -> str(key)
    }

    /** Throws if the login was rejected; returns the account status otherwise. */
    fun parseAuth(body: String): String {
        val root = parse(body) as? JsonObject ?: throw XtreamException("Unexpected reply from the server")
        val user = root["user_info"] as? JsonObject ?: throw XtreamException("Unexpected reply from the server")
        if (user.str("auth") == "0") throw XtreamException("Wrong username or password")
        val status = user.str("status") ?: "Active"
        if (!status.equals("Active", true)) throw XtreamException("This account is $status")
        return status
    }

    fun parseCategories(body: String): List<Category> {
        val arr = parse(body) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o.str("category_id") ?: return@mapNotNull null
            Category(id, o.str("category_name") ?: "Category $id")
        }
    }

    fun parseMovies(body: String): List<Movie> = parseMovies(java.io.StringReader(body))

    /**
     * Reads the movie list as a stream, one entry at a time, because a full
     * catalogue can be tens of megabytes and must not be held in memory twice.
     */
    fun parseMovies(source: java.io.Reader): List<Movie> {
        val out = ArrayList<Movie>()
        try {
            JsonReader(source).use { r ->
                r.isLenient = true
                if (r.peek() != JsonToken.BEGIN_ARRAY) return out
                r.beginArray()
                while (r.hasNext()) {
                    if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); continue }
                    var id: Int? = null
                    var name: String? = null
                    var poster: String? = null
                    var rating: String? = null
                    var ext: String? = null
                    var category: String? = null
                    var added = 0L
                    var series = false
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "stream_id" -> id = r.text()?.toIntOrNull()
                            // The list of shows has the same shape under other names.
                            "series_id" -> { id = r.text()?.toIntOrNull(); series = true }
                            "cover" -> poster = r.text() ?: poster
                            "last_modified" -> added = r.text()?.toLongOrNull() ?: added
                            "name" -> name = r.text()
                            "stream_icon" -> poster = r.text() ?: poster
                            "rating" -> rating = r.text()?.takeIf { it != "0" }
                            "container_extension" -> ext = r.text()
                            "category_id" -> category = r.text()
                            "added" -> added = r.text()?.toLongOrNull() ?: added
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                    if (id != null) out += Movie(id, name ?: "Untitled", poster, rating, ext ?: "mp4", category, added, series)
                }
            }
        } catch (e: XtreamException) {
            throw e
        } catch (e: Exception) {
            throw XtreamException("The server sent something that isn't valid data")
        }
        return out
    }

    private fun JsonReader.text(): String? = when (peek()) {
        JsonToken.NULL -> { nextNull(); null }
        JsonToken.STRING, JsonToken.NUMBER -> nextString().trim().takeIf { it.isNotEmpty() }
        JsonToken.BOOLEAN -> nextBoolean().toString()
        else -> { skipValue(); null }
    }

    fun writeMovies(movies: List<Movie>, target: java.io.Writer) {
        com.google.gson.stream.JsonWriter(target).use { w ->
            w.beginArray()
            for (m in movies) {
                w.beginObject()
                w.name(if (m.isSeries) "series_id" else "stream_id").value(m.streamId)
                w.name("name").value(m.name)
                if (m.poster != null) w.name("stream_icon").value(m.poster)
                if (m.rating != null) w.name("rating").value(m.rating)
                w.name("container_extension").value(m.extension)
                if (m.categoryId != null) w.name("category_id").value(m.categoryId)
                w.name("added").value(m.added)
                w.endObject()
            }
            w.endArray()
        }
    }

    /** Reads a show's page. Providers send the episodes keyed by season, or as a list of seasons. */
    fun parseShow(body: String): ShowDetails {
        val root = parse(body) as? JsonObject
        val info = root?.get("info") as? JsonObject ?: JsonObject(emptyMap())
        val bySeason = java.util.TreeMap<Int, MutableList<Episode>>()
        fun read(list: JsonElement?, seasonHint: Int?) {
            for (e in (list as? JsonArray) ?: return) {
                val o = e as? JsonObject ?: continue
                val id = o.str("id")?.toIntOrNull() ?: continue
                val season = o.str("season")?.toIntOrNull() ?: seasonHint ?: 1
                val extra = o["info"] as? JsonObject
                val list = bySeason.getOrPut(season) { ArrayList() }
                val number = o.str("episode_num")?.toIntOrNull() ?: (list.size + 1)
                list += Episode(
                    id = id, season = season, number = number,
                    title = o.str("title") ?: "Episode $number",
                    extension = o.str("container_extension") ?: "mp4",
                    plot = extra?.str("plot"),
                    image = extra?.str("movie_image") ?: extra?.str("cover_big"),
                    duration = extra?.str("duration"),
                )
            }
        }
        when (val episodes = root?.get("episodes")) {
            is JsonObject -> episodes.forEach { (season, list) -> read(list, season.toIntOrNull()) }
            is JsonArray -> episodes.forEachIndexed { i, list -> read(list, i + 1) }
            else -> {}
        }
        return ShowDetails(
            plot = info.str("plot") ?: info.str("description"),
            genre = info.str("genre"),
            cast = info.str("cast"),
            director = info.str("director"),
            releaseDate = info.str("releaseDate") ?: info.str("releasedate") ?: info.str("release_date"),
            rating = info.str("rating")?.takeIf { it != "0" },
            backdrop = info.firstStr("backdrop_path") ?: info.str("cover"),
            trailer = Trailers.youtubeId(info.str("youtube_trailer")),
            seasons = bySeason.map { (season, list) -> season to list.sortedBy { it.number } },
        )
    }

    fun parseDetails(body: String): MovieDetails {
        val root = parse(body) as? JsonObject
        val info = root?.get("info") as? JsonObject ?: JsonObject(emptyMap())
        val data = root?.get("movie_data") as? JsonObject ?: JsonObject(emptyMap())
        return MovieDetails(
            plot = info.str("plot") ?: info.str("description"),
            genre = info.str("genre"),
            cast = info.str("cast") ?: info.str("actors"),
            director = info.str("director"),
            releaseDate = info.str("releasedate") ?: info.str("release_date"),
            duration = info.str("duration"),
            rating = info.str("rating")?.takeIf { it != "0" },
            backdrop = info.firstStr("backdrop_path") ?: info.str("cover_big") ?: info.str("movie_image"),
            extension = data.str("container_extension"),
            trailer = Trailers.youtubeId(info.str("youtube_trailer") ?: info.str("trailer")),
        )
    }
}

class XtreamClient(
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build(),
) {
    private suspend fun get(url: HttpUrl): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", "FireTvMovies/0.2").build()
        try {
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw XtreamException("The server replied with error ${resp.code}")
                resp.body?.string().orEmpty()
            }
        } catch (e: XtreamException) {
            throw e
        } catch (e: IOException) {
            throw XtreamException("Couldn't reach the server (${e.message ?: "network error"})")
        }
    }

    suspend fun login(c: Credentials): String = XtreamParser.parseAuth(get(XtreamUrls.api(c)))

    suspend fun categories(c: Credentials): List<Category> =
        XtreamParser.parseCategories(get(XtreamUrls.api(c, "get_vod_categories")))

    /** Every movie on the account, in one request. */
    suspend fun allMovies(c: Credentials): List<Movie> = list(XtreamUrls.api(c, "get_vod_streams"))

    private suspend fun list(url: HttpUrl): List<Movie> = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url)
            .header("User-Agent", "FireTvMovies/0.2").build()
        try {
            http.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) throw XtreamException("The server replied with error ${resp.code}")
                val body = resp.body ?: return@use emptyList()
                XtreamParser.parseMovies(body.charStream())
            }
        } catch (e: XtreamException) {
            throw e
        } catch (e: IOException) {
            throw XtreamException("Couldn't reach the server (${e.message ?: "network error"})")
        }
    }

    /** Fetches any text file, used for the config file. */
    suspend fun text(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: throw XtreamException("Bad address: $url")
        return get(parsed)
    }

    suspend fun showCategories(c: Credentials): List<Category> =
        XtreamParser.parseCategories(get(XtreamUrls.api(c, "get_series_categories")))

    /** Every show on the account, in one request. */
    suspend fun allShows(c: Credentials): List<Movie> = list(XtreamUrls.api(c, "get_series"))

    suspend fun show(c: Credentials, seriesId: Int): ShowDetails =
        XtreamParser.parseShow(get(XtreamUrls.api(c, "get_series_info", mapOf("series_id" to seriesId.toString()))))

    suspend fun details(c: Credentials, streamId: Int): MovieDetails =
        XtreamParser.parseDetails(get(XtreamUrls.api(c, "get_vod_info", mapOf("vod_id" to streamId.toString()))))
}
