package com.example.firetvmovies.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class XtreamTest {
    private val creds = Credentials("example.test:8080", "us er", "p@ss/word")

    @Test
    fun normalizesServerAddresses() {
        assertEquals("http://example.test:8080", XtreamUrls.normalizeServer(" example.test:8080/ "))
        assertEquals("https://example.test", XtreamUrls.normalizeServer("https://example.test/"))
        assertEquals(
            "http://example.test:8080",
            XtreamUrls.normalizeServer("http://example.test:8080/player_api.php?username=a&password=b"),
        )
    }

    @Test
    fun buildsApiUrlWithEncodedCredentials() {
        val url = XtreamUrls.api(creds, "get_vod_streams", mapOf("category_id" to "12"))
        assertEquals("/player_api.php", url.encodedPath)
        assertEquals("us er", url.queryParameter("username"))
        assertEquals("p@ss/word", url.queryParameter("password"))
        assertEquals("get_vod_streams", url.queryParameter("action"))
        assertEquals("12", url.queryParameter("category_id"))
    }

    @Test
    fun buildsStreamUrl() {
        assertEquals(
            "http://example.test:8080/movie/us%20er/p@ss%2Fword/42.mkv",
            XtreamUrls.movieStream(creds, 42, "mkv"),
        )
        assertEquals(
            "http://example.test:8080/movie/us%20er/p@ss%2Fword/42.mp4",
            XtreamUrls.movieStream(creds, 42, ""),
        )
    }

    @Test
    fun rejectsBadServerAddress() {
        assertThrows(XtreamException::class.java) { XtreamUrls.api(Credentials("http://", "a", "b")) }
    }

    @Test
    fun authAcceptsActiveAccount() {
        assertEquals("Active", XtreamParser.parseAuth("""{"user_info":{"auth":1,"status":"Active"},"server_info":{}}"""))
    }

    @Test
    fun authRejectsWrongPasswordExpiredAndGarbage() {
        assertThrows(XtreamException::class.java) { XtreamParser.parseAuth("""{"user_info":{"auth":0}}""") }
        assertThrows(XtreamException::class.java) {
            XtreamParser.parseAuth("""{"user_info":{"auth":1,"status":"Expired"}}""")
        }
        assertThrows(XtreamException::class.java) { XtreamParser.parseAuth("<html>nope</html>") }
        assertThrows(XtreamException::class.java) { XtreamParser.parseAuth("[]") }
    }

    @Test
    fun parsesCategories() {
        val list = XtreamParser.parseCategories(
            """[{"category_id":"5","category_name":"Action","parent_id":0},{"category_id":7,"category_name":null},{"x":1}]""",
        )
        assertEquals(listOf(Category("5", "Action"), Category("7", "Category 7")), list)
    }

    @Test
    fun parsesMoviesWithMixedTypes() {
        val list = XtreamParser.parseMovies(
            """[
              {"num":1,"name":"First","stream_id":101,"stream_icon":"http://img/1.jpg","rating":"7.5","container_extension":"mkv","category_id":"5"},
              {"name":"Second","stream_id":"102","stream_icon":"","rating":0,"container_extension":null,"category_id":5},
              {"name":"No id"}
            ]""",
        )
        assertEquals(2, list.size)
        assertEquals(Movie(101, "First", "http://img/1.jpg", "7.5", "mkv", "5"), list[0])
        assertEquals(Movie(102, "Second", null, null, "mp4", "5"), list[1])
    }

    @Test
    fun emptyOrObjectRepliesGiveEmptyLists() {
        assertEquals(emptyList<Movie>(), XtreamParser.parseMovies("{}"))
        assertEquals(emptyList<Category>(), XtreamParser.parseCategories("[]"))
    }

    @Test
    fun parsesDetailsWithBackdropArray() {
        val d = XtreamParser.parseDetails(
            """{"info":{"plot":"A story.","genre":"Drama","cast":"A, B","director":"C","releasedate":"2020-01-01",
                "duration":"01:45:00","rating":8,"backdrop_path":["","http://img/b.jpg"]},
               "movie_data":{"stream_id":101,"container_extension":"mp4"}}""",
        )
        assertEquals("A story.", d.plot)
        assertEquals("8", d.rating)
        assertEquals("http://img/b.jpg", d.backdrop)
        assertEquals("mp4", d.extension)
    }

    @Test
    fun detailsToleratesEmptyInfo() {
        // Some servers send "info": [] when they have no metadata.
        val d = XtreamParser.parseDetails("""{"info":[],"movie_data":{"container_extension":"avi"}}""")
        assertNull(d.plot)
        assertNull(d.backdrop)
        assertEquals("avi", d.extension)
    }

    @Test
    fun `a trailer is found from an id or any kind of YouTube link`() {
        assertEquals("dQw4w9WgXcQ", Trailers.youtubeId("dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", Trailers.youtubeId(" https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=5 "))
        assertEquals("dQw4w9WgXcQ", Trailers.youtubeId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", Trailers.youtubeId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals(null, Trailers.youtubeId(""))
        assertEquals(null, Trailers.youtubeId("n/a"))
        assertEquals("dQw4w9WgXcQ", XtreamParser.parseDetails("""{"info":{"youtube_trailer":"dQw4w9WgXcQ"}}""").trailer)
        assertEquals(null, XtreamParser.parseDetails("""{"info":{"youtube_trailer":""}}""").trailer)
        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", Trailers.url("dQw4w9WgXcQ", "Heat", "1995"))
        assertTrue("videoId: 'dQw4w9WgXcQ'" in Trailers.embedPage("dQw4w9WgXcQ"))
        assertEquals(
            "https://www.youtube.com/results?search_query=Tom+%26+Jerry+2021+official+trailer",
            Trailers.url(null, "Tom & Jerry", "2021"),
        )
    }

    @Test
    fun `shows and their episodes are read however the provider shapes them`() {
        val shows = XtreamParser.parseMovies("""[{"series_id":7,"name":"A Show","cover":"http://x/c.jpg","category_id":"9",
            "last_modified":"1700000001","rating":"8"},{"stream_id":3,"name":"A Film","container_extension":"mkv"}]""")
        assertEquals(listOf(true, false), shows.map { it.isSeries })
        assertEquals("http://x/c.jpg", shows[0].poster)
        assertEquals(1700000001L, shows[0].added)
        assertEquals(listOf("s7", "m3"), shows.map { it.key })
        // What is saved on the device reads back the same.
        val out = java.io.StringWriter()
        XtreamParser.writeMovies(shows, out)
        assertEquals(shows, XtreamParser.parseMovies(out.toString()))

        // Seasons as a list of lists, numbers as text, missing fields.
        val show = XtreamParser.parseShow("""{"info":[],"episodes":[[{"id":"11","title":"One"},{"id":"12"}],[{"id":13,"episode_num":"4"}]]}""")
        assertEquals(listOf(1, 2), show.seasons.map { it.first })
        assertEquals(listOf("S1 E1", "S1 E2", "S2 E4"), show.episodes.map { it.label })
        assertEquals(listOf("One", "Episode 2", "Episode 4"), show.episodes.map { it.title })
        assertEquals(0, XtreamParser.parseShow("""{"info":{"name":"x"}}""").seasons.size)
        assertEquals(0, XtreamParser.parseShow("[]").seasons.size)

        val c = Credentials("http://host:8080", "u", "p")
        assertEquals("http://host:8080/series/u/p/12.mkv", XtreamUrls.episodeStream(c, 12, "mkv"))
    }
}
