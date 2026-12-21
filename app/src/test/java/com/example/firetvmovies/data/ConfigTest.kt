package com.example.firetvmovies.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigTest {
    private val raw = listOf(
        Category("1", "EN - Action"), Category("2", "EN - Comedy"), Category("3", "Adult XXX"),
        Category("4", "Kids Cartoons"), Category("5", "Kids Movies"), Category("6", "Drama"),
        Category("7", "4K Action"),
    )

    @Test
    fun emptyObjectGivesDefaults() {
        assertEquals(AppConfig(), ConfigParser.parse("{}"))
    }

    @Test
    fun configFileInTheRepositoryIsValid() {
        ConfigParser.parse(java.io.File("../config/app.json").readText())
    }

    @Test
    fun plainPatternsMatchLookAlikeCharacters() {
        val m = NameMatcher(listOf("*4K*", "*UHD*"))
        assertTrue(m.matches("EN - Movies ⁴ᴷ"))      // superscript 4, superscript capital K
        assertTrue(m.matches("EN - Movies ⁴ᵏ"))      // superscript small k
        assertTrue(m.matches("EN - Movies 4ᴋ"))      // small-capital K
        assertTrue(m.matches("EN - Movies ４Ｋ"))    // full-width
        assertTrue(m.matches("Movies ᵁᴴᴰ"))
        assertTrue(m.matches("Plain 4k"))
        assertTrue(!m.matches("EN - Movies ᴴᴰ"))
        // A pattern written with the fancy characters also matches the plain spelling.
        assertTrue(NameMatcher(listOf("*⁴ᴷ*")).matches("Movies 4K"))
    }

    @Test
    fun accountsAndCuratedPlaylistsAreReadSeparately() {
        val c = ConfigParser.parse(
            """{"accounts": [{"name": "Main", "server": "a.test", "username": "u"}],
                "playlists": ["Hallmark Mysteries", "kids.json", {"name": "Old Style", "server": "b.test", "username": "v"}]}""",
        )
        assertEquals(listOf("main", "old-style"), c.playlists.map { it.id })
        assertEquals(listOf("hallmark-mysteries", "kids"), c.lists)
    }

    @Test
    fun parsesAPlaylistFile() {
        val def = ConfigParser.parseList("x", """{"name": "Night In", "titles": ["A", " ", "B*"], "sort": "added"}""")
        assertEquals(MovieListDef("x", "Night In", listOf("A", "B*"), "added"), def)
        assertEquals(MovieListDef("x", "x", emptyList(), "title"), ConfigParser.parseList("x", "{}"))
        assertThrows(ConfigException::class.java) { ConfigParser.parseList("x", "nope {") }
    }

    @Test
    fun playlistEntriesMatchWholeWordsIgnoringPunctuation() {
        val m = TitleMatcher(listOf("Murder, She Baked", "Darrow & Darrow", "Martha's Vineyard Myster*", "Mystery 101", "*Quinn*"))
        assertTrue(m.matches("EN - Murder She Baked: A Chocolate Chip Cookie Mystery (2015)"))
        assertTrue(m.matches("Darrow and Darrow 2: In the Key of Murder"))
        assertTrue(m.matches("Riddled with Deceit - A Marthas Vineyard Mystery [HD]"))
        assertTrue(m.matches("A Beautiful Place to Die: A Martha’s Vineyard Mysteries"))
        assertTrue(m.matches("MYSTERY 101: PLAYING DEAD"))
        assertTrue(m.matches("Francesca Quinn, PI"))
        assertTrue(!m.matches("Mystery 1010"))          // whole words only
        assertTrue(!m.matches("History 101"))
        assertTrue(!m.matches("Murder She Wrote"))
        assertTrue(TitleMatcher(listOf("", "*", " * ")).isEmpty)
    }

    @Test
    fun hallmarkMysteriesFileMatchesItsFranchisesAndNotLookAlikes() {
        val def = ConfigParser.parseList("hallmark-mysteries", java.io.File("../config/lists/hallmark-mysteries.json").readText())
        assertEquals("Hallmark Mysteries", def.name)
        val m = TitleMatcher(def.titles)
        for (title in listOf(
            "Aurora Teagarden Mysteries: A Bone to Pick (2015)",
            "Garage Sale Mystery: The Deadly Room",
            "Garage Sale Mysteries - Murder In D Minor",
            "Sweet Revenge: A Hannah Swensen Mystery",
            "EN - Crossword Mysteries: Abracadaver",
            "Dead Over Diamonds: Picture Perfect Mysteries",
            "Witness to Murder: A Darrow Mystery",
            "Signed Sealed Delivered: The Vows We Have Made",
            "Jane Doe - Now You See It Now You Dont",
            "Curious Caterer: Dying for Chocolate (2022)",
        )) assertTrue(title, m.matches(title))
        for (title in listOf("The Autopsy of Jane Doe", "Mystery Men", "Murder Mystery 2", "Hallmark Hall of Fame: The Lost Valentine")) {
            assertTrue(title, !m.matches(title))
        }
    }

    @Test
    fun cleanupStripsPrefixesFromCategoryNames() {
        val config = ConfigParser.parse(
            """{"categories": {"cleanup": ["^EN\\s*-\\s*"], "rename": {"EN - Comedy": "Laughs"}, "pin": ["Action"]}}""",
        )
        assertEquals(listOf("^EN\\s*-\\s*"), config.categoryCleanup)
        val out = CategoryRules.apply(raw, config)
        // "EN - Action" becomes "Action" and can be pinned by its clean name; the rename still wins.
        assertEquals(listOf("Action", "Laughs", "Adult XXX", "Kids Cartoons", "Kids Movies", "Drama", "4K Action"), out.map { it.name })
        assertEquals(setOf("1"), out.first().ids)
    }

    @Test
    fun parsesMovieTitleHideList() {
        assertEquals(listOf("*4K*"), ConfigParser.parse("""{"movies": {"hide": ["*4K*"]}}""").hideTitles)
    }

    @Test
    fun parsesEveryField() {
        val c = ConfigParser.parse(
            """{
              "appTitle": "Flix", "accentColor": "#FF0000", "posterColumns": 7, "catalogRefreshHours": 3,
              "playlists": [
                {"name": "Main Box", "server": "http://a.test:80", "username": "u1"},
                {"id": "b", "name": "Backup", "server": "b.test", "username": "u2", "password": "ignored"},
                {"name": "broken, no server"}
              ],
              "home": {"rows": ["recent", "category:Kids"], "rowLimit": 12},
              "categories": {
                "hide": ["Adult*"], "rename": {"Drama": "Serious"},
                "merge": [{"name": "Kids", "from": ["Kids*"]}], "pin": ["Kids"], "sort": "az"
              },
              "titleCleanup": ["\\[4K\\]"]
            }""",
        )
        assertEquals("Flix", c.appTitle)
        assertEquals("#FF0000", c.accentColor)
        assertEquals(7, c.posterColumns)
        assertEquals(3, c.catalogRefreshHours)
        assertEquals(
            listOf(PlaylistConfig("main-box", "Main Box", "http://a.test:80", "u1"), PlaylistConfig("b", "Backup", "b.test", "u2")),
            c.playlists,
        )
        assertEquals(listOf("recent", "category:Kids"), c.homeRows)
        assertEquals(12, c.rowLimit)
        assertEquals(listOf("Adult*"), c.hide)
        assertEquals(mapOf("Drama" to "Serious"), c.rename)
        assertEquals(listOf(MergeRule("Kids", listOf("Kids*"))), c.merge)
        assertEquals(listOf("Kids"), c.pin)
        assertEquals("az", c.sort)
        assertEquals(listOf("\\[4K\\]"), c.titleCleanup)
    }

    @Test
    fun outOfRangeNumbersAreClamped() {
        val c = ConfigParser.parse("""{"posterColumns": 40, "home": {"rowLimit": 1}, "catalogRefreshHours": 0}""")
        assertEquals(9, c.posterColumns)
        assertEquals(5, c.rowLimit)
        assertEquals(1, c.catalogRefreshHours)
    }

    @Test
    fun brokenJsonIsReported() {
        assertThrows(ConfigException::class.java) { ConfigParser.parse("""{"appTitle": "x",,}""") }
        assertThrows(ConfigException::class.java) { ConfigParser.parse("[]") }
    }

    @Test
    fun noRulesKeepsProviderOrder() {
        assertEquals(raw.map { it.name }, CategoryRules.apply(raw, AppConfig()).map { it.name })
    }

    @Test
    fun hideRenameMergePinAndSort() {
        val config = AppConfig(
            hide = listOf("adult*"),
            rename = mapOf("EN - *" to "ignored-by-order", "Drama" to "Serious"),
            merge = listOf(MergeRule("Kids", listOf("Kids*")), MergeRule("Action", listOf("*Action"))),
            pin = listOf("Serious", "Kids"),
            sort = "az",
        )
        val out = CategoryRules.apply(raw, config)
        assertEquals(listOf("Serious", "Kids", "Action", "ignored-by-order"), out.map { it.name })
        assertEquals(setOf("4", "5"), out.first { it.name == "Kids" }.ids)
        assertEquals(setOf("1", "7"), out.first { it.name == "Action" }.ids)
        assertEquals(setOf("6"), out.first { it.name == "Serious" }.ids)
        assertTrue(out.none { "3" in it.ids })
    }

    @Test
    fun categoriesRenamedToTheSameNameAreCombined() {
        val out = CategoryRules.apply(raw, AppConfig(rename = mapOf("EN - Action" to "Action", "4K Action" to "action")))
        assertEquals(setOf("1", "7"), out.first { it.name == "Action" }.ids)
        assertEquals(1, out.count { it.name.equals("action", true) })
    }

    @Test
    fun patternsTreatSpecialCharactersLiterally() {
        val m = NameMatcher(listOf("Sci-Fi (HD)", "*[4K]*"))
        assertTrue(m.matches("sci-fi (hd)"))
        assertTrue(m.matches("Movies [4K] new"))
        assertTrue(!m.matches("Sci-Fi HD"))
    }

    @Test
    fun cleansTitles() {
        val cleaner = TitleCleaner(listOf("\\[4K\\]", "^EN\\s*-\\s*", "(unclosed"))
        assertEquals("Heat", cleaner.clean("EN - Heat [4K]"))
        assertEquals("Heat 2", cleaner.clean("Heat   [4k]  2"))
        assertEquals("[4K]", cleaner.clean("[4K]")) // never leaves a blank title
        assertEquals("Same", TitleCleaner(emptyList()).clean("Same"))
    }

    @Test
    fun moviesSurviveASaveAndLoadRoundTrip() {
        val movies = listOf(
            Movie(1, "A \"quoted\" title", "http://img/1.jpg", "7.5", "mkv", "5", 1700000000),
            Movie(2, "Bare", null, null, "mp4", null, 0),
        )
        val out = java.io.StringWriter()
        XtreamParser.writeMovies(movies, out)
        assertEquals(movies, XtreamParser.parseMovies(out.toString()))
    }
}
