package com.example.firetvmovies.data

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
)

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
)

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

    fun movieStream(c: Credentials, streamId: Int, extension: String): String {
        val base = normalizeServer(c.server).toHttpUrlOrNull()
            ?: throw XtreamException("That server address doesn't look right")
        return base.newBuilder()
            .addPathSegment("movie")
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

    fun parseMovies(body: String): List<Movie> {
        val arr = parse(body) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = o.str("stream_id")?.toIntOrNull() ?: return@mapNotNull null
            Movie(
                streamId = id,
                name = o.str("name") ?: "Untitled",
                poster = o.str("stream_icon"),
                rating = o.str("rating")?.takeIf { it != "0" },
                extension = o.str("container_extension") ?: "mp4",
                categoryId = o.str("category_id"),
            )
        }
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
        val request = Request.Builder().url(url).header("User-Agent", "FireTvMovies/0.1").build()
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

    suspend fun movies(c: Credentials, categoryId: String): List<Movie> =
        XtreamParser.parseMovies(get(XtreamUrls.api(c, "get_vod_streams", mapOf("category_id" to categoryId))))

    suspend fun details(c: Credentials, streamId: Int): MovieDetails =
        XtreamParser.parseDetails(get(XtreamUrls.api(c, "get_vod_info", mapOf("vod_id" to streamId.toString()))))
}
