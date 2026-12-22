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
    fun filmEntriesMatchOnlyThatFilm() {
        val m = TitleMatcher(listOf("Heat (1995)", "Big (1988)", "Total Recall (1990)", "The Thing (1982)", "Léon: The Professional (1994)",
            "Raiders of the Lost Ark (1981)", "E.T. the Extra-Terrestrial (1982)", "Se7en (1995)", "Face/Off (1997)", "Thelma & Louise (1991)"))
        for (title in listOf(
            "Heat (1995)", "EN - Heat (1995) [4K]", "Heat 1995", "HEAT", "EN| Heat ⁴ᴷ (1995)",
            "Big (1988)", "Total Recall (1990)", "Thing (1982)", "The Thing",
            "Leon (1994)", "Leon: The Professional (1994)", "The Professional (1994)", "Léon (1995)",
            "Indiana Jones and the Raiders of the Lost Ark (1981)",
            "E.T. The Extra Terrestrial (1982)", "ET the Extra-Terrestrial (1982)",
            "Se7en (1995)", "Face Off (1997)", "Thelma and Louise (1991)",
        )) assertTrue(title, m.matches(title))
        for (title in listOf(
            "Dead Heat (1988)", "Heat (1986)", "The Heat (2013)", "Heat 2",
            "Big Business (1988)", "The Big Blue (1988)", "Big Top Pee-wee (1988)", "Mr. Big (1988)",
            "Total Recall (2012)", "The Thing (2011)", "The Professional (1981)", "Leon", "The Professional",
            "Raiders of the Lost Ark: The Adaptation (2015)", "Seven Samurai (1954)",
        )) assertTrue(title, !m.matches(title))
    }

    @Test
    fun titleKeyFindsYearAndStripsTags() {
        fun k(t: String) = TitleMatcher.key(t).let { it.core to it.year }
        assertEquals("heat" to 1995, k("EN - Heat (1995) [4K]"))
        assertEquals("heat" to 1995, k("Heat 1995 HD"))
        assertEquals("blade runner 2049" to null, k("Blade Runner 2049"))    // not a plausible year, so it stays in the title
        assertEquals("blade runner 2049" to 2017, k("Blade Runner 2049 (2017)"))
        assertEquals("2001 a space odyssey" to 1968, k("2001: A Space Odyssey (1968)"))
        assertEquals("1917" to null, k("1917"))
        assertEquals("la confidential" to null, k("L.A. Confidential"))
    }

    @Test
    fun decadePlaylistFilesAreValidAndFindTheirFilms() {
        val eighties = ConfigParser.parseList("top-80s-movies", java.io.File("../config/lists/top-80s-movies.json").readText())
        val nineties = ConfigParser.parseList("top-90s-movies", java.io.File("../config/lists/top-90s-movies.json").readText())
        assertEquals("Top 80's Movies", eighties.name)
        assertEquals("Top 90's Movies", nineties.name)
        assertEquals("listed", eighties.sort)
        val m80 = TitleMatcher(eighties.titles)
        val m90 = TitleMatcher(nineties.titles)
        for (t in listOf("Back to the Future (1985)", "Star Wars: Episode V - The Empire Strikes Back (1980)", "Aliens (1986)",
            "The Naked Gun (1988)", "Rocky IV (1985)", "Batman (1989)", "EN - Die Hard (1988)")) assertTrue(t, m80.matches(t))
        for (t in listOf("The Matrix (1999)", "Terminator 2 (1991)", "Pulp Fiction (1994)", "Seven (1995)",
            "Naked Gun 2 1/2: The Smell of Fear (1991)", "Mission Impossible (1996)", "Titanic (1997)")) assertTrue(t, m90.matches(t))
        for (t in listOf("Batman (2022)", "Alien (1979)", "Aliens vs Predator: Requiem (2007)", "Ghostbusters (2016)", "The Matrix Reloaded (2003)",
            "Die Hard 2 (1990)", "Footloose (2011)")) assertTrue(t, !m80.matches(t))
        for (t in listOf("Titanic (1953)", "Scream (2022)", "Jumanji: Welcome to the Jungle (2017)", "Aladdin (2019)", "The Lion King (2019)",
            "Mulan (2020)", "Total Recall (2012)")) assertTrue(t, !m90.matches(t))
        // Listed order is by year, so the first matches are the 1980 and 1990 films.
        assertTrue(m80.matchIndex(TitleMatcher.key("The Shining (1980)")) < m80.matchIndex(TitleMatcher.key("Batman (1989)")))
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

    @Test
    fun `copies of a film share a key whatever their prefix, tags or quality`() {
        val keys = VersionGroups.keys(listOf(
            "Heat (1995)", "EN - Heat (1995) [4K]", "4K - Heat 1995", "EN - 4K - Heat (1995) HEVC", "Heat",
            "Dead Heat (1988)", "Heat (1986)",
            "Total Recall (1990)", "Total Recall (2012)", "Total Recall",
            "The Matrix", "Matrix [1080p]",
        ))
        assertEquals(1, keys.subList(0, 4).toSet().size)
        // "Heat" with no year can't be placed: the catalogue has a 1995 and a 1986 film of that name.
        assertEquals(4, keys.subList(0, 7).toSet().size)
        assertEquals(3, keys.subList(7, 10).toSet().size)
        assertEquals(keys[10], keys[11])
    }

    @Test
    fun `a title with no year joins the only film of that name`() {
        val keys = VersionGroups.keys(listOf("Gladiator (2000)", "FR - Gladiator", "Gladiator 4K"))
        assertEquals(1, keys.toSet().size)
    }

    @Test
    fun `grouping settings are read from the config`() {
        assertTrue(ConfigParser.parse("{}").groupVersions)
        val c = ConfigParser.parse("""{"movies": {"groupVersions": false, "preferVersions": ["*4K*", "EN -*"]}}""")
        assertEquals(false, c.groupVersions)
        assertEquals(listOf("*4K*", "EN -*"), c.preferVersions)
    }

    @Test
    fun `update information is read and the apk is found next to it`() {
        val base = "https://example.test/apk/version.json"
        val info = Updater.parse("""{"versionCode": 9999, "versionName": "9.9", "apk": "my-movies.apk", "sha256": "ABCD"}""", base)
        assertEquals(9999, info.versionCode)
        assertEquals("https://example.test/apk/my-movies.apk", info.apkUrl)
        assertEquals("abcd", info.sha256)
        assertTrue(info.isNewer)
        val same = Updater.parse("""{"versionCode": 1, "apk": "https://other.test/a.apk"}""", base)
        assertEquals("https://other.test/a.apk", same.apkUrl)
        assertEquals(false, same.isNewer)
        assertEquals(null, same.sha256)
        assertTrue(runCatching { Updater.parse("not json", base) }.exceptionOrNull() is UpdateException)
        assertTrue(runCatching { Updater.parse("{}", base) }.exceptionOrNull() is UpdateException)
    }

    @Test
    fun `a catalogue number in front of a title is not part of the film's name`() {
        val keys = VersionGroups.keys(listOf(
            "22 - Heat (1995)", "Heat (1995)", "EN - 1048 - Heat (1995) [4K]", "VOD | 7 - Heat 1995",
            "3-Iron (2004)", "Iron (2004)", "1917 (2019)", "2001: A Space Odyssey (1968)", "A Space Odyssey (1968)",
        ))
        assertEquals(1, keys.subList(0, 4).toSet().size)
        assertEquals(5, keys.subList(4, 9).toSet().size)
        val list = TitleMatcher(listOf("Heat (1995)", "Seven (1995)"))
        assertTrue(list.matches("22 - Heat (1995)"))
        assertTrue(list.matches("EN - 310 - Seven (1995)"))
        assertEquals(false, list.matches("22 - Dead Heat (1988)"))
    }

    @Test
    fun `an AI answer is read whether or not it keeps to plain JSON`() {
        val tidy = AiClient.parseVerdict("""{"imdb":"8.3/10","rottenTomatoes":"88%","audience":"94%","metacritic":null,"consensus":"A classic [imdb.com](https://x.y)."}""")
        assertEquals("8.3/10", tidy.imdb)
        assertEquals(null, tidy.metacritic)
        assertEquals("A classic.", tidy.consensus)
        assertEquals(listOf("IMDb", "Rotten Tomatoes", "RT audience"), tidy.scores.map { it.first })
        val prose = AiClient.parseVerdict("I could not find that film.")
        assertEquals("I could not find that film.", prose.consensus)
        assertTrue(prose.scores.isEmpty())
    }

    @Test
    fun `AI service errors say what to fix`() {
        fun failure(code: Int, body: String) =
            runCatching { AiClient.parseResponse(code, body, "some/model") }.exceptionOrNull()?.message ?: ""
        assertTrue("key" in failure(401, """{"error":{"message":"No auth"}}"""))
        assertTrue("credit" in failure(402, "{}"))
        assertTrue("not a valid model" in failure(400, """{"error":{"message":"some/model is not a valid model ID"}}"""))
        assertTrue("empty" in failure(200, """{"choices":[]}"""))
        // Seen from real models: no content at all, and an answer that stops mid-JSON.
        assertTrue("empty" in failure(200, """{"choices":[{"finish_reason":"length","message":{"content":null}}]}"""))
        assertTrue("cut off" in failure(200, """{"choices":[{"finish_reason":"length","message":{"content":"```json\n{\n  \"imdb\": \"8.3/10\",\n  \"rottenTom"}}]}"""))
        // Also seen: the answer wrapped in a code fence, which is fine.
        val fenced = AiClient.parseResponse(200, """{"choices":[{"message":{"content":"```json\n{\"imdb\": \"6.6/10\", \"rottenTomatoes\": null, \"consensus\": \"Light fare.\"}\n```"}}]}""", "m/x")
        assertEquals("6.6/10", fenced.imdb)
        assertEquals("Light fare.", fenced.consensus)
    }

    @Test
    fun `the AI model and web search come from the config`() {
        assertTrue(ConfigParser.parse("{}").aiWebSearch)
        val c = ConfigParser.parse("""{"ai": {"model": "openai/gpt-5", "webSearch": false}}""")
        assertEquals("openai/gpt-5", c.aiModel)
        assertEquals(false, c.aiWebSearch)
        assertTrue("\"plugins\"" !in AiClient.requestBody(c.aiModel, c.aiWebSearch, "Heat", "1995"))
        assertTrue("Film: Heat (1995)" in AiClient.requestBody("m/x", true, "Heat", "1995"))
    }
}
