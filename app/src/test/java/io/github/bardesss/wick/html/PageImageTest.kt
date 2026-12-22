package io.github.bardesss.wick.html

import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageImageTest {
    private fun image(head: String) = pageImageUrl(Jsoup.parse("<html><head>$head</head></html>", "https://e.x/news/post"))

    @Test
    fun open_graph_image_wins_over_the_twitter_one() {
        val head = """<meta name="twitter:image" content="https://e.x/t.jpg"><meta property="og:image" content="https://e.x/a.jpg?w=1&amp;h=2">"""
        assertEquals("https://e.x/a.jpg?w=1&h=2", image(head))
    }

    @Test
    fun twitter_image_is_the_fallback() {
        assertEquals("https://e.x/t.jpg", image("""<meta property="og:image" content=""><meta name="twitter:image" content="https://e.x/t.jpg">"""))
    }

    @Test
    fun relative_and_http_addresses_become_https_ones() {
        assertEquals("https://e.x/a.jpg", image("""<meta property="og:image" content="/a.jpg">"""))
        assertEquals("https://c.x/a.jpg", image("""<meta property="og:image" content="http://c.x/a.jpg">"""))
    }

    @Test
    fun no_usable_image_is_null() {
        assertNull(image("<title>Post</title>"))
        assertNull(image("""<meta property="og:image" content="data:image/png;base64,AAAA">"""))
    }
}
