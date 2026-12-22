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
    /** Show a film once however many copies the provider has; the copies are listed on its page. */
    val groupVersions: Boolean = true,
    /** Which copy stands for the film: name patterns matched against its title and category, best first. */
    val preferVersions: List<String> = emptyList(),
    /** The OpenRouter model the Ask AI button uses, and whether it may search the web for scores. */
    val aiModel: String = "anthropic/claude-sonnet-4.5",
    val aiWebSearch: Boolean = true,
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
            groupVersions = (root.obj("movies")?.get("groupVersions") as? JsonPrimitive)
                ?.content?.toBooleanStrictOrNull() ?: d.groupVersions,
            preferVersions = root.obj("movies")?.strings("preferVersions") ?: d.preferVersions,
            aiModel = root.obj("ai")?.str("model")?.trim()?.takeIf { it.isNotEmpty() } ?: d.aiModel,
            aiWebSearch = (root.obj("ai")?.get("webSearch") as? JsonPrimitive)
                ?.content?.toBooleanStrictOrNull() ?: d.aiWebSearch,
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

/** A provider's movie title boiled down for matching: its words, its bare title, and its year if it shows one. */
class TitleKey(val words: String, val core: String, val year: Int?)

/**
 * Decides whether a movie title belongs to a curated playlist. Entries come in two kinds.
 *
 * A series entry has no year, such as "Aurora Teagarden". It matches when the title contains it
 * as whole words, so it also matches "EN - Aurora Teagarden Mysteries: A Bone to Pick (2015)".
 * `*` inside it stands for any text.
 *
 * A single-film entry ends with a year, such as "Heat (1995)". It matches only that film: the
 * provider's title, with tags and language prefixes removed, has to be the same title, and if
 * the provider shows a year it has to be within one year of the entry's. That keeps "Heat"
 * from matching "Dead Heat" and the 1990 "Total Recall" from matching the 2012 remake.
 *
 * Case, punctuation, accents and look-alike characters are ignored throughout.
 */
class TitleMatcher(entries: List<String>) {
    private class Exact(val index: Int, val year: Int, val full: String)

    private val plain = ArrayList<Pair<String, Int>>()
    private val wild = ArrayList<Pair<Regex, Int>>()
    private val exactByTitle = HashMap<String, MutableList<Exact>>()
    /** Shorter forms of a film's title ("Leon" for "Leon: The Professional"); used only when the year agrees. */
    private val exactByPart = HashMap<String, MutableList<Exact>>()
    private val exactLong = ArrayList<Exact>()

    init {
        entries.forEachIndexed { index, entry ->
            val film = filmEntry.matchEntire(entry.trim())
            if (film != null) {
                val title = film.groupValues[1]
                val exact = Exact(index, film.groupValues[2].toInt(), bare(normalize(title, keepStars = false)))
                if (exact.full.isEmpty()) return@forEachIndexed
                exactByTitle.getOrPut(exact.full) { ArrayList() } += exact
                if (' ' in exact.full) exactLong += exact
                for (part in title.split(subtitleBreak)) {
                    val p = bare(normalize(part, keepStars = false))
                    if (p.length >= 4 && p != exact.full) exactByPart.getOrPut(p) { ArrayList() } += exact
                }
                return@forEachIndexed
            }
            val e = normalize(entry, keepStars = true)
            if (e.isBlank() || e.all { it == '*' || it == ' ' }) return@forEachIndexed
            if ('*' !in e) plain += " $e " to index
            else {
                val parts = e.split('*').map { it.trim() }
                val body = parts.filter { it.isNotEmpty() }.joinToString(".*") { Regex.escape(it) }
                val start = if (parts.first().isEmpty()) "" else " "
                val end = if (parts.last().isEmpty()) "" else " "
                wild += Regex(start + body + end) to index
            }
        }
    }

    val isEmpty: Boolean get() = plain.isEmpty() && wild.isEmpty() && exactByTitle.isEmpty()

    fun matches(title: String): Boolean = matchIndex(key(title)) >= 0

    /** The position in the playlist of the first entry this title matches, or -1. */
    fun matchIndex(key: TitleKey): Int {
        var best = Int.MAX_VALUE
        fun yearFits(e: Exact) = key.year == null || kotlin.math.abs(key.year - e.year) <= 1

        exactByTitle[key.core]?.forEach { if (yearFits(it) && it.index < best) best = it.index }
        if (key.year != null) {
            exactByPart[key.core]?.forEach { if (yearFits(it) && it.index < best) best = it.index }
            // "Indiana Jones and the Raiders of the Lost Ark" for "Raiders of the Lost Ark".
            for (e in exactLong) {
                if (e.index < best && yearFits(e) && key.core.endsWith(" " + e.full)) best = e.index
            }
        }
        if (plain.isNotEmpty() || wild.isNotEmpty()) {
            val t = " " + key.words + " "
            for ((text, index) in plain) if (index < best && text in t) best = index
            for ((regex, index) in wild) if (index < best && regex.containsMatchIn(t)) best = index
        }
        return if (best == Int.MAX_VALUE) -1 else best
    }

    companion object {
        private val filmEntry = Regex("^(.*\\S)\\s*\\(((?:19|20)\\d{2})\\)$")
        private val subtitleBreak = Regex(":\\s+|\\s+-\\s+")
        private val apostrophes = Regex("['’`]")
        private val accents = Regex("\\p{M}+")
        private val acronymDot = Regex("(?<![\\p{L}\\p{N}])(\\p{L})\\.")
        private val notWord = Regex("[^\\p{L}\\p{N}]+")
        private val notWordOrStar = Regex("[^\\p{L}\\p{N}*]+")
        private val yearInBrackets = Regex("\\(((?:19|20)\\d{2})\\)")
        private val bracketed = Regex("\\[[^\\]]*\\]|\\([^)]*\\)|\\{[^}]*\\}")
        // "EN - ", "4K | ", a catalogue number such as "22 - ", and any of them in a row.
        private val languagePrefix = Regex("^\\s*(?:(?:[A-Z]{2,3}|[48]K|3D)\\s*[-|:•]\\s*|\\d+\\s+-\\s+)+")
        private val leadingArticle = Regex("^(the|a|an) ")
        private val tags = setOf(
            "4k", "8k", "uhd", "fhd", "hd", "sd", "hdr", "hevc", "h264", "h265", "x264", "x265",
            "2160p", "1080p", "720p", "480p", "multi", "dual", "sub", "subs", "dubbed", "bluray", "remastered",
        )

        fun normalize(text: String, keepStars: Boolean): String {
            // "2½" would otherwise run together as "21/2".
            val plainText = NameMatcher.plainText(text.replace("½", " 1/2"))
            return java.text.Normalizer.normalize(plainText, java.text.Normalizer.Form.NFD)
                .replace(accents, "")
                .lowercase()
                .replace(apostrophes, "")
                .replace(acronymDot, "$1")
                .replace("&", " and ")
                .replace(if (keepStars) notWordOrStar else notWord, " ")
                .trim()
        }

        private fun bare(normalized: String): String = normalized.replace(leadingArticle, "")

        /** Works out a provider title's words, bare title and year once, so several playlists can share it. */
        fun key(title: String): TitleKey {
            val words = normalize(title, keepStars = false)
            var year = yearInBrackets.findAll(title).lastOrNull()?.groupValues?.get(1)?.toInt()
            val stripped = NameMatcher.plainText(title).replace(bracketed, " ").replace(languagePrefix, "")
            val tokens = normalize(stripped, keepStars = false).split(' ').filter { it.isNotEmpty() }.toMutableList()
            while (tokens.size > 1 && tokens.last() in tags) tokens.removeAt(tokens.size - 1)
            if (year == null && tokens.size > 1) {
                val last = tokens.last().toIntOrNull()
                if (last != null && tokens.last().length == 4 && last in 1900..2035) {
                    year = last
                    tokens.removeAt(tokens.size - 1)
                }
            }
            while (tokens.size > 1 && tokens.last() in tags) tokens.removeAt(tokens.size - 1)
            return TitleKey(words, bare(tokens.joinToString(" ")), year)
        }
    }
}

/**
 * Works out which catalogue entries are copies of the same film. Two entries are the same film
 * when their titles agree once language prefixes, bracketed tags and quality words are removed,
 * and their years agree. An entry that shows no year joins the film of that title when the
 * catalogue has exactly one year for it; with two (an original and a remake) it stays apart.
 */
object VersionGroups {
    /** One key per title, in the same order; equal keys mean the same film. */
    fun keys(titles: List<String>): List<String> {
        val parsed = titles.map { TitleMatcher.key(it) }
        val years = HashMap<String, MutableSet<Int>>()
        for (k in parsed) if (k.year != null) years.getOrPut(k.core) { HashSet() } += k.year
        return parsed.mapIndexed { i, k ->
            // A title with nothing left after stripping can't be compared, so it stays on its own.
            if (k.core.isBlank()) return@mapIndexed "#$i"
            val year = k.year ?: years[k.core]?.singleOrNull()
            "${k.core}|${year ?: ""}"
        }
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
