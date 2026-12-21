package com.example.firetvmovies.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A provider account listed in the config file. The password is never in the file. */
data class PlaylistConfig(val id: String, val name: String, val server: String, val username: String)

data class MergeRule(val name: String, val from: List<String>)

/** Everything that config/app.json can change. Every field has a default, so a partial file works. */
data class AppConfig(
    val appTitle: String = "My Movies",
    val accentColor: String? = null,
    val posterColumns: Int = 6,
    val catalogRefreshHours: Int = 12,
    /** Provider accounts ("accounts" in the file). */
    val playlists: List<PlaylistConfig> = emptyList(),
    /** Curated playlists to show ("playlists" in the file): ids of files in config/lists/. */
    val lists: List<String> = emptyList(),
    val homeRows: List<String> = listOf("continue", "favorites", "recent"),
    val rowLimit: Int = 30,
    val hide: List<String> = emptyList(),
    val rename: Map<String, String> = emptyMap(),
    val merge: List<MergeRule> = emptyList(),
    val pin: List<String> = emptyList(),
    val sort: String = "provider",
    /** Patterns removed from category names, such as a leading "EN - ". */
    val categoryCleanup: List<String> = emptyList(),
    val titleCleanup: List<String> = emptyList(),
    /** Movies whose title matches any of these are hidden everywhere. */
    val hideTitles: List<String> = emptyList(),
)

class ConfigException(message: String) : Exception(message)

object ConfigParser {
    private val json = Json { isLenient = true }

    fun parse(text: String): AppConfig {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            throw ConfigException("The config file isn't valid JSON: ${e.message?.lineSequence()?.firstOrNull()}")
        } ?: throw ConfigException("The config file must be a JSON object")

        val d = AppConfig()
        val home = root.obj("home")
        val cats = root.obj("categories")
        return AppConfig(
            appTitle = root.str("appTitle") ?: d.appTitle,
            accentColor = root.str("accentColor"),
            posterColumns = (root.int("posterColumns") ?: d.posterColumns).coerceIn(3, 9),
            catalogRefreshHours = (root.int("catalogRefreshHours") ?: d.catalogRefreshHours).coerceAtLeast(1),
            // Accounts live under "accounts". Objects under "playlists" are still read as accounts,
            // because that is where they lived before curated playlists took that name.
            playlists = (root.list("accounts") + root.list("playlists")).mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val name = o.str("name") ?: return@mapNotNull null
                val server = o.str("server") ?: return@mapNotNull null
                val username = o.str("username") ?: return@mapNotNull null
                PlaylistConfig(o.str("id") ?: slug(name), name, server, username)
            }.distinctBy { it.id },
            lists = root.list("playlists").mapNotNull { e ->
                (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }
            }.map { listId(it) }.distinct(),
            homeRows = home?.strings("rows") ?: d.homeRows,
            rowLimit = (home?.int("rowLimit") ?: d.rowLimit).coerceIn(5, 100),
            hide = cats?.strings("hide") ?: d.hide,
            rename = cats?.obj("rename")?.mapNotNull { (k, v) ->
                (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.let { k to it }
            }?.toMap() ?: d.rename,
            merge = cats?.list("merge")?.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val name = o.str("name") ?: return@mapNotNull null
                MergeRule(name, o.strings("from") ?: emptyList())
            } ?: d.merge,
            pin = cats?.strings("pin") ?: d.pin,
            sort = cats?.str("sort") ?: d.sort,
            categoryCleanup = cats?.strings("cleanup") ?: d.categoryCleanup,
            titleCleanup = root.strings("titleCleanup") ?: d.titleCleanup,
            hideTitles = root.obj("movies")?.strings("hide") ?: d.hideTitles,
        )
    }

    /** "Hallmark Mysteries" and "hallmark-mysteries.json" both name the file hallmark-mysteries.json. */
    fun listId(text: String): String = slug(text.removeSuffix(".json"))

    /** Reads a curated playlist file. */
    fun parseList(id: String, text: String): MovieListDef {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            throw ConfigException("Playlist \"$id\" isn't valid JSON: ${e.message?.lineSequence()?.firstOrNull()}")
        } ?: throw ConfigException("Playlist \"$id\" must be a JSON object")
        return MovieListDef(
            id = id,
            name = root.str("name") ?: id,
            titles = root.strings("titles") ?: emptyList(),
            sort = root.str("sort") ?: "title",
        )
    }

    private fun slug(name: String) = name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "playlist" }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.int(key: String): Int? = str(key)?.toDoubleOrNull()?.toInt()
    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.list(key: String): List<JsonElement> = (this[key] as? JsonArray) ?: emptyList()
    private fun JsonObject.strings(key: String): List<String>? = (this[key] as? JsonArray)?.mapNotNull { e ->
        (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * Matches names against patterns where `*` stands for any text. Case is ignored.
 *
 * Providers often write tags in look-alike characters ("⁴ᴷ", "ᴴᴰ", "ꜰʜᴅ", "４Ｋ"). Both the name
 * and the pattern are also compared in plain form, so "*4K*" matches every such spelling.
 */
class NameMatcher(patterns: List<String>) {
    private val raw = patterns.map { toRegex(it) }
    private val plain = patterns.map { toRegex(plainText(it)) }

    val isEmpty: Boolean get() = raw.isEmpty()

    fun matches(name: String): Boolean = indexOf(name) >= 0

    fun indexOf(name: String): Int {
        val trimmed = name.trim()
        val i = raw.indexOfFirst { it.matches(trimmed) }
        if (i >= 0) return i
        val simple = plainText(trimmed)
        return plain.indexOfFirst { it.matches(simple) }
    }

    companion object {
        fun toRegex(pattern: String): Regex =
            pattern.trim().split("*").joinToString(".*") { Regex.escape(it) }.toRegex(RegexOption.IGNORE_CASE)

        private const val SMALL_CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡʏᴢ"
        private const val SMALL_CAPS_PLAIN = "ABCDEFGHIJKLMNOPQRSTUVWYZ"

        /** Turns superscripts, full-width forms and small capitals into ordinary letters and digits. */
        fun plainText(text: String): String {
            val normalized = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)
            if (normalized.none { it in SMALL_CAPS }) return normalized
            return buildString(normalized.length) {
                for (ch in normalized) {
                    val i = SMALL_CAPS.indexOf(ch)
                    append(if (i >= 0) SMALL_CAPS_PLAIN[i] else ch)
                }
            }
        }
    }
}

/** A curated playlist as written in its file: a name and the titles that belong to it. */
data class MovieListDef(val id: String, val name: String, val titles: List<String>, val sort: String = "title")

/**
 * Decides whether a movie title belongs to a curated playlist.
 *
 * An entry matches when the title contains it as whole words, so "Aurora Teagarden" matches
 * "EN - Aurora Teagarden Mysteries: A Bone to Pick (2015)". Case, punctuation and look-alike
 * characters are ignored. `*` inside an entry stands for any text.
 */
class TitleMatcher(entries: List<String>) {
    private val plain = ArrayList<String>()
    private val wild = ArrayList<Regex>()

    init {
        for (entry in entries) {
            val e = normalize(entry, keepStars = true)
            if (e.isBlank() || e.all { it == '*' || it == ' ' }) continue
            if ('*' !in e) plain += " $e "
            else {
                val parts = e.split('*').map { it.trim() }
                val body = parts.filter { it.isNotEmpty() }.joinToString(".*") { Regex.escape(it) }
                val start = if (parts.first().isEmpty()) "" else " "
                val end = if (parts.last().isEmpty()) "" else " "
                wild += Regex(start + body + end)
            }
        }
    }

    val isEmpty: Boolean get() = plain.isEmpty() && wild.isEmpty()

    fun matches(title: String): Boolean {
        val t = " " + normalize(title, keepStars = false) + " "
        return plain.any { it in t } || wild.any { it.containsMatchIn(t) }
    }

    companion object {
        private val apostrophes = Regex("['’`]")
        private val notWord = Regex("[^\\p{L}\\p{N}]+")
        private val notWordOrStar = Regex("[^\\p{L}\\p{N}*]+")

        fun normalize(text: String, keepStars: Boolean): String =
            NameMatcher.plainText(text).lowercase()
                .replace(apostrophes, "")
                .replace("&", " and ")
                .replace(if (keepStars) notWordOrStar else notWord, " ")
                .trim()
    }
}

/** A category as shown in the app. It can stand for several of the provider's categories. */
data class DisplayCategory(val name: String, val ids: Set<String>)

object CategoryRules {
    /**
     * Applies the config's category rules in this order: merge, hide, rename, clean-up,
     * then ordering (pinned first, the rest in provider order or A–Z).
     */
    fun apply(raw: List<Category>, config: AppConfig): List<DisplayCategory> {
        val remaining = raw.toMutableList()
        val result = ArrayList<DisplayCategory>()

        for (rule in config.merge) {
            val matcher = NameMatcher(rule.from)
            val taken = remaining.filter { matcher.matches(it.name) }
            if (taken.isEmpty()) continue
            remaining.removeAll(taken)
            result += DisplayCategory(rule.name, taken.map { it.id }.toSet())
        }

        val hide = NameMatcher(config.hide)
        val renames = config.rename.map { (from, to) -> NameMatcher(listOf(from)) to to }
        val cleaner = TitleCleaner(config.categoryCleanup)
        for (c in remaining) {
            if (hide.matches(c.name)) continue
            // An explicit rename wins; otherwise the clean-up patterns tidy the provider's name.
            val name = renames.firstOrNull { it.first.matches(c.name) }?.second ?: cleaner.clean(c.name.trim())
            result += DisplayCategory(name, setOf(c.id))
        }

        // Categories that end up with the same name are shown as one.
        val combined = LinkedHashMap<String, DisplayCategory>()
        for (c in result) {
            val key = c.name.lowercase()
            combined[key] = combined[key]?.let { it.copy(ids = it.ids + c.ids) } ?: c
        }

        val pin = NameMatcher(config.pin)
        val (pinned, rest) = combined.values.partition { pin.matches(it.name) }
        val orderedRest = if (config.sort.equals("az", true)) rest.sortedBy { it.name.lowercase() } else rest
        return pinned.sortedBy { pin.indexOf(it.name) } + orderedRest
    }
}

/** Strips clutter such as "[4K]" or "EN - " from titles, using the config's patterns. */
class TitleCleaner(patterns: List<String>) {
    private val regexes = patterns.mapNotNull { runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrNull() }
    private val spaces = Regex("\\s{2,}")

    fun clean(title: String): String {
        if (regexes.isEmpty()) return title
        var out = title
        for (r in regexes) out = r.replace(out, " ")
        out = spaces.replace(out, " ").trim()
        return out.ifEmpty { title }
    }
}
