package com.example.firetvmovies.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What the AI found out about a film. Any part can be missing. */
data class AiVerdict(
    val imdb: String? = null,
    val rottenTomatoes: String? = null,
    val audience: String? = null,
    val metacritic: String? = null,
    val consensus: String? = null,
) {
    val scores: List<Pair<String, String>>
        get() = listOfNotNull(
            imdb?.let { "IMDb" to it },
            rottenTomatoes?.let { "Rotten Tomatoes" to it },
            audience?.let { "RT audience" to it },
            metacritic?.let { "Metacritic" to it },
        )
}

class AiException(message: String) : Exception(message)

/** The OpenRouter key. It is typed on the TV and kept only on the device, never in the config. */
class AiKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    fun key(): String? = prefs.getString("key", null)?.takeIf { it.isNotBlank() }

    fun save(key: String?) {
        val clean = key?.trim().orEmpty()
        if (clean.isEmpty()) prefs.edit().remove("key").apply() else prefs.edit().putString("key", clean).apply()
    }
}

/** Asks a model on OpenRouter for a film's review scores and critical consensus. */
object AiClient {
    /** Tests point this at a local server. */
    @Volatile var endpoint: String = "https://openrouter.ai/api/v1/chat/completions"

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS) // a model that searches the web takes a while
        .build()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private const val INSTRUCTIONS =
        "You report how a film was received. Reply with one JSON object and nothing else, with these keys: " +
            "\"imdb\" (the IMDb rating, like \"7.8/10\"), \"rottenTomatoes\" (the Tomatometer, like \"92%\"), " +
            "\"audience\" (the Rotten Tomatoes audience score, like \"88%\"), \"metacritic\" (like \"74/100\"), " +
            "\"consensus\" (two or three plain sentences on what critics and audiences agreed on, with no spoilers). " +
            "Use null for any score you cannot establish. Never guess a score. " +
            "If you cannot identify the film, set every score to null and say so in \"consensus\"."

    fun requestBody(model: String, webSearch: Boolean, title: String, year: String?): String = buildJsonObject {
        put("model", model)
        put("temperature", 0.2)
        put("max_tokens", 700)
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", INSTRUCTIONS) })
            add(buildJsonObject {
                put("role", "user")
                put("content", "Film: $title" + (if (year != null) " ($year)" else ""))
            })
        })
        if (webSearch) {
            put("plugins", buildJsonArray { add(buildJsonObject { put("id", "web"); put("max_results", 5) }) })
        }
    }.toString()

    suspend fun ask(key: String, model: String, webSearch: Boolean, title: String, year: String?): AiVerdict =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(endpoint)
                .header("Authorization", "Bearer $key")
                .header("X-Title", "MooseFlix")
                .post(requestBody(model, webSearch, title, year).toRequestBody("application/json".toMediaType()))
                .build()
            val (code, body) = try {
                http.newCall(request).execute().use { it.code to it.body?.string().orEmpty() }
            } catch (e: IOException) {
                throw AiException("Couldn't reach the AI service (${e.message ?: "network error"})")
            }
            parseResponse(code, body, model)
        }

    /** Turns OpenRouter's reply into a verdict, or an error that says what to fix. */
    fun parseResponse(code: Int, body: String, model: String): AiVerdict {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val error = (root?.get("error") as? JsonObject)?.text("message")
        if (code == 401) throw AiException("OpenRouter rejected the key. Check it under Settings.")
        if (code == 402) throw AiException("The OpenRouter account is out of credit.")
        if (code == 429) throw AiException("Too many requests just now. Try again in a minute.")
        if (code !in 200..299 || error != null) {
            throw AiException("The AI service said: ${error ?: "error $code"} (model \"$model\")")
        }
        val content = ((root?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject)
            ?.let { it["message"] as? JsonObject }?.text("content")
            ?: throw AiException("The AI service sent an empty answer")
        return parseVerdict(content)
    }

    /** Reads the model's answer. If it didn't keep to JSON, its words are shown as the consensus. */
    fun parseVerdict(content: String): AiVerdict {
        val start = content.indexOf('{')
        val end = content.lastIndexOf('}')
        val o = if (start in 0 until end) {
            runCatching { json.parseToJsonElement(content.substring(start, end + 1)) as? JsonObject }.getOrNull()
        } else null
        if (o == null) return AiVerdict(consensus = content.trim().take(900))
        return AiVerdict(
            imdb = o.text("imdb"),
            rottenTomatoes = o.text("rottenTomatoes"),
            audience = o.text("audience"),
            metacritic = o.text("metacritic"),
            // Search-backed models add link markers such as "[1]" or "[imdb.com]"; they are noise on a TV.
            consensus = o.text("consensus")?.replace(Regex("\\s*\\[[^\\]]{1,40}\\](\\([^)]*\\))?"), "")?.trim(),
        )
    }

    private fun JsonObject.text(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()
            ?.takeIf { it.isNotEmpty() && !it.equals("null", true) && !it.equals("n/a", true) }
}
