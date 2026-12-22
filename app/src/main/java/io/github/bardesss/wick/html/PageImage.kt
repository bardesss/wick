package io.github.bardesss.wick.html

import org.jsoup.nodes.Document

// what pages call the picture they want shown with a link to them, best first
private val imageNames = listOf("og:image:secure_url", "og:image", "og:image:url", "twitter:image", "twitter:image:src")

/**
 * The address of the picture an article page names for link previews, or null. Relative addresses
 * are resolved against the page. Like [leadImageUrl], it returns https addresses only.
 */
fun pageImageUrl(page: Document): String? {
    // an empty address would resolve to the page itself
    val metas = page.select("meta[content]").filter { it.attr("content").isNotBlank() }
    return imageNames.firstNotNullOfOrNull { name ->
        metas.firstNotNullOfOrNull { meta ->
            val key = meta.attr("property").ifBlank { meta.attr("name") }.trim()
            if (key.equals(name, ignoreCase = true)) httpsUrl(meta.absUrl("content")) else null
        }
    }
}
