package io.github.bardesss.wick.data

import android.util.Log
import android.util.LruCache
import io.github.bardesss.wick.LOG_TAG
import io.github.bardesss.wick.html.httpsUrl
import io.github.bardesss.wick.html.pageImageUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException
import kotlin.coroutines.resumeWithException

/** What Wick calls itself to article sites, which learn no more than that this is an Android app. */
internal const val SITE_USER_AGENT = "Mozilla/5.0 (Android) Wick"

/** How much of a page is read; the image is named in its head. */
internal const val MAX_PAGE_BYTES = 128L * 1024
private const val MAX_AT_ONCE = 4
private const val REMEMBERED = 500

/**
 * Finds the image an article page names for link previews, for articles whose feed sent none.
 * [client] must not add credentials, since the pages are on other people's servers.
 */
class ArticleImages(
    private val client: OkHttpClient,
    /** Turns a link into the address to load, or null to leave it alone; only tests change it. */
    private val address: (String) -> String? = ::httpsUrl,
) {
    // by page address; an empty string is a page that was read and names no image
    private val known = LruCache<String, String>(REMEMBERED)
    private val slots = Semaphore(MAX_AT_ONCE)

    /** The image for the article at [link], or null when there is none or the page cannot be read. */
    suspend fun find(link: String): String? {
        val url = address(link)?.toHttpUrlOrNull() ?: return null
        val key = url.toString()
        val image = known.get(key) ?: slots.withPermit {
            // another row or the sheet may have asked for the same page in the meantime
            known.get(key) ?: try {
                load(url).orEmpty().also { known.put(key, it) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // not remembered, so it is tried again once the network is back
                Log.d(LOG_TAG, "could not read an article page", e)
                ""
            }
        }
        return image.ifEmpty { null }
    }

    fun clear() = known.evictAll()

    private suspend fun load(url: HttpUrl): String? = suspendCancellableCoroutine { cont ->
        val request = Request.Builder().url(url).header("User-Agent", SITE_USER_AGENT).header("Accept", "text/html").build()
        val call = client.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)

                override fun onResponse(call: Call, response: Response) =
                    cont.resumeWith(runCatching { response.use(::imageIn) })
            },
        )
    }

    private fun imageIn(response: Response): String? {
        // a server in trouble may answer properly later
        if (response.code >= 500) throw IOException("HTTP ${response.code}")
        val type = response.body.contentType()
        if (!response.isSuccessful || type?.subtype?.contains("html") != true) return null
        val source = response.body.source()
        source.request(MAX_PAGE_BYTES)
        val start = source.readByteArray(minOf(source.buffer.size, MAX_PAGE_BYTES))
        // without a charset in the header, jsoup takes the one the page names
        return pageImageUrl(Jsoup.parse(start.inputStream(), type?.charset()?.name(), response.request.url.toString()))
    }
}
