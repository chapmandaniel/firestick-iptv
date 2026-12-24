package com.example.firetvmovies

import kotlinx.serialization.json.put

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.firetvmovies.data.ConfigStore
import com.github.takahirom.roborazzi.captureRoboImage
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

/** Drives the real screens with the remote's keys against a fake Xtream server. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
class AppFlowTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val server = MockWebServer()
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun image(w: Int, h: Int, seed: Int): Buffer {
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val from = android.graphics.Color.HSVToColor(floatArrayOf((seed * 61f) % 360f, 0.6f, 0.7f))
        val to = android.graphics.Color.HSVToColor(floatArrayOf((seed * 61f + 70f) % 360f, 0.7f, 0.3f))
        val paint = android.graphics.Paint().apply {
            shader = android.graphics.LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), from, to,
                android.graphics.Shader.TileMode.CLAMP)
        }
        android.graphics.Canvas(bmp).drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        val out = ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        return Buffer().write(out.toByteArray())
    }

    /** Whether the pretend provider has TV shows as well as movies. */
    @Volatile
    private var withShows = false

    private val aiRequests = java.util.concurrent.CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val base = "http://${server.hostName}:${server.port}"
                if (url.encodedPath.startsWith("/img/")) {
                    val seed = url.pathSegments.last().substringBefore('.').toInt()
                    val wide = url.encodedPath.contains("backdrop")
                    return MockResponse().setHeader("Content-Type", "image/png")
                        .setBody(if (wide) image(960, 540, seed) else image(200, 300, seed))
                }
                if (url.encodedPath == "/lists/mystery-night.json") {
                    return MockResponse().setBody("""{"name": "Mystery Night", "titles": ["Funny Film 1*", "action film 2"]}""")
                }
                if (url.encodedPath == "/my-movies.apk") return MockResponse().setBody("pretend apk")
                if (url.encodedPath == "/ai") {
                    aiRequests += request.getHeader("Authorization") + " " + request.body.readUtf8()
                    val answer = """{"imdb": "7.4/10", "rottenTomatoes": "92%", "audience": null, "metacritic": "n/a",
                        "consensus": "Critics praised its relentless pace [1]."}"""
                    return MockResponse().setBody(
                        kotlinx.serialization.json.buildJsonObject {
                            put("choices", kotlinx.serialization.json.buildJsonArray {
                                add(kotlinx.serialization.json.buildJsonObject {
                                    put("message", kotlinx.serialization.json.buildJsonObject {
                                        put("content", kotlinx.serialization.json.JsonPrimitive("Here you go:\n```json\n$answer\n```"))
                                    })
                                })
                            })
                        }.toString(),
                    )
                }
                if (url.encodedPath == "/version.json") {
                    return MockResponse().setBody("""{"versionCode": 999, "versionName": "9.9", "apk": "my-movies.apk"}""")
                }
                if (url.encodedPath == "/config.json") {
                    return MockResponse().setBody(
                        """{
                          "appTitle": "Test Flix", "accentColor": "#4FC3F7", "posterColumns": 5,
                          "accounts": [{"name": "Second Box", "server": "$base", "username": "me2"}],
                          "playlists": ["Mystery Night"],
                          "home": {"rows": ["continue", "favorites", "recent", "playlist:mystery-night", "category:Laughs"]},
                          "categories": {"hide": ["Adult*"], "rename": {"Comedy": "Laughs"}, "pin": ["Laughs"]},
                          "movies": {"hide": ["Action Film 13*", "*film 12 *"]},
                          "titleCleanup": ["\\[4K\\]"]
                        }""",
                    )
                }
                if (url.encodedPath != "/player_api.php") return MockResponse().setResponseCode(404)
                if (url.queryParameter("password") != "secret") {
                    return MockResponse().setBody("""{"user_info":{"auth":0}}""")
                }
                val body = when (url.queryParameter("action")) {
                    null -> """{"user_info":{"auth":1,"status":"Active"}}"""
                    "get_vod_categories" -> """[{"category_id":"1","category_name":"Action"},
                        {"category_id":"2","category_name":"Comedy"},{"category_id":"3","category_name":"Adult Stuff"},
                        {"category_id":"4","category_name":"Action UHD"}]"""
                    "get_vod_streams" -> (1..3).flatMap { cat ->
                        val prefix = listOf("Action Film", "Funny Film", "Hidden Film")[cat - 1]
                        (1..14).map { i ->
                            val id = cat * 100 + i
                            """{"stream_id":$id,"name":"$prefix $i [4K]","stream_icon":"$base/img/${cat * 3 + i}.png","rating":"7.$i",
                               "container_extension":"mkv","category_id":"$cat","added":"${1700000000 + cat * 1000 + i}"}"""
                        }
                    }.plus((2..3).map { i ->
                        // Second copies of two action films, in another category and named differently.
                        """{"stream_id":${400 + i},"name":"EN - Action Film $i (4K)","stream_icon":"$base/img/${3 + i}.png",
                           "container_extension":"mp4","category_id":"4","added":"1600000000"}"""
                    }).joinToString(",", "[", "]")
                    "get_vod_info" -> """{"info":{"plot":"A test plot about a daring rescue.","genre":"Action","cast":"Ann Actor, Bob Player",
                        "director":"Dee Rector","releasedate":"2021-05-01","duration":"01:52:00","rating":"7.1",
                        "backdrop_path":["$base/img/backdrop/3.png"],
                        "youtube_trailer":"https://www.youtube.com/watch?v=dQw4w9WgXcQ"},"movie_data":{"container_extension":"mkv"}}"""
                    "get_series_categories" -> if (!withShows) "[]" else
                        """[{"category_id":"50","category_name":"Reality"},{"category_id":"51","category_name":"Adult Shows"}]"""
                    "get_series" -> if (!withShows) "[]" else (1..6).map { i ->
                        """{"series_id":$i,"name":"Island Show $i [4K]","cover":"$base/img/${40 + i}.png","rating":"8.$i",
                           "category_id":"50","last_modified":"${1700000000 + i}"}"""
                    }.plus("""{"series_id":101,"name":"Hidden Show","category_id":"51"}""").joinToString(",", "[", "]")
                    "get_series_info" -> """{"info":{"name":"Island Show 6","plot":"Ten strangers share one island.","genre":"Reality",
                        "cast":"Host Person","releaseDate":"2019-03-04","rating":"8.6","youtube_trailer":"dQw4w9WgXcQ"},
                        "episodes":{"1":[
                          {"id":"9001","episode_num":1,"title":"Arrival","container_extension":"mkv","season":1,"info":{"duration":"00:42:00"}},
                          {"id":"9002","episode_num":"2","title":"First Vote","container_extension":"mp4","season":1,"info":[]}],
                        "2":[{"id":"9003","episode_num":1,"title":"New Faces","container_extension":"mkv","season":2}]}}"""
                    else -> "[]"
                }
                return MockResponse().setBody(body)
            }
        }
        server.start()
        ConfigStore.remoteUrl = "http://${server.hostName}:${server.port}/config.json"
        com.example.firetvmovies.data.Updater.infoUrl = "http://${server.hostName}:${server.port}/version.json"
        com.example.firetvmovies.data.AiClient.endpoint = "http://${server.hostName}:${server.port}/ai"
        // The framework keeps one view-model factory for the whole run, holding the first test's
        // application. Without this, a later test's screens would read the first test's saved data.
        androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory::class.java.declaredFields
            .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory::class.java }
            .forEach { it.isAccessible = true; it.set(null, null) }
        context.getSharedPreferences("account", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences("ai", Context.MODE_PRIVATE).edit().clear().commit()
        // Nothing an earlier test saved may decide what this one opens on.
        context.getSharedPreferences("library_device", Context.MODE_PRIVATE).edit().clear().commit()
        context.filesDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    @After
    fun tearDown() {
        // A sign-in saved by one test must not be waiting for the next.
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        for (name in listOf("account", "ai", "library_device", "library_second-box")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        server.shutdown()
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), 10_000)

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    @Test
    fun signInBrowseAndOpenDetailsWithRemoteKeys() {
        ActivityScenario.launch(MainActivity::class.java).use {
            // Sign in, first with a wrong password.
            waitFor("Sign in to your IPTV account")
            compose.onNodeWithText("Server", substring = true).performTextInput("${server.hostName}:${server.port}")
            compose.onNodeWithText("Username").performTextInput("me")
            compose.onNodeWithText("Password").performTextInput("wrong")
            compose.onRoot().captureRoboImage("build/screens/1-login.png")
            // Remote: Down from the password field reaches the button, centre presses it.
            press(Key.DirectionDown)
            compose.onNodeWithText("Sign in").assertIsFocused()
            press(Key.DirectionCenter)
            waitFor("Wrong username or password")
            compose.onNodeWithText("Password").performTextReplacement("secret")
            press(Key.DirectionDown)
            compose.onNodeWithText("Sign in").assertIsFocused()
            press(Key.DirectionCenter)

            // Home: config applied (title, hidden/renamed/pinned categories, cleaned titles).
            waitFor("Recently Added")
            compose.onNodeWithContentDescription("Test Flix").assertIsDisplayed() // the logo carries the app's name
            menu("Home").assertIsFocused()
            compose.onAllNodesWithText("Adult Stuff").assertCountEquals(0)
            compose.onAllNodesWithText("Comedy").assertCountEquals(0)
            compose.onAllNodesWithText("Hidden Film 14").assertCountEquals(0)
            val laughsTop = menu("Laughs").fetchSemanticsNode().boundsInRoot.top
            val actionTop = menu("Action").fetchSemanticsNode().boundsInRoot.top
            assertTrue("pinned category comes first", laughsTop < actionTop)
            compose.onAllNodesWithText("Funny Film 14").onFirst().assertIsDisplayed() // "[4K]" stripped
            pause()
            compose.onRoot().captureRoboImage("build/screens/2-home.png")

            // Right into the first row, open the newest movie, make it a favourite.
            press(Key.DirectionRight)
            press(Key.DirectionCenter)
            waitFor("A test plot about a daring rescue.")
            compose.onNodeWithText("Play").assertIsFocused()
            press(Key.DirectionRight)
            compose.onNodeWithText("Trailer").assertIsFocused()
            press(Key.DirectionLeft)
            press(Key.DirectionDown)
            compose.onNodeWithText("♡ Favourite").assertIsFocused()
            press(Key.DirectionCenter)
            compose.onNodeWithText("♥ In favourites").assertIsFocused()
            pause()
            compose.onRoot().captureRoboImage("build/screens/3-details.png")

            // Back: same poster focused, and a Favourites row has appeared.
            it.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            waitFor("Recently Added")
            compose.waitForIdle()
            compose.onAllNodes(hasClickAction() and isFocused() and hasText("Funny Film 14")).assertCountEquals(1)
            compose.onAllNodesWithText("Favourites").assertCountEquals(2) // menu entry + row title
            pause()
            compose.onRoot().captureRoboImage("build/screens/4-home-with-favourite.png")

            // Search with the remote: menu → Search → text box → results.
            press(Key.DirectionLeft)
            press(Key.DirectionDown)
            menu("Search").assertIsFocused()
            press(Key.DirectionCenter)
            press(Key.DirectionRight)
            compose.onNode(hasSetTextAction()).assertIsFocused()
            compose.onNode(hasSetTextAction()).performTextInput("action 1")
            // The search waits 250 ms for typing to pause; the test clock has to be moved past that.
            org.robolectric.shadows.ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
            waitFor("Action Film 10")
            compose.onAllNodesWithText("Funny Film 1").assertCountEquals(0)
            press(Key.DirectionDown)
            compose.onAllNodes(hasClickAction() and isFocused() and hasText("Action Film", substring = true)).assertCountEquals(1)
            pause()
            compose.onRoot().captureRoboImage("build/screens/5-search.png")

            // A renamed category shows its movies in a grid.
            click("Laughs")
            waitFor("13 movies") // one of the 14 is hidden by a title rule
            pause()
            compose.onRoot().captureRoboImage("build/screens/6-category.png")

            // A curated playlist: Funny Film 1, 10, 11, 13, 14 (12 is hidden) and Action Film 2.
            click("Mystery Night")
            waitFor("6 movies")
            compose.onAllNodesWithText("Action Film 2").onFirst().assertIsDisplayed()
            pause()
            compose.onRoot().captureRoboImage("build/screens/6b-playlist.png")

            // Both copies of Action Film 2 show as one poster; its page lists them.
            click("Action Film 2")
            waitFor("2 versions")
            compose.onNodeWithText("EN - Action Film 2 (4K)").assertIsDisplayed()
            compose.onNodeWithText("Action UHD").assertIsDisplayed()
            pause()
            compose.onRoot().captureRoboImage("build/screens/6c-versions.png")

            // Repeat is a switch on the movie's page.
            click("Repeat: Off")
            compose.onNodeWithText("Repeat: On").assertIsDisplayed()
            click("Repeat: On")
            compose.onNodeWithText("Repeat: Off").assertIsDisplayed()

            // Trailer: plays inside the app, and Back returns to the film's page.
            click("Trailer")
            compose.onNodeWithTag("trailer").assertIsDisplayed()
            assertEquals(null, org.robolectric.Shadows.shadowOf(context as android.app.Application).nextStartedActivity)
            it.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            waitFor("2 versions")

            // Ask AI: without a key it says where to add one; with one it shows scores and the consensus.
            click("Ask AI")
            waitFor("Add your OpenRouter key under Settings → Ask AI first.")
            context.getSharedPreferences("ai", Context.MODE_PRIVATE).edit().putString("key", "sk-or-test-1234").commit()
            click("Ask AI")
            waitFor("92%")
            compose.onNodeWithText("7.4/10").assertIsDisplayed()
            compose.onNodeWithText("Critics praised its relentless pace.").assertIsDisplayed()
            compose.onAllNodesWithText("Metacritic").assertCountEquals(0) // "n/a" is not a score
            assertEquals(1, aiRequests.size)
            assertTrue(aiRequests[0].startsWith("Bearer sk-or-test-1234 "))
            assertTrue(aiRequests[0].contains("Film: Action Film 2"))
            assertTrue(aiRequests[0].contains("\"id\":\"web\""))
            pause()
            compose.onRoot().captureRoboImage("build/screens/6d-ask-ai.png")
            it.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            waitFor("6 movies")

            // The account from the config file is listed and still needs its password.
            click("Accounts")
            waitFor("Second Box")
            compose.onNodeWithText("Needs password").assertIsDisplayed()
            compose.onNodeWithText("In use").assertIsDisplayed()
            compose.onRoot().captureRoboImage("build/screens/7-playlists.png")
            click("Second Box")
            waitFor("Password for Second Box")
            compose.onNodeWithText("Password").performTextInput("secret")
            press(Key.DirectionDown)
            press(Key.DirectionCenter)
            waitFor("Recently Added")
            compose.onAllNodesWithText("Favourites").assertCountEquals(1) // favourites are per playlist

            click("Settings")
            waitFor("Config file")
            // A newer build is published, so Settings offers it.
            compose.onNodeWithText("Version 9.9 is available.", substring = true).assertIsDisplayed()
            compose.onNode(hasText("Update to 9.9") and hasClickAction()).assertIsDisplayed()
            compose.onNodeWithText("Loaded from GitHub at", substring = true).assertIsDisplayed()
            compose.onNodeWithText("25 movies in 3 categories", substring = true).assertIsDisplayed()
            compose.onNodeWithText("2 extra copies are grouped under their movie.").assertIsDisplayed()
            compose.onNodeWithText("Hidden by the config: 1 categories, 17 movies.").assertIsDisplayed()
            compose.onRoot().captureRoboImage("build/screens/8-settings.png")
        }
        val saved = context.getSharedPreferences("account", Context.MODE_PRIVATE)
        assertEquals("http://${server.hostName}:${server.port}", saved.getString("server", null))
        assertEquals("secret", saved.getString("pw_second-box", null))
    }

    @Test
    fun tvShowsHaveTheirOwnSideWithSeasonsEpisodesAndABookmark() {
        withShows = true
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitFor("Sign in to your IPTV account")
            compose.onNodeWithText("Server", substring = true).performTextInput("${server.hostName}:${server.port}")
            compose.onNodeWithText("Username").performTextInput("me")
            compose.onNodeWithText("Password").performTextInput("secret")
            click("Sign in")
            waitFor("Recently Added")
            waitFor("TV Shows")

            // The shows side: its own rows and categories, with the movie rules applied to them.
            click("TV Shows")
            waitFor("Recently Updated")
            waitFor("TV SHOW CATEGORIES")
            menu("Reality").assertExists()
            compose.onAllNodesWithText("Adult Shows").assertCountEquals(0)
            compose.onAllNodesWithText("Hidden Show").assertCountEquals(0)
            compose.onAllNodesWithText("Island Show 6").onFirst().assertIsDisplayed()
            pause()
            compose.onRoot().captureRoboImage("build/screens/9-shows-home.png")

            // A show's page lists its seasons and episodes.
            click("Reality")
            waitFor("6 shows")
            // The header's sort buttons reorder the grid.
            val vm0 = scenario.viewModel()
            assertEquals((1..6).map { "Island Show $it" }, com.example.firetvmovies.GridSort.Default.apply(vm0.showsIn("Reality")).map { it.name })
            assertEquals("Island Show 6", com.example.firetvmovies.GridSort.Rating.apply(vm0.showsIn("Reality")).first().name)
            assertEquals("Island Show 6", com.example.firetvmovies.GridSort.Newest.apply(vm0.showsIn("Reality")).first().name)
            click("Top rated")
            assertEquals(com.example.firetvmovies.GridSort.Rating, vm0.gridSort)
            click("Default")
            click("Island Show 6")
            waitFor("Ten strangers share one island.")
            waitFor("1. Arrival")
            compose.onNodeWithText("Play S1 E1").assertIsFocused()
            compose.onNodeWithText("2. First Vote").assertIsDisplayed()
            compose.onAllNodesWithText("1. New Faces").assertCountEquals(0)
            compose.onNodeWithText("2019   •   2 seasons   •   ★ 8.6   •   Reality").assertIsDisplayed()
            pause()
            compose.onRoot().captureRoboImage("build/screens/10-show.png")
            click("Season 2")
            waitFor("1. New Faces")
            click("Season 1")
            click("♡ Favourite")
            waitFor("♥ In favourites")

            val vm = scenario.viewModel()
            val show = vm.shows.first { it.name == "Island Show 6" }
            val episodes = vm.show!!.episodes
            assertEquals(listOf(9001, 9002, 9003), episodes.map { it.id })

            // An episode plays from the series address, with its own file type.
            click("2. First Vote")
            val playing = vm.screen as com.example.firetvmovies.Screen.Player
            assertEquals("http://${server.hostName}:${server.port}/series/me/secret/9002.mp4", playing.url)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("1. Arrival")

            // Stopping part-way bookmarks the episode; finishing it moves the bookmark to the next one.
            scenario.onActivity { vm.saveEpisodePosition(show, episodes[0], 600_000, 2_520_000) }
            waitFor("Resume S1 E1")
            waitFor("00:42:00  •  resume 10:00")
            scenario.onActivity { vm.saveEpisodePosition(show, episodes[1], 2_500_000, 2_520_000) }
            waitFor("Resume S2 E1")
            assertTrue(9002 in vm.watchedEpisodes)
            scenario.onActivity { vm.episodeEnded(show, episodes[0]) }
            assertEquals(9002, (vm.screen as com.example.firetvmovies.Screen.Player).episode?.id)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            // After the last episode there is nothing left to continue.
            scenario.onActivity { vm.saveEpisodePosition(show, episodes[2], 2_500_000, 2_520_000) }
            waitFor("Play S1 E1")

            // Back out: the show is a favourite, and search finds shows beside movies.
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            waitFor("6 shows")
            assertEquals(listOf("Island Show 6"), vm.favoriteShows().map { it.name })
            click("Search")
            compose.onNode(hasSetTextAction()).performTextInput("island show 3")
            org.robolectric.shadows.ShadowLooper.idleMainLooper(300, java.util.concurrent.TimeUnit.MILLISECONDS)
            waitFor("Island Show 3")
            assertEquals(listOf("Island Show 3"), vm.searchResults.map { it.name })
            assertTrue(vm.searchResults.single().isSeries)

            // The bookmark and the favourite are kept on the device.
            val saved = context.getSharedPreferences("library_device", Context.MODE_PRIVATE)
            assertEquals("6", saved.getString("show_favorites", null))
            assertEquals("9002,9003", saved.getString("watched_episodes", null))
        }
    }

    private fun ActivityScenario<MainActivity>.viewModel(): com.example.firetvmovies.AppViewModel {
        lateinit var vm: com.example.firetvmovies.AppViewModel
        onActivity { vm = androidx.lifecycle.ViewModelProvider(it)[com.example.firetvmovies.AppViewModel::class.java] }
        return vm
    }

    @Test
    fun updateDownloadIsKeptOnlyWhenItMatchesThePublishedFile() {
        val url = "http://${server.hostName}:${server.port}/my-movies.apk"
        val sha = java.security.MessageDigest.getInstance("SHA-256").digest("pretend apk".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val updater = com.example.firetvmovies.data.Updater
        val good = com.example.firetvmovies.data.UpdateInfo(999, "9.9", url, sha)
        val file = kotlinx.coroutines.runBlocking { updater.download(context, good) {} }
        assertEquals("pretend apk", file.readText())

        val bad = good.copy(sha256 = "00")
        val failure = runCatching { kotlinx.coroutines.runBlocking { updater.download(context, bad) {} } }.exceptionOrNull()
        assertTrue(failure is com.example.firetvmovies.data.UpdateException)
        assertEquals(0, java.io.File(context.cacheDir, "update").listFiles()!!.size)

        val missing = good.copy(apkUrl = "http://${server.hostName}:${server.port}/nope.apk")
        assertTrue(runCatching { kotlinx.coroutines.runBlocking { updater.download(context, missing) {} } }
            .exceptionOrNull() is com.example.firetvmovies.data.UpdateException)
    }

    @Test
    fun keysEncryptedOnGitHubOpenWithThePassphrase() {
        // Produced by scripts/publish-secrets.py with a fixed salt and nonce.
        val file = """{"v": 1, "kdf": "pbkdf2-sha256", "iterations": 300000, "salt": "AAECAwQFBgcICQoLDA0ODw==",
            "nonce": "AAECAwQFBgcICQoL",
            "data": "nwLxeP8IWm4jO3FmRtrn0KKKmyA4sHo3yUmkGFrAoVNrGfkLz/lruvmgpaapw07svOXwgNt10mEJc/a3I675LBg="}"""
        val box = com.example.firetvmovies.data.SecretBox
        assertEquals(mapOf("openrouter" to "sk-or-v1-fixture-key-0123456789"), box.open(file, " plum-orbit-candle-seventeen\n"))
        assertTrue(runCatching { box.open(file, "plum-orbit-candle-eighteen") }.exceptionOrNull()
            is com.example.firetvmovies.data.SecretBox.WrongPassphrase)
        assertTrue(runCatching { box.open(file.replace("nwLx", "nwLy"), "plum-orbit-candle-seventeen") }.exceptionOrNull()
            is com.example.firetvmovies.data.SecretBox.WrongPassphrase)
        assertTrue(runCatching { box.open("<html>", "x") }.exceptionOrNull() is com.example.firetvmovies.data.AiException)
    }

    private fun menu(label: String) = compose.onNode(hasText(label) and hasClickAction() and hasAnyAncestor(isRoot()))

    private fun click(label: String) {
        compose.onAllNodes(hasText(label) and hasClickAction()).onFirst()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /** Gives posters a moment to load before a screenshot. */
    private fun pause() {
        Thread.sleep(500)
        compose.waitForIdle()
    }

    private fun MockWebServer.takeRequestMatching(match: (RecordedRequest) -> Boolean): RecordedRequest {
        while (true) {
            val r = takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) ?: error("no matching request")
            if (match(r)) return r
        }
    }
}
