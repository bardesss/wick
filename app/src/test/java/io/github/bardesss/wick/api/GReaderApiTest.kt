package io.github.bardesss.wick.api

import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit

class GReaderApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: GReaderApi
    private val base = "/rest/googlereader"
    private val read = "user/-/state/com.google/read"

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = GReaderApi(OkHttpClient()) { Auth(serverUrl(), "u/k") }
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun serverUrl() = server.url("/").toString().trimEnd('/') + base

    private fun expectError(expected: ApiError, block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("expected $expected")
        } catch (e: ApiError) {
            assertEquals(expected, e)
        }
    }

    @Test
    fun login_posts_email_and_apikey_and_returns_auth_line() {
        server.enqueue(MockResponse().setBody("SID=u/k\nLSID=u/k\nAuth=u/k\n"))
        val token = runBlocking { api.login(serverUrl(), "u", "k") }
        assertEquals("u/k", token)
        val req = server.takeRequest()
        assertEquals("$base/accounts/ClientLogin", req.path)
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("Email=u"))
        assertTrue(body, body.contains("Passwd=k"))
    }

    @Test
    fun login_and_stream_urls_are_built_under_the_api_url() {
        for (prefix in listOf("/api/greader.php", "")) {
            val auth = Auth(server.url("/").toString().trimEnd('/') + prefix, "u/k")
            val client = GReaderApi(OkHttpClient()) { auth }
            server.enqueue(MockResponse().setBody("Auth=u/k"))
            server.enqueue(MockResponse().setBody("""{"subscriptions":[]}"""))
            runBlocking {
                client.login(auth.server + "/", "u", "k")
                client.feeds()
            }
            assertEquals("$prefix/accounts/ClientLogin", server.takeRequest().path)
            assertEquals("$prefix/reader/api/0/subscription/list?output=json", server.takeRequest().path)
        }
    }

    @Test
    fun login_401_is_BadCredentials() {
        server.enqueue(MockResponse().setResponseCode(401).setBody("Error=BadAuthentication"))
        expectError(ApiError.BadCredentials) { api.login(serverUrl(), "u", "bad") }
    }

    @Test
    fun login_403_is_BadCredentials() {
        server.enqueue(MockResponse().setResponseCode(403).setBody("Error=BadAuthentication"))
        expectError(ApiError.BadCredentials) { api.login(serverUrl(), "u", "k") }
    }

    @Test
    fun login_404_is_NoGReaderApi() {
        server.enqueue(MockResponse().setResponseCode(404))
        expectError(ApiError.NoGReaderApi) { api.login(serverUrl(), "u", "k") }
    }

    @Test
    fun login_unreachable_is_Unreachable() {
        val url = serverUrl()
        server.shutdown()
        expectError(ApiError.Unreachable) { api.login(url, "u", "k") }
    }

    @Test
    fun requests_send_googlelogin_header() {
        server.enqueue(MockResponse().setBody("""{"subscriptions":[]}"""))
        runBlocking { api.feeds() }
        assertEquals("GoogleLogin auth=u/k", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun feeds_parse_folder_and_icon() {
        server.enqueue(
            MockResponse().setBody(
                """{"subscriptions":[{"id":"feed/3","title":"Blog &amp; Co","categories":[{"id":"user/-/label/News","label":"News"}],
                "url":"https://b.example/feed","htmlUrl":"https://b.example","iconUrl":"https://b.example/i.png"},
                {"id":"feed/4","title":"Loose","categories":[]}]}""",
            ),
        )
        val feeds = runBlocking { api.feeds() }
        assertEquals(
            listOf(
                Feed("feed/3", "Blog & Co", "News", "https://b.example/i.png"),
                Feed("feed/4", "Loose", null, null),
            ),
            feeds,
        )
        assertEquals("$base/reader/api/0/subscription/list?output=json", server.takeRequest().path)
    }

    @Test
    fun unreadCounts_parse() {
        server.enqueue(
            MockResponse().setBody(
                """{"max":1000,"unreadcounts":[{"id":"feed/3","count":7,"newestItemTimestampUsec":"1"},
                {"id":"user/-/state/com.google/reading-list","count":9}]}""",
            ),
        )
        val counts = runBlocking { api.unreadCounts() }
        assertEquals(
            listOf(UnreadCount("feed/3", 7), UnreadCount("user/-/state/com.google/reading-list", 9)),
            counts,
        )
        assertEquals("$base/reader/api/0/unread-count?output=json", server.takeRequest().path)
    }

    @Test
    fun unread_requests_exclude_read_and_cap_n() {
        server.enqueue(MockResponse().setBody("""{"items":[]}"""))
        server.enqueue(MockResponse().setBody("""{"items":[]}"""))
        runBlocking {
            api.unread(StreamId.All, false, 1000, null)
            api.unread(StreamId.All, true, 1000, "tok2")
        }
        val first = server.takeRequest()
        assertEquals(
            "$base/reader/api/0/stream/contents/user/-/state/com.google/reading-list",
            first.requestUrl!!.encodedPath,
        )
        assertEquals(read, first.requestUrl!!.queryParameter("xt"))
        assertEquals("1000", first.requestUrl!!.queryParameter("n"))
        assertNull(first.requestUrl!!.queryParameter("r"))
        assertNull(first.requestUrl!!.queryParameter("c"))
        val second = server.takeRequest()
        assertEquals("o", second.requestUrl!!.queryParameter("r"))
        assertEquals("tok2", second.requestUrl!!.queryParameter("c"))
    }

    @Test
    fun folder_stream_id_is_path_encoded() {
        server.enqueue(MockResponse().setBody("""{"items":[]}"""))
        runBlocking { api.unread(StreamId.Folder("Tech & Co/Ä"), false, 50, null) }
        assertEquals(
            "$base/reader/api/0/stream/contents/user/-/label/Tech%20%26%20Co%2F%C3%84",
            server.takeRequest().requestUrl!!.encodedPath,
        )
    }

    @Test
    fun item_parsing() {
        server.enqueue(
            MockResponse().setBody(
                """{"id":"user/-/state/com.google/reading-list","continuation":"next1","items":[
                {"id":"tag:google.com,2005:reader/item/000000000000002a","published":1730000000,"title":"A &amp; B",
                 "canonical":[{"href":"https://x.example/a"}],"summary":{"content":"<p>hi</p>","direction":"ltr"},
                 "origin":{"streamId":"feed/3","title":"Blog","htmlUrl":"https://x.example"}},
                {"id":"tag:google.com,2005:reader/item/000000000000002b","published":1730000001,
                 "summary":{"content":"x"},"origin":{"streamId":"feed/4","title":"Fallback Feed"}},
                {"id":"tag:google.com,2005:reader/item/000000000000002c","published":1730000002,
                 "canonical":[{"href":"https://host.example/p"}],"origin":{"streamId":"feed/5"}}
                ]}""",
            ),
        )
        val page = runBlocking { api.unread(StreamId.All, false, 10, null) }
        assertEquals("next1", page.continuation)
        val a = page.items[0]
        assertEquals("tag:google.com,2005:reader/item/000000000000002a", a.id)
        assertEquals("feed/3", a.feedId)
        assertEquals("https://x.example/a", a.url)
        assertEquals("<p>hi</p>", a.html)
        assertEquals("A & B", a.title)
        assertEquals(1730000000L, a.publishedSec)
        val b = page.items[1]
        assertEquals("Fallback Feed", b.title)
        assertNull(b.url)
        assertEquals("host.example", page.items[2].title)
    }

    @Test
    fun setRead_fetches_token_then_posts_edit_tag() {
        server.enqueue(MockResponse().setBody("tok"))
        server.enqueue(MockResponse().setBody("OK"))
        server.enqueue(MockResponse().setBody("OK"))
        runBlocking {
            api.setRead(listOf("id1", "id2"), true)
            api.setRead(listOf("id3"), false)
        }
        val tokenReq = server.takeRequest()
        assertEquals("GET", tokenReq.method)
        assertEquals("$base/reader/api/0/token", tokenReq.path)
        val post = server.takeRequest()
        assertEquals("$base/reader/api/0/edit-tag", post.path)
        val body = post.body.readUtf8()
        assertEquals(listOf("id1", "id2"), Regex("(?:^|&)i=([^&]*)").findAll(body).map { it.groupValues[1] }.toList())
        assertTrue(body, body.contains("a=user%2F-%2Fstate%2Fcom.google%2Fread"))
        assertTrue(body, body.contains("T=tok"))
        val unread = server.takeRequest().body.readUtf8()
        assertTrue(unread, unread.contains("r=user%2F-%2Fstate%2Fcom.google%2Fread"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun setRead_refetches_token_once_on_401() {
        server.enqueue(MockResponse().setBody("old"))
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setBody("new"))
        server.enqueue(MockResponse().setBody("OK"))
        runBlocking { api.setRead(listOf("id1"), true) }
        repeat(3) { server.takeRequest() }
        assertTrue(server.takeRequest().body.readUtf8().contains("T=new"))
    }

    private fun assertEditRetriedWithNewToken(code: Int) {
        server.enqueue(MockResponse().setBody("T1"))
        server.enqueue(MockResponse().setResponseCode(code))
        server.enqueue(MockResponse().setBody("T2"))
        server.enqueue(MockResponse().setBody("OK"))
        runBlocking { api.setRead(listOf("id1"), true) }
        repeat(3) { server.takeRequest() }
        assertTrue(server.takeRequest().body.readUtf8().contains("T=T2"))
        assertEquals(4, server.requestCount)
    }

    @Test
    fun edit_403_fetches_a_new_token_once() = assertEditRetriedWithNewToken(403)

    @Test
    fun edit_400_fetches_a_new_token_once() = assertEditRetriedWithNewToken(400)

    @Test
    fun edit_403_twice_is_Forbidden() {
        server.enqueue(MockResponse().setBody("T1"))
        server.enqueue(MockResponse().setResponseCode(403))
        server.enqueue(MockResponse().setBody("T2"))
        server.enqueue(MockResponse().setResponseCode(403))
        expectError(ApiError.Forbidden) { api.setRead(listOf("id1"), true) }
        assertEquals(4, server.requestCount)
    }

    @Test
    fun non_json_200_body_is_Malformed() {
        server.enqueue(MockResponse().setBody("<html>proxy login</html>"))
        expectError(ApiError.Malformed) { api.feeds() }
        server.enqueue(MockResponse().setBody("not json"))
        expectError(ApiError.Malformed) { api.unread(StreamId.All, false, 10, null) }
    }

    @Test
    fun unauthorized_on_authenticated_calls_is_BadCredentials() {
        server.enqueue(MockResponse().setResponseCode(401))
        expectError(ApiError.BadCredentials) { api.feeds() }
        // token fetch
        server.enqueue(MockResponse().setResponseCode(401))
        expectError(ApiError.BadCredentials) { api.setRead(listOf("a"), true) }
        // POST rejected again after the one token retry
        server.enqueue(MockResponse().setBody("t1"))
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setBody("t2"))
        server.enqueue(MockResponse().setResponseCode(401))
        expectError(ApiError.BadCredentials) { api.setRead(listOf("a"), true) }
    }

    @Test
    fun markAllRead_sends_stream_and_ts_usec() {
        server.enqueue(MockResponse().setBody("tok"))
        server.enqueue(MockResponse().setBody("OK"))
        runBlocking { api.markAllRead(StreamId.Folder("News"), 1730000000000000L) }
        server.takeRequest()
        val post = server.takeRequest()
        assertEquals("$base/reader/api/0/mark-all-as-read", post.path)
        val body = post.body.readUtf8()
        assertTrue(body, body.contains("s=user%2F-%2Flabel%2FNews"))
        assertTrue(body, body.contains("ts=1730000000000000"))
        assertTrue(body, body.contains("T=tok"))
    }

    @Test
    fun markAllRead_on_FreshRSS_marks_the_items_by_publish_time() {
        val auth = Auth(server.url("/").toString() + "api/greader.php", "u/k")
        val client = GReaderApi(OkHttpClient()) { auth }
        server.enqueue(
            MockResponse().setBody(
                """{"items":[{"id":"new","published":200},{"id":"edge","published":100}],"continuation":"c1"}""",
            ),
        )
        server.enqueue(MockResponse().setBody("""{"items":[{"id":"old","published":50}]}"""))
        server.enqueue(MockResponse().setBody("tok"))
        server.enqueue(MockResponse().setBody("OK"))
        runBlocking { client.markAllRead(StreamId.Feed("feed/1"), 101_000_000L) }
        assertTrue(server.takeRequest().path!!.startsWith("/api/greader.php/reader/api/0/stream/contents/feed/1?"))
        assertEquals("c1", server.takeRequest().requestUrl!!.queryParameter("c"))
        server.takeRequest()
        val edit = server.takeRequest()
        assertEquals("/api/greader.php/reader/api/0/edit-tag", edit.path)
        assertEquals("i=edge&i=old&a=user%2F-%2Fstate%2Fcom.google%2Fread&T=tok", edit.body.readUtf8())
        assertEquals(4, server.requestCount)
    }

    /** Answers like Miniflux: an empty array on the calls it lacks, and items in its own order. */
    private fun actLikeMiniflux() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                val body = when (url.encodedPath.removePrefix("$base/reader/api/0/")) {
                    "subscription/list" ->
                        """{"subscriptions":[{"id":"feed/1","categories":[{"label":"News"}]},{"id":"feed/2"}]}"""
                    "token" -> "tok"
                    "stream/items/ids" -> when {
                        url.queryParameter("s") == "feed/1" -> """{"itemRefs":[{"id":"10"}]}"""
                        url.queryParameter("s") == "feed/2" -> """{"itemRefs":[{"id":"31"},{"id":"12"}]}"""
                        url.queryParameter("s") != StreamId.All.raw -> return MockResponse().setResponseCode(400)
                        url.queryParameter("c") == null ->
                            """{"itemRefs":[{"id":"31"},{"id":"12"}],"continuation":"2"}"""
                        else -> """{"itemRefs":[{"id":"10"}]}"""
                    }
                    "stream/items/contents" -> {
                        val form = request.body.readUtf8()
                        val items = listOf(10 to 1, 12 to 2, 31 to 2).filter { form.contains("i=${it.first}") }
                        items.joinToString(",", """{"items":[""", "]}") { (id, feed) ->
                            """{"id":"tag:google.com,2005:reader/item/${"%016x".format(id)}","origin":{"streamId":"feed/$feed"}}"""
                        }
                    }
                    else -> "[]"
                }
                return MockResponse().setBody(body)
            }
        }
    }

    private fun longId(id: Int) = "tag:google.com,2005:reader/item/" + "%016x".format(id)

    @Test
    fun unread_falls_back_to_ids_and_keeps_their_order() {
        actLikeMiniflux()
        val page = runBlocking { api.unread(StreamId.All, oldestFirst = false, max = 2, continuation = null) }
        assertEquals(listOf(longId(31), longId(12)), page.items.map { it.id })
        assertEquals("2", page.continuation)
    }

    @Test
    fun unread_by_ids_finds_a_folder_past_pages_without_its_items() {
        actLikeMiniflux()
        val page = runBlocking { api.unread(StreamId.Folder("News"), oldestFirst = false, max = 2, continuation = null) }
        assertEquals(listOf(longId(10)), page.items.map { it.id })
        assertNull(page.continuation)
    }

    @Test
    fun unread_counts_fall_back_to_counting_ids_per_feed() {
        actLikeMiniflux()
        val counts = runBlocking { api.unreadCounts() }
        assertEquals(listOf(UnreadCount("feed/1", 1), UnreadCount("feed/2", 2)), counts)
    }

    @Test
    fun login_200_without_auth_line_is_NoGReaderApi() {
        server.enqueue(MockResponse().setBody("<html>catch all</html>"))
        expectError(ApiError.NoGReaderApi) { api.login(serverUrl(), "u", "k") }
        server.enqueue(MockResponse().setBody("SID=x\nAuth=\n"))
        expectError(ApiError.BadCredentials) { api.login(serverUrl(), "u", "k") }
    }

    @Test
    fun forbidden_on_authenticated_calls_is_Forbidden() {
        server.enqueue(MockResponse().setResponseCode(403))
        expectError(ApiError.Forbidden) { api.feeds() }
    }

    @Test
    fun edit_token_is_not_reused_for_another_sign_in() {
        var auth = Auth(serverUrl(), "a/1")
        val switching = GReaderApi(OkHttpClient()) { auth }
        server.enqueue(MockResponse().setBody("tokA"))
        server.enqueue(MockResponse().setBody("OK"))
        runBlocking { switching.setRead(listOf("x"), true) }
        auth = Auth(serverUrl(), "b/2")
        server.enqueue(MockResponse().setBody("tokB"))
        server.enqueue(MockResponse().setBody("OK"))
        runBlocking { switching.setRead(listOf("y"), true) }
        repeat(2) { server.takeRequest() }
        val tokenB = server.takeRequest()
        assertEquals("$base/reader/api/0/token", tokenB.path)
        assertEquals("GoogleLogin auth=b/2", tokenB.getHeader("Authorization"))
        assertTrue(server.takeRequest().body.readUtf8().contains("T=tokB"))
        // the same sign in keeps its token
        server.enqueue(MockResponse().setBody("OK"))
        runBlocking { switching.setRead(listOf("z"), true) }
        assertEquals("$base/reader/api/0/edit-tag", server.takeRequest().path)
    }

    @Test
    fun cancelling_the_caller_ends_the_call_at_once() {
        server.enqueue(MockResponse().setBody("{}").setHeadersDelay(8, TimeUnit.SECONDS))
        val start = System.nanoTime()
        try {
            runBlocking { withTimeout(300) { api.feeds() } }
            fail("expected a timeout")
        } catch (e: TimeoutCancellationException) {
            // expected
        }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took $ms ms", ms < 3_000)
    }

    @Test
    fun refused_cleartext_is_told_apart_from_unreachable() {
        val tlsOnly = OkHttpClient.Builder().connectionSpecs(listOf(ConnectionSpec.MODERN_TLS)).build()
        val strict = GReaderApi(tlsOnly) { Auth(serverUrl(), "u/k") }
        expectError(ApiError.Cleartext) { strict.feeds() }
    }

    @Test
    fun a_refused_service_on_https_is_not_told_as_cleartext() {
        val refusing = OkHttpClient.Builder()
            .addInterceptor { throw UnknownServiceException("Unable to find acceptable protocols") }
            .build()
        val tls = GReaderApi(refusing) { Auth("https://feeds.example.com", "u/k") }
        val plain = GReaderApi(refusing) { Auth("http://feeds.example.com", "u/k") }
        expectError(ApiError.Unreachable) { tls.feeds() }
        expectError(ApiError.Cleartext) { plain.feeds() }
    }
}
