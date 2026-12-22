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

open class AiException(message: String) : Exception(message)

/** The service replied, but with nothing usable; asking again is worthwhile. */
class IncompleteAnswer(message: String) : AiException(message)

/** The OpenRouter key. It is typed on the TV and kept only on the device, never in the config. */
class AiKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("ai", Context.MODE_PRIVATE)

    fun key(): String? = prefs.getString("key", null)?.takeIf { it.isNotBlank() }

    /** The passphrase that opens the encrypted keys, kept so later pulls need no typing. */
    fun passphrase(): String? = prefs.getString("passphrase", null)?.takeIf { it.isNotBlank() }

    fun savePassphrase(passphrase: String) = prefs.edit().putString("passphrase", passphrase.trim()).apply()

    fun save(key: String?) {
        val clean = key?.trim().orEmpty()
        if (clean.isEmpty()) prefs.edit().remove("key").apply() else prefs.edit().putString("key", clean).apply()
    }
}

/**
 * Opens config/secrets.enc: keys that a GitHub workflow encrypted with a passphrase so they can
 * sit in the public repository. See scripts/publish-secrets.py for the format.
 */
object SecretBox {
    class WrongPassphrase : Exception("That passphrase doesn't open the keys. Check it and try again.")

    /** The keys in the file, by name ("openrouter"). */
    fun open(text: String, passphrase: String): Map<String, String> {
        val box = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            ?: throw AiException("The encrypted keys file couldn't be read")
        fun field(name: String) = (box[name] as? JsonPrimitive)?.content
            ?: throw AiException("The encrypted keys file is incomplete")
        if (field("v") != "1" || field("kdf") != "pbkdf2-sha256") {
            throw AiException("The encrypted keys file needs a newer version of the app")
        }
        val iterations = field("iterations").toIntOrNull()?.takeIf { it in 1..5_000_000 }
            ?: throw AiException("The encrypted keys file is incomplete")
        fun bytes(name: String) = try {
            android.util.Base64.decode(field(name), android.util.Base64.DEFAULT)
        } catch (e: IllegalArgumentException) {
            throw AiException("The encrypted keys file is damaged")
        }
        val key = pbkdf2(passphrase.trim().toByteArray(Charsets.UTF_8), bytes("salt"), iterations)
        val plain = try {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                javax.crypto.Cipher.DECRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(key, "AES"),
                javax.crypto.spec.GCMParameterSpec(128, bytes("nonce")),
            )
            cipher.doFinal(bytes("data"))
        } catch (e: java.security.GeneralSecurityException) {
            throw WrongPassphrase()
        }
        val secrets = runCatching { Json.parseToJsonElement(String(plain, Charsets.UTF_8)) as? JsonObject }.getOrNull()
            ?: throw AiException("The encrypted keys file is damaged")
        return secrets.mapNotNull { (name, value) -> (value as? JsonPrimitive)?.content?.let { name to it } }.toMap()
    }

    /** PBKDF2-HMAC-SHA256 for a 32-byte key. Written out because older Fire TVs lack the built-in one. */
    fun pbkdf2(passphrase: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(passphrase, "HmacSHA256"))
        mac.update(salt)
        var u = mac.doFinal(byteArrayOf(0, 0, 0, 1)) // one 32-byte block is the whole key
        val out = u.copyOf()
        for (i in 1 until iterations) {
            u = mac.doFinal(u)
            for (j in out.indices) out[j] = (out[j].toInt() xor u[j].toInt()).toByte()
        }
        return out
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
        "You report how a film or TV series was received. Reply with one JSON object and nothing else, with these keys: " +
            "\"imdb\" (the IMDb rating, like \"7.8/10\"), \"rottenTomatoes\" (the Tomatometer, like \"92%\"), " +
            "\"audience\" (the Rotten Tomatoes audience score, like \"88%\"), \"metacritic\" (like \"74/100\"), " +
            "\"consensus\" (two or three plain sentences on what critics and audiences agreed on, with no spoilers). " +
            "Use null for any score you cannot establish, and for a Rotten Tomatoes score when the site lists " +
            "no reviews (never \"0%\" for that). Never guess a score. Do not repeat the scores in \"consensus\". " +
            "If you cannot identify the film, set every score to null and say so in \"consensus\"."

    fun requestBody(model: String, webSearch: Boolean, title: String, year: String?, series: Boolean = false): String = buildJsonObject {
        put("model", model)
        put("temperature", 0.2)
        // Room for the model's own reasoning as well as the answer; 700 cut some answers short.
        put("max_tokens", 2000)
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", INSTRUCTIONS) })
            add(buildJsonObject {
                put("role", "user")
                put("content", (if (series) "TV series: " else "Film: ") + title + (if (year != null) " ($year)" else ""))
            })
        })
        if (webSearch) {
            put("plugins", buildJsonArray { add(buildJsonObject { put("id", "web") }) })
        }
    }.toString()

    suspend fun ask(key: String, model: String, webSearch: Boolean, title: String, year: String?, series: Boolean = false): AiVerdict =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(endpoint)
                .header("Authorization", "Bearer $key")
                .header("X-Title", "MooseFlix")
                .post(requestBody(model, webSearch, title, year, series).toRequestBody("application/json".toMediaType()))
                .build()
            fun send(): AiVerdict {
                val (code, body) = try {
                    http.newCall(request).execute().use { it.code to it.body?.string().orEmpty() }
                } catch (e: IOException) {
                    throw AiException("Couldn't reach the AI service (${e.message ?: "network error"})")
                }
                return parseResponse(code, body, model)
            }
            // Models now and then return nothing or stop mid-answer; a second try usually works.
            try {
                send()
            } catch (e: IncompleteAnswer) {
                try {
                    send()
                } catch (again: IncompleteAnswer) {
                    throw AiException(again.message ?: "The AI didn't finish its answer. Try again.")
                }
            }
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
        val choice = (root?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject
        val content = choice?.let { it["message"] as? JsonObject }?.text("content")
            ?: throw IncompleteAnswer("The AI sent an empty answer. Try again.")
        val verdict = parseVerdict(content)
        // An answer that begins as JSON but doesn't parse was cut off; its fragment is not worth showing.
        val looksLikeJson = content.trimStart().let { it.startsWith("{") || it.startsWith("```") }
        if (verdict.scores.isEmpty() && looksLikeJson && verdict.consensus == content.trim().take(900)) {
            throw IncompleteAnswer("The AI's answer was cut off. Try again.")
        }
        return verdict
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
