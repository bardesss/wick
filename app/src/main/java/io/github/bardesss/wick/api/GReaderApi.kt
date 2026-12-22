package io.github.bardesss.wick.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.UnknownServiceException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Auth(val server: String, val token: String) {
    override fun toString() = "Auth(server=$server, token=***)"
}

private const val READ = "user/-/state/com.google/read"
private const val LISTING_PAGE = 1000
private const val EDIT_BATCH = 100

// above any real number of unread items in one feed, so one request counts them all
private const val COUNT_LIMIT = 100_000

class GReaderApi(
    private val client: OkHttpClient,
    private val auth: () -> Auth?,
) : ReaderApi {

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    // the edit token belongs to the sign in it was fetched for
    @Volatile
    private var editToken: Pair<Auth, String>? = null

    override suspend fun login(server: String, user: String, apiKey: String): String {
        val url = root(server).newBuilder().addPathSegments("accounts/ClientLogin").build()
        val body = FormBody.Builder().add("Email", user).add("Passwd", apiKey).build()
        val request = Request.Builder().url(url).post(body).build()
        // the server refuses a sign in with a 403 when the key is wrong
        val text = execute(request) { code ->
            when (code) {
                403 -> ApiError.BadCredentials
                404 -> ApiError.NoGReaderApi
                else -> null
            }
        }
        // a 2xx without an Auth line at all is some other web app answering this path
        val line = text.lineSequence().firstOrNull { it.startsWith("Auth=") } ?: throw ApiError.NoGReaderApi
        return line.removePrefix("Auth=").trim().takeIf { it.isNotEmpty() } ?: throw ApiError.BadCredentials
    }

    override suspend fun feeds(): List<Feed> {
        val text = get("subscription/list") { addQueryParameter("output", "json") }
        return decode<SubscriptionListDto>(text).subscriptions.map {
            Feed(
                id = it.id,
                title = decodeEntities(it.title),
                folder = it.categories.firstOrNull()?.label?.takeIf { l -> l.isNotEmpty() },
                iconUrl = it.iconUrl?.takeIf { u -> u.isNotEmpty() },
            )
        }
    }

    override suspend fun unreadCounts(): List<UnreadCount> {
        val text = get("unread-count") { addQueryParameter("output", "json") }
        if (isStub(text)) return countsByIds()
        return decode<UnreadCountsDto>(text).unreadcounts
            .map { UnreadCount(it.id, it.count.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()) }
    }

    override suspend fun unread(
        stream: StreamId,
        oldestFirst: Boolean,
        max: Int,
        continuation: String?,
    ): Page {
        val text = get("stream/contents/" + stream.encodedPath, encoded = true) {
            addQueryParameter("output", "json")
            addListing(oldestFirst, max, continuation)
        }
        if (isStub(text)) return unreadByIds(stream, oldestFirst, max, continuation)
        val dto = decode<StreamContentsDto>(text)
        return Page(dto.items.map { it.toItem() }, dto.continuation?.takeIf { it.isNotEmpty() })
    }

    override suspend fun setRead(itemIds: List<String>, read: Boolean) {
        if (itemIds.isEmpty()) return
        post("edit-tag") { token ->
            val b = FormBody.Builder()
            itemIds.forEach { b.add("i", it) }
            b.add(if (read) "a" else "r", READ)
            b.add("T", token)
            b.build()
        }
    }

    override suspend fun markAllRead(stream: StreamId, olderThanUsec: Long) {
        if (isFreshRss()) return markEachRead(stream, olderThanUsec)
        post("mark-all-as-read") { token ->
            FormBody.Builder()
                .add("s", stream.raw)
                .add("ts", olderThanUsec.toString())
                .add("T", token)
                .build()
        }
    }

    private fun isFreshRss() =
        currentAuth().server.trimEnd('/').endsWith(KnownApiPaths.FRESHRSS, ignoreCase = true)

    /**
     * FreshRSS compares the mark-all cutoff with the time it fetched an item, not the time the item
     * was published. It answers OK and leaves items unread, so mark the items by id instead.
     */
    private suspend fun markEachRead(stream: StreamId, olderThanUsec: Long) {
        val ids = LinkedHashSet<String>()
        var continuation: String? = null
        do {
            val page = unread(stream, oldestFirst = false, LISTING_PAGE, continuation)
            page.items.filter { it.publishedSec * 1_000_000 < olderThanUsec }.mapTo(ids) { it.id }
            val next = page.continuation.takeIf { it != continuation }
            continuation = next
        } while (next != null)
        ids.chunked(EDIT_BATCH).forEach { setRead(it, true) }
    }

    /** Miniflux answers an empty array on the calls it does not implement. */
    private fun isStub(text: String) = text.trim() == "[]"

    private suspend fun countsByIds(): List<UnreadCount> = coroutineScope {
        feeds().map { feed ->
            async {
                val ids = unreadIds(StreamId.Feed(feed.id), oldestFirst = false, COUNT_LIMIT, continuation = null)
                UnreadCount(feed.id, ids.itemRefs.size)
            }
        }.awaitAll()
    }

    /** Lists the ids first and then asks for those items, for a server without stream/contents. */
    private suspend fun unreadByIds(
        stream: StreamId,
        oldestFirst: Boolean,
        max: Int,
        continuation: String?,
    ): Page {
        // Miniflux cannot list a folder, so pick its feeds out of the whole account
        val folderFeeds = (stream as? StreamId.Folder)?.feedIds(feeds())?.toSet()
        val source = if (folderFeeds == null) stream else StreamId.All
        var next = continuation
        var items: List<Item>
        do {
            val ids = unreadIds(source, oldestFirst, max, next)
            items = itemsByIds(ids.itemRefs.map { it.id })
            if (folderFeeds != null) items = items.filter { it.feedId in folderFeeds }
            next = ids.continuation?.takeIf { it.isNotEmpty() && it != next }
            // a page without items reads as a stalled server, so move on to one that has some
        } while (items.isEmpty() && next != null)
        return Page(items, next)
    }

    private suspend fun unreadIds(
        stream: StreamId,
        oldestFirst: Boolean,
        max: Int,
        continuation: String?,
    ): ItemIdsDto = decode(
        get("stream/items/ids") {
            addQueryParameter("output", "json")
            addQueryParameter("s", stream.raw)
            addListing(oldestFirst, max, continuation)
        },
    )

    /** The items in the order of [ids]; the server returns them in an order of its own. */
    private suspend fun itemsByIds(ids: List<String>): List<Item> {
        if (ids.isEmpty()) return emptyList()
        val text = post("stream/items/contents") { token ->
            val b = FormBody.Builder().add("output", "json").add("T", token)
            ids.forEach { b.add("i", it) }
            b.build()
        }
        val byNumber = decode<StreamContentsDto>(text).items.associateBy {
            it.id.substringAfterLast('/').toULongOrNull(16)
        }
        return ids.mapNotNull { id -> id.toULongOrNull()?.let { byNumber[it] }?.toItem() }
    }

    private fun HttpUrl.Builder.addListing(oldestFirst: Boolean, max: Int, continuation: String?) {
        addQueryParameter("xt", READ)
        addQueryParameter("n", max.toString())
        if (oldestFirst) addQueryParameter("r", "o")
        if (continuation != null) addQueryParameter("c", continuation)
    }

    // a full listing is a lot of json; callers may be on the main thread
    private suspend inline fun <reified T> decode(text: String): T =
        withContext(Dispatchers.Default) {
            try {
                json.decodeFromString<T>(text)
            } catch (e: SerializationException) {
                throw ApiError.Malformed
            } catch (e: IllegalArgumentException) {
                throw ApiError.Malformed
            }
        }

    private fun currentAuth(): Auth = auth() ?: throw ApiError.BadCredentials

    private fun root(server: String): HttpUrl =
        (server.trim().trimEnd('/') + "/").toHttpUrlOrNull()
            ?: throw ApiError.Unreachable

    private fun apiUrl(a: Auth, path: String, encoded: Boolean = false): HttpUrl {
        val b = root(a.server).newBuilder()
        val full = "reader/api/0/$path"
        return (if (encoded) b.addEncodedPathSegments(full) else b.addPathSegments(full)).build()
    }

    private suspend fun get(
        path: String,
        encoded: Boolean = false,
        query: HttpUrl.Builder.() -> Unit,
    ): String {
        val a = currentAuth()
        val url = apiUrl(a, path, encoded).newBuilder().apply(query).build()
        val request = Request.Builder().url(url).header("Authorization", "GoogleLogin auth=${a.token}").build()
        return execute(request)
    }

    private suspend fun fetchToken(a: Auth): String {
        val request = Request.Builder()
            .url(apiUrl(a, "token"))
            .header("Authorization", "GoogleLogin auth=${a.token}")
            .build()
        return execute(request).trim()
    }

    private suspend fun post(path: String, form: (String) -> FormBody): String {
        val a = currentAuth()
        var retried = false
        while (true) {
            val token = editToken?.takeIf { it.first == a }?.second
                ?: fetchToken(a).also { editToken = a to it }
            val request = Request.Builder()
                .url(apiUrl(a, path))
                .header("Authorization", "GoogleLogin auth=${a.token}")
                .post(form(token))
                .build()
            try {
                return execute(request)
            } catch (e: ApiError) {
                // servers reject a stale edit token with 400 or 403 as well as 401
                val staleToken = e is ApiError.BadCredentials || e is ApiError.Forbidden ||
                    (e is ApiError.Http && e.code == 400)
                if (!staleToken || retried) throw e
                retried = true
                editToken = null
            }
        }
    }

    /** Runs [request]; cancelling the caller cancels the call at once, not after OkHttp's own timeouts. */
    private suspend fun execute(request: Request, map: (Int) -> ApiError? = { null }): String =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e.toApiError(call.request()))

                override fun onResponse(call: Call, response: Response) {
                    val text = try {
                        response.use { r ->
                            if (!r.isSuccessful) throw (map(r.code) ?: statusError(r.code))
                            r.body.string()
                        }
                    } catch (e: Exception) {
                        cont.resumeWithException(if (e is IOException) e.toApiError(call.request()) else e)
                        return
                    }
                    cont.resume(text)
                }
            })
        }

    private fun statusError(code: Int): ApiError =
        when (code) {
            401 -> ApiError.BadCredentials
            403 -> ApiError.Forbidden
            else -> ApiError.Http(code)
        }

    // the platform refuses plain http, which is not the same as a server that cannot be reached;
    // the same exception also reports a TLS handshake with no common protocol on an https address
    private fun IOException.toApiError(request: Request): ApiError =
        if (this is UnknownServiceException && !request.url.isHttps) ApiError.Cleartext else ApiError.Unreachable
}
