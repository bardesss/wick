package io.github.bardesss.wick.data

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ArticleImagesTest {
    private val server = MockWebServer()

    // the test server speaks plain http, so its address is used as it is
    private val images = ArticleImages(OkHttpClient(), address = { it })
    private val link get() = server.url("/post").toString()

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.shutdown()

    private fun page(body: String, type: String = "text/html; charset=utf-8") =
        MockResponse().setHeader("Content-Type", type).setBody(body)

    private val withImage = """<html><head><meta property="og:image" content="https://e.x/a.jpg"></head></html>"""

    @Test
    fun a_page_is_read_once() = runBlocking {
        server.enqueue(page(withImage))
        assertEquals("https://e.x/a.jpg", images.find(link))
        assertEquals("https://e.x/a.jpg", images.find(link))
        assertEquals(1, server.requestCount)
        assertEquals(SITE_USER_AGENT, server.takeRequest().getHeader("User-Agent"))
    }

    @Test
    fun a_page_without_an_image_is_not_asked_again() = runBlocking {
        server.enqueue(page("<html></html>"))
        assertNull(images.find(link))
        assertNull(images.find(link))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun a_server_error_is_tried_again() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503))
        server.enqueue(page(withImage))
        assertNull(images.find(link))
        assertEquals("https://e.x/a.jpg", images.find(link))
    }

    @Test
    fun only_html_pages_are_read() = runBlocking {
        server.enqueue(page(withImage, type = "application/pdf"))
        assertNull(images.find(link))
    }

    @Test
    fun only_the_start_of_a_long_page_is_read() = runBlocking {
        server.enqueue(page(" ".repeat(MAX_PAGE_BYTES.toInt()) + withImage))
        assertNull(images.find(link))
    }

    @Test
    fun a_link_that_is_not_a_web_address_is_left_alone() = runBlocking {
        assertNull(ArticleImages(OkHttpClient()).find("mailto:me@e.x"))
    }
}
