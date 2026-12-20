package com.example.firetvmovies

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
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
                if (url.encodedPath != "/player_api.php") return MockResponse().setResponseCode(404)
                if (url.queryParameter("password") != "secret") {
                    return MockResponse().setBody("""{"user_info":{"auth":0}}""")
                }
                val body = when (url.queryParameter("action")) {
                    null -> """{"user_info":{"auth":1,"status":"Active"}}"""
                    "get_vod_categories" ->
                        """[{"category_id":"1","category_name":"Action"},{"category_id":"2","category_name":"Comedy"}]"""
                    "get_vod_streams" -> {
                        val cat = url.queryParameter("category_id")
                        val prefix = if (cat == "1") "Action Film" else "Funny Film"
                        (1..14).joinToString(",", "[", "]") { i ->
                            val id = cat!!.toInt() * 100 + i
                            """{"stream_id":$id,"name":"$prefix $i","stream_icon":"$base/img/$i.png","rating":"7.$i","container_extension":"mkv","category_id":"$cat"}"""
                        }
                    }
                    "get_vod_info" -> """{"info":{"plot":"A test plot about a daring rescue.","genre":"Action","cast":"Ann Actor, Bob Player",
                        "director":"Dee Rector","releasedate":"2021-05-01","duration":"01:52:00","rating":"7.1",
                        "backdrop_path":["$base/img/backdrop/3.png"]},"movie_data":{"container_extension":"mkv"}}"""
                    else -> "[]"
                }
                return MockResponse().setBody(body)
            }
        }
        server.start()
        context.getSharedPreferences("account", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() = server.shutdown()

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

            // Browse: first category loads and has focus.
            waitFor("Action Film 1")
            compose.onNodeWithText("14 movies").assertIsDisplayed()
            compose.onNode(hasText("Action") and hasClickAction()).assertIsFocused()
            Thread.sleep(500); compose.waitForIdle() // let posters load for the screenshot
            compose.onRoot().captureRoboImage("build/screens/2-browse.png")

            // Down to Comedy and select it with the remote's centre button.
            press(Key.DirectionDown)
            compose.onNode(hasText("Comedy") and hasClickAction()).assertIsFocused()
            press(Key.DirectionCenter)
            waitFor("Funny Film 1")

            // Right into the grid, one more to the right, then open.
            press(Key.DirectionRight)
            press(Key.DirectionRight)
            Thread.sleep(500); compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/screens/3-browse-focused-poster.png")
            press(Key.DirectionCenter)

            waitFor("A test plot about a daring rescue.")
            compose.onNodeWithText("Play").assertIsFocused()
            Thread.sleep(500); compose.waitForIdle()
            compose.onRoot().captureRoboImage("build/screens/4-details.png")
            val opened = server.takeRequestMatching { it.requestUrl?.queryParameter("action") == "get_vod_info" }
            assertTrue(opened.requestUrl!!.queryParameter("vod_id")!!.startsWith("2"))

            // Back returns to the grid with the same poster focused.
            it.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            waitFor("Funny Film 1")
            compose.waitForIdle()
            compose.onNode(hasText("Funny Film 2") and hasClickAction()).assertIsFocused()
            compose.onRoot().captureRoboImage("build/screens/5-back-to-browse.png")
        }
        val saved = context.getSharedPreferences("account", Context.MODE_PRIVATE)
        assertEquals("http://${server.hostName}:${server.port}", saved.getString("server", null))
    }

    private fun MockWebServer.takeRequestMatching(match: (RecordedRequest) -> Boolean): RecordedRequest {
        while (true) {
            val r = takeRequest(1, java.util.concurrent.TimeUnit.SECONDS) ?: error("no matching request")
            if (match(r)) return r
        }
    }
}
