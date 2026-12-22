package io.github.bardesss.wick.ui.list

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import io.github.bardesss.wick.R
import io.github.bardesss.wick.api.ApiError
import io.github.bardesss.wick.api.Auth
import io.github.bardesss.wick.api.StreamId
import io.github.bardesss.wick.data.CredentialStore
import io.github.bardesss.wick.data.MemoryPreferences
import io.github.bardesss.wick.data.SettingsStore
import io.github.bardesss.wick.db.CountEntity
import io.github.bardesss.wick.db.FeedEntity
import io.github.bardesss.wick.db.ItemEntity
import io.github.bardesss.wick.db.LocalState
import io.github.bardesss.wick.db.PendingMarkAllEntity
import io.github.bardesss.wick.db.SnapshotDao
import io.github.bardesss.wick.db.SnapshotEntity
import io.github.bardesss.wick.db.SnapshotMetaEntity
import io.github.bardesss.wick.db.SnapshotRow
import io.github.bardesss.wick.db.WickDb
import io.github.bardesss.wick.sync.FakeReaderApi
import io.github.bardesss.wick.sync.MarkQueue
import io.github.bardesss.wick.sync.SyncEngine
import io.github.bardesss.wick.sync.inMemoryDb
import io.github.bardesss.wick.sync.newQueue
import io.github.bardesss.wick.sync.storedItems
import io.github.bardesss.wick.ui.Note
import io.github.bardesss.wick.ui.picker.PickerEntry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ListViewModelTest {
    private class MemoryCreds(start: Auth?) : CredentialStore {
        private val flow = MutableStateFlow(start)
        override fun auth() = flow.value
        override val authFlow: StateFlow<Auth?> = flow
        override suspend fun save(auth: Auth) { flow.value = auth }
        override suspend fun clear() { flow.value = null }
    }

    private lateinit var db: WickDb
    private val api = FakeReaderApi()
    private val main = UnconfinedTestDispatcher()
    private val creds = MemoryCreds(Auth("https://feeds.example.com", "tok"))
    private val settings = SettingsStore(MemoryPreferences())
    private val stores = mutableListOf<ViewModelStore>()
    private var now = 1_000_000_000L
    private var fetches = 0
    private val pagesAsked = mutableListOf<String>()
    private lateinit var queue: MarkQueue
    private lateinit var sync: SyncEngine

    @Before
    fun setUp() {
        Dispatchers.setMain(main)
        db = inMemoryDb()
        api.addFeed("feed/1", "News")
        api.addFeed("feed/2", null)
        api.beforeUnread = { fetches++ }
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() }
        db.close()
        Dispatchers.resetMain()
    }

    private fun TestScope.engine() {
        queue = db.newQueue(api, backgroundScope)
        sync = SyncEngine(api, db, queue)
    }

    private fun TestScope.vm(handle: SavedStateHandle = SavedStateHandle(), snapshots: SnapshotDao = db.snapshotDao()): ListViewModel {
        val store = ViewModelStore().also { stores += it }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = ListViewModel(
                savedState = handle,
                itemDao = db.itemDao(),
                feedDao = db.feedDao(),
                snapshotDao = snapshots,
                sync = sync,
                queue = queue,
                settings = settings,
                creds = creds,
                appScope = backgroundScope,
                clock = { now },
                work = main,
                pageImage = { link ->
                    pagesAsked += link
                    "https://e.x/page.jpg"
                },
            ) as T
        }
        return ViewModelProvider(store, factory)[ListViewModel::class.java]
    }

    /** Room delivers some changes on its own threads, so poll for a short while in real time. */
    private suspend fun <T> TestScope.settle(flow: StateFlow<T>, ok: (T) -> Boolean): T {
        repeat(150) {
            runCurrent()
            if (ok(flow.value)) return flow.value
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        return flow.value
    }

    private suspend fun TestScope.ids(vm: ListViewModel, expected: List<String>): List<String> =
        settle(vm.rows) { rows -> rows?.map { it.id } == expected }.orEmpty().map { it.id }

    /** Polls until [n] fetches have started, in real time like [settle]. */
    private suspend fun TestScope.awaitFetches(n: Int): Int {
        repeat(150) {
            runCurrent()
            if (fetches >= n) return fetches
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        return fetches
    }

    private fun seedServer() {
        api.addItem("a", "feed/1", 100)
        api.addItem("b", "feed/1", 200)
    }

    @Test
    fun refresh_replaces_snapshot() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        assertEquals(listOf("b", "a"), ids(vm, listOf("b", "a")))

        api.addItem("c", "feed/2", 300)
        vm.refresh()

        assertEquals(listOf("c", "b", "a"), ids(vm, listOf("c", "b", "a")))
        assertFalse(settle(vm.refreshing) { !it })
    }

    @Test
    fun snapshot_unchanged_by_background_sync() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        assertEquals(2, settle(vm.count) { it == 2 })

        api.addItem("c", "feed/2", 300)
        sync.backgroundSync().getOrThrow()

        assertEquals(3, settle(vm.count) { it == 3 })
        assertEquals(listOf("b", "a"), vm.rows.value?.map { it.id })
    }

    @Test
    fun state_survives_recreation() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        api.addItem("c", "feed/2", 300)
        val handle = SavedStateHandle()
        val first = vm(handle)
        ids(first, listOf("c", "b", "a"))
        first.select(StreamId.Folder("News"))
        ids(first, listOf("b", "a"))
        first.toggleRead("b")
        first.toggleRead("b")
        settle(first.read) { "b" !in it }
        val fetchesBefore = fetches

        val second = vm(handle)

        assertEquals(StreamId.Folder("News"), second.view.value)
        assertEquals(listOf("b", "a"), ids(second, listOf("b", "a")))
        assertTrue(db.storedItems(listOf("b")).single().manualUnread)
        assertEquals(fetchesBefore, fetches)
    }

    @Test
    fun cold_start_shows_stored_snapshot() = runTest(main, timeout = 30.seconds) {
        engine()
        db.itemDao().upsertKeepingLocal(
            listOf(
                ItemEntity("a", "feed/1", "T a", null, 100, null, read = false),
                ItemEntity("b", "feed/1", "T b", null, 200, null, read = false),
            ),
        )
        db.snapshotDao().replaceSnapshot(listOf("b", "a"), writtenAtMs = now)
        val gate = CompletableDeferred<Unit>()
        api.beforeUnread = { fetches++; gate.await() }

        val vm = vm()

        assertEquals(listOf("b", "a"), ids(vm, listOf("b", "a")))
        assertFalse(vm.refreshing.value)
        assertEquals(1, fetches)

        // the server has nothing unread, so the refresh empties the list
        gate.complete(Unit)
        assertEquals(emptyList<String>(), ids(vm, emptyList()))
        assertEquals(1, fetches)
    }

    @Test
    fun snapshot_survives_prune() = runTest(main, timeout = 30.seconds) {
        engine()
        db.itemDao().upsertKeepingLocal(listOf(ItemEntity("r", "feed/1", "T r", null, 100, null, read = true)))
        db.snapshotDao().replaceSnapshot(listOf("r"), writtenAtMs = now)

        sync.refresh(StreamId.All, oldestFirst = false).getOrThrow()

        assertEquals(listOf("r"), db.storedItems(listOf("r")).map { it.id })
    }

    @Test
    fun refresh_failure_keeps_list_and_shows_message() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))

        api.addItem("c", "feed/2", 300)
        api.failNext(1)
        vm.refresh()

        assertEquals(Note(R.string.error_unreachable), settle(vm.message) { it != null })
        assertEquals(listOf("b", "a"), vm.rows.value?.map { it.id })

        vm.refresh()
        ids(vm, listOf("c", "b", "a"))
        assertNull(settle(vm.message) { it == null })
    }

    @Test
    fun bad_credentials_sign_out() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))

        api.failNext(1, ApiError.BadCredentials)
        vm.refresh()

        settle(creds.authFlow) { it == null }
        assertNull(creds.auth())
    }

    @Test
    fun forbidden_keeps_the_sign_in_and_says_so() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))

        api.failNext(1, ApiError.Forbidden)
        vm.refresh()

        assertEquals(Note(R.string.error_forbidden), settle(vm.message) { it != null })
        assertEquals("tok", creds.auth()?.token)
    }

    @Test
    fun a_stuck_mark_all_leaves_a_note_after_a_successful_refresh() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))

        db.queueDao().enqueueAll(PendingMarkAllEntity(streamRaw = StreamId.All.raw, olderThanUsec = 1_000_000))
        api.failNext(1, ApiError.Http(500))
        vm.refresh()
        assertEquals(Note(R.string.note_marks_unsent), settle(vm.message) { it != null })

        // the server takes it on the next try, and the note goes
        vm.refresh()
        assertNull(settle(vm.message) { it == null })
    }

    @Test
    fun resume_after_30_minutes_refreshes() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        api.addItem("c", "feed/2", 300)

        vm.onBackground()
        now += 10 * 60_000L
        vm.onForeground()
        runCurrent()
        assertEquals(listOf("b", "a"), vm.rows.value?.map { it.id })

        vm.onBackground()
        now += 31 * 60_000L
        vm.onForeground()
        assertEquals(listOf("c", "b", "a"), ids(vm, listOf("c", "b", "a")))
    }

    private fun frame(t: Long, vararg rows: Pair<String, Int>, firstIndex: Int = 0, shown: Any? = null): ListFrame =
        ListFrame(
            nowMs = t,
            viewportStart = 0,
            viewportEnd = 800,
            items = rows.mapIndexed { n, (id, offset) -> FrameItem(id, firstIndex + n, offset, 100) },
            shown = shown,
        )

    @Test
    fun scrolled_past_rows_are_marked_read() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        settle(vm.refreshing) { !it }

        for (t in 0L..400L step 16) vm.onVisible(frame(t, "b" to 0, "a" to 100))
        // b has left the top; a is still on screen
        vm.onVisible(frame(420, "a" to 0, firstIndex = 1))

        assertEquals(setOf("b"), settle(vm.read) { it == setOf("b") })
    }

    @Test
    fun row_dropped_below_a_pinned_row_is_marked_read() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        api.addItem("p", "feed/1", 50)
        api.addItem("c", "feed/1", 300)
        api.addItem("d", "feed/1", 400)
        val vm = vm()
        ids(vm, listOf("d", "c", "b", "a", "p"))
        settle(vm.refreshing) { !it }

        fun at(t: Long, vararg rows: Triple<String, Int, Int>) = ListFrame(
            nowMs = t,
            viewportStart = 0,
            viewportEnd = 800,
            items = rows.map { (id, index, offset) -> FrameItem(id, index, offset, 100) },
            shown = null,
        )
        // p is kept composed above the viewport; b is the first row on screen
        for (t in 0L..400L step 16) {
            vm.onVisible(at(t, Triple("p", 0, -150), Triple("b", 5, 0), Triple("a", 6, 100), Triple("c", 7, 200)))
        }
        vm.onVisible(at(420, Triple("p", 0, -150), Triple("a", 6, 0), Triple("c", 7, 100), Triple("d", 8, 200)))

        assertEquals(setOf("b"), settle(vm.read) { it == setOf("b") })
    }

    @Test
    fun recently_read_lists_what_was_read_here_and_scrolling_marks_nothing() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        settle(vm.refreshing) { !it }
        for (t in 0L..400L step 16) vm.onVisible(frame(t, "b" to 0, "a" to 100))
        vm.onVisible(frame(420, "a" to 0, firstIndex = 1))
        settle(vm.read) { it == setOf("b") }

        vm.select(StreamId.Read)

        assertEquals(listOf("b"), ids(vm, listOf("b")))
        settle(vm.refreshing) { !it }
        vm.toggleRead("b")
        settle(vm.read) { it.isEmpty() }
        // b is unread again, and dwelling on it and scrolling it away leaves it that way
        for (t in 0L..400L step 16) vm.onVisible(frame(t, "b" to 0))
        vm.onVisible(frame(420, firstIndex = 1))
        vm.markAllRead()
        queue.awaitApplied()

        assertEquals(emptySet<String>(), settle(vm.read) { it.isNotEmpty() })
        assertTrue(db.queueDao().pendingAll().isEmpty())
    }

    @Test
    fun time_on_screen_in_another_list_does_not_count() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        settle(vm.refreshing) { !it }

        // b and a earn their time in one list, say all unread
        val before = Any()
        for (t in 0L..400L step 16) vm.onVisible(frame(t, "b" to 0, "a" to 100, shown = before))
        // a feed holding the same items opens, and while it jumps into place b passes the top
        val after = Any()
        vm.onVisible(frame(420, "b" to 0, "a" to 100, shown = after))
        vm.onVisible(frame(436, "a" to 0, firstIndex = 1, shown = after))
        runCurrent()

        assertEquals(emptySet<String>(), settle(vm.read) { it.isNotEmpty() })
    }

    @Test
    fun rows_marked_unread_by_hand_are_not_marked_by_scroll() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        settle(vm.refreshing) { !it }
        vm.toggleRead("b")
        settle(vm.read) { "b" in it }
        vm.toggleRead("b")
        settle(vm.read) { "b" !in it }

        for (t in 0L..400L step 16) vm.onVisible(frame(t, "b" to 0, "a" to 100))
        vm.onVisible(frame(420, "a" to 0, firstIndex = 1))
        runCurrent()

        assertEquals(emptySet<String>(), settle(vm.read) { it.isNotEmpty() })
    }

    @Test
    fun open_marks_read() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))

        vm.open("a")

        assertEquals(setOf("a"), settle(vm.read) { it == setOf("a") })
    }

    @Test
    fun only_time_away_counts_on_return() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        val before = awaitFetches(1)
        api.addItem("c", "feed/2", 300)

        // the list has been read for 40 minutes, then the user leaves for 10 seconds
        now += 40 * 60_000L
        vm.onBackground()
        now += 10_000L
        vm.onForeground()
        runCurrent()
        assertEquals(before, fetches)
        assertEquals(listOf("b", "a"), vm.rows.value?.map { it.id })

        vm.onBackground()
        now += 31 * 60_000L
        vm.onForeground()
        assertEquals(listOf("c", "b", "a"), ids(vm, listOf("c", "b", "a")))
        assertEquals(before + 1, fetches)
    }

    @Test
    fun restored_stale_list_refreshes() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val handle = SavedStateHandle()
        ids(vm(handle), listOf("b", "a"))
        val before = awaitFetches(1)
        api.addItem("c", "feed/2", 300)

        // the process died and comes back after 31 minutes
        now += 31 * 60_000L
        val restored = vm(handle)

        assertEquals(listOf("c", "b", "a"), ids(restored, listOf("c", "b", "a")))
        assertEquals(before + 1, fetches)
    }

    @Test
    fun restored_fresh_list_does_not_refresh() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val handle = SavedStateHandle()
        ids(vm(handle), listOf("b", "a"))
        val before = awaitFetches(1)
        api.addItem("c", "feed/2", 300)

        now += 5 * 60_000L
        val restored = vm(handle)

        assertEquals(listOf("b", "a"), ids(restored, listOf("b", "a")))
        runCurrent()
        assertEquals(before, fetches)
    }

    @Test
    fun rows_scrolled_past_during_a_refresh_are_marked() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        settle(vm.refreshing) { !it }
        val gate = CompletableDeferred<Unit>()
        api.beforeUnread = { fetches++; gate.await() }
        vm.refresh()
        assertTrue(vm.refreshing.value)

        for (t in 0L..400L step 16) vm.onVisible(frame(t, "b" to 0, "a" to 100))
        vm.onVisible(frame(420, "a" to 0, firstIndex = 1))

        assertEquals(setOf("b"), settle(vm.read) { it == setOf("b") })
        gate.complete(Unit)
        settle(vm.refreshing) { !it }
    }

    @Test
    fun mark_all_uses_view_feeds_and_newest_loaded() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        api.addItem("c", "feed/2", 300)
        val vm = vm()
        ids(vm, listOf("c", "b", "a"))
        vm.select(StreamId.Folder("News"))
        ids(vm, listOf("b", "a"))
        // arrives after the list was loaded, so mark all must leave it alone
        api.addItem("d", "feed/1", 250)

        vm.markAllRead()

        assertEquals(listOf("d"), ids(vm, listOf("d")))
        assertEquals(listOf(StreamId.Folder("News").raw to 201_000_000L), api.markAllCalls)
        assertTrue(api.isRead("a") && api.isRead("b"))
        assertFalse(api.isRead("c") || api.isRead("d"))
        val c = db.storedItems(listOf("c")).single()
        assertFalse(c.read)
    }

    @Test
    fun cold_start_restores_view_header() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        db.itemDao().upsertKeepingLocal(
            listOf(
                ItemEntity("a", "feed/1", "T a", null, 100, null, read = false),
                ItemEntity("b", "feed/1", "T b", null, 200, null, read = false),
            ),
        )
        db.snapshotDao().replaceSnapshot(listOf("b", "a"), writtenAtMs = now, viewRaw = StreamId.Folder("News").raw)

        val vm = vm()

        assertEquals(StreamId.Folder("News"), settle(vm.view) { it == StreamId.Folder("News") })
        assertEquals("News", settle(vm.viewName) { it == "News" })
        assertEquals(listOf("b", "a"), ids(vm, listOf("b", "a")))
    }

    @Test
    fun picker_lists_folders_with_counts() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))

        val entries = settle(vm.picker) { it.size > 2 }

        assertEquals(PickerEntry.All(2), entries.first())
        assertEquals(PickerEntry.Recent, entries[1])
        assertEquals(PickerEntry.Folder("News", 2), entries[2])
    }

    @Test
    fun a_folded_folder_loses_its_feeds_in_the_picker_and_stays_folded() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        settle(vm.picker) { it.size > 2 }

        vm.toggleFolder("News")
        runCurrent()
        val folded = settle(vm.picker) { list -> list.none { it is PickerEntry.Feed } }

        assertEquals(PickerEntry.Folder("News", 2, collapsed = true), folded[2])
        assertEquals(setOf("News"), settings.collapsedFolders.first())
    }

    @Test
    fun mark_all_with_nothing_loaded_does_nothing() = runTest(main, timeout = 30.seconds) {
        engine()
        val vm = vm()
        ids(vm, emptyList())
        settle(vm.refreshing) { !it }
        api.addItem("a", "feed/1", 100)

        vm.markAllRead()
        runCurrent()

        assertTrue(api.markAllCalls.isEmpty())
        assertFalse(api.isRead("a"))
    }

    @Test
    fun mark_all_works_from_the_count_when_the_list_has_no_rows() = runTest(main, timeout = 30.seconds) {
        engine()
        val vm = vm()
        ids(vm, emptyList())
        settle(vm.refreshing) { !it }
        // sync stored an item the snapshot does not hold, so the header counts it
        db.feedDao().replaceAll(listOf(FeedEntity("feed/1", "News", null, null)))
        db.feedDao().replaceCounts(listOf(CountEntity("feed/1", 1)))
        db.itemDao().upsertKeepingLocal(listOf(ItemEntity("x", "feed/1", "T x", null, 150, null, read = false)))
        assertEquals(1, settle(vm.count) { it == 1 })
        assertTrue(vm.rows.value.isNullOrEmpty())

        vm.markAllRead()
        awaitMarkAll()

        assertEquals(listOf(StreamId.All.raw to 151_000_000L), api.markAllCalls)
    }

    @Test
    fun the_sheet_has_an_image_only_while_the_setting_is_on() = runTest(main, timeout = 30.seconds) {
        engine()
        api.addItem("a", "feed/1", 100, html = "<p>Text</p><img src=\"/pic.jpg\">", url = "https://e.x/post")
        val vm = vm()
        ids(vm, listOf("a"))

        assertEquals("https://e.x/pic.jpg", vm.sheetBody("a", "https://e.x/post").imageUrl)

        settings.setLeadImages(false)
        val off = vm.sheetBody("a", "https://e.x/post")

        assertNull(off.imageUrl)
        assertEquals("Text", off.text?.text)
    }

    @Test
    fun a_sheet_asks_the_article_page_only_with_both_settings_on() = runTest(main, timeout = 30.seconds) {
        engine()
        val vm = vm()

        assertNull(vm.sheetPageImage("https://e.x/post"))
        settings.setPageImages(true)
        settings.setLeadImages(false)
        assertNull(vm.sheetPageImage("https://e.x/post"))
        assertEquals(emptyList<String>(), pagesAsked)

        settings.setLeadImages(true)
        assertEquals("https://e.x/page.jpg", vm.sheetPageImage("https://e.x/post"))
        assertNull(vm.sheetPageImage(null))
    }

    @Test
    fun the_settings_decide_where_thumbnails_come_from() = runTest(main, timeout = 30.seconds) {
        engine()
        val vm = vm()

        assertEquals(Thumbnails.Off, settle(vm.thumbnails) { it == Thumbnails.Off })
        settings.setPageImages(true)
        assertEquals(Thumbnails.Off, vm.thumbnails.value)
        settings.setThumbnails(true)
        assertEquals(Thumbnails.FeedOrPage, settle(vm.thumbnails) { it == Thumbnails.FeedOrPage })
        settings.setPageImages(false)
        assertEquals(Thumbnails.Feed, settle(vm.thumbnails) { it == Thumbnails.Feed })
    }

    @Test
    fun a_thumbnail_asks_the_article_page_only_when_allowed_and_needed() = runTest(main, timeout = 30.seconds) {
        engine()
        api.addItem("a", "feed/1", 200, html = "<img src=\"/pic.jpg\">", url = "https://e.x/a")
        api.addItem("b", "feed/1", 100, html = "<p>Text</p>", url = "https://e.x/b")
        val vm = vm()
        ids(vm, listOf("a", "b"))
        val (a, b) = vm.rows.value!!

        assertNull(vm.thumbnail(a, Thumbnails.Off))
        assertNull(vm.thumbnail(b, Thumbnails.Feed))
        assertEquals("https://e.x/pic.jpg", vm.thumbnail(a, Thumbnails.FeedOrPage))
        assertEquals(emptyList<String>(), pagesAsked)

        assertEquals("https://e.x/page.jpg", vm.thumbnail(b, Thumbnails.FeedOrPage))
        assertEquals("https://e.x/page.jpg", vm.knownThumbnail(b, Thumbnails.FeedOrPage))
        // turning the article pages off also drops what came from them
        assertNull(vm.knownThumbnail(b, Thumbnails.Feed))
        assertEquals(listOf("https://e.x/b"), pagesAsked)
    }

    @Test
    fun mark_all_covers_stored_unread_items_newer_than_the_rows() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        settle(vm.refreshing) { !it }
        // sync stored an item the list has not picked up
        db.itemDao().upsertKeepingLocal(listOf(ItemEntity("n", "feed/1", "T n", null, 300, null, read = false)))

        vm.markAllRead()
        awaitMarkAll()

        assertEquals(listOf(StreamId.All.raw to 301_000_000L), api.markAllCalls)
    }

    @Test
    fun mark_all_with_nothing_stored_uses_now() = runTest(main, timeout = 30.seconds) {
        engine()
        val vm = vm()
        ids(vm, emptyList())
        settle(vm.refreshing) { !it }
        db.feedDao().replaceAll(listOf(FeedEntity("feed/1", "News", null, null)))
        db.feedDao().replaceCounts(listOf(CountEntity("feed/1", 4)))
        assertEquals(4, settle(vm.count) { it == 4 })

        vm.markAllRead()
        awaitMarkAll()

        assertEquals(listOf(StreamId.All.raw to (now / 1000 + 1) * 1_000_000), api.markAllCalls)
    }

    private suspend fun TestScope.awaitMarkAll() {
        repeat(150) {
            runCurrent()
            if (api.markAllCalls.isNotEmpty()) return
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
    }

    @Test
    fun selecting_the_current_view_refreshes() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = vm()
        ids(vm, listOf("b", "a"))
        settle(vm.refreshing) { !it }
        api.addItem("c", "feed/2", 300)

        vm.select(StreamId.All)

        assertEquals(listOf("c", "b", "a"), ids(vm, listOf("c", "b", "a")))
    }

    @Test
    fun initial_view_seeds_the_header_before_anything_loads() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = ListViewModel(
            savedState = SavedStateHandle(), itemDao = db.itemDao(), feedDao = db.feedDao(), snapshotDao = db.snapshotDao(),
            sync = sync, queue = queue, settings = settings, creds = creds, appScope = backgroundScope,
            initialView = StreamId.Folder("News").raw, clock = { now }, work = main,
        )
        assertEquals(StreamId.Folder("News"), vm.view.value)
    }

    @Test
    fun stale_view_from_another_account_falls_back_to_all() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        val vm = ListViewModel(
            savedState = SavedStateHandle(), itemDao = db.itemDao(), feedDao = db.feedDao(), snapshotDao = db.snapshotDao(),
            sync = sync, queue = queue, settings = settings, creds = creds, appScope = backgroundScope,
            initialView = StreamId.Folder("Other account folder").raw, clock = { now }, work = main,
        )

        assertEquals(StreamId.All, settle(vm.view) { it == StreamId.All })
        assertEquals(listOf("b", "a"), ids(vm, listOf("b", "a")))
    }

    /** The real snapshot store, except that the write after [holdNext] waits for [gate]. */
    private class HeldSnapshots(private val real: SnapshotDao) : SnapshotDao() {
        var holdNext = false
        val gate = CompletableDeferred<Unit>()

        override suspend fun clear() = error("unused")
        override suspend fun insert(rows: List<SnapshotEntity>) = error("unused")
        override suspend fun setMeta(meta: SnapshotMetaEntity) = error("unused")
        override fun snapshotIds(): Flow<List<String>> = real.snapshotIds()
        override suspend fun writtenAt(): Long? = real.writtenAt()
        override suspend fun viewRaw(): String? = real.viewRaw()
        override suspend fun rowsNow(): List<SnapshotRow> = real.rowsNow()
        override fun states(): Flow<List<LocalState>> = real.states()

        override suspend fun replaceSnapshot(ids: List<String>, writtenAtMs: Long, viewRaw: String) {
            if (holdNext) {
                holdNext = false
                gate.await()
            }
            real.replaceSnapshot(ids, writtenAtMs, viewRaw)
        }
    }

    @Test
    fun quick_view_switches_leave_the_last_views_list() = runTest(main, timeout = 30.seconds) {
        engine()
        seedServer()
        api.addItem("c", "feed/2", 300)
        val snapshots = HeldSnapshots(db.snapshotDao())
        val vm = vm(snapshots = snapshots)
        ids(vm, listOf("c", "b", "a"))
        settle(vm.refreshing) { !it }
        val server = CompletableDeferred<Unit>()
        api.beforeUnread = { fetches++; server.await() }

        // the list for feed 1 is still being written when feed 2 is picked
        snapshots.holdNext = true
        vm.select(StreamId.Feed("feed/1"))
        runCurrent()
        vm.select(StreamId.Feed("feed/2"))
        runCurrent()
        snapshots.gate.complete(Unit)

        assertEquals(listOf("c"), ids(vm, listOf("c")))
        runCurrent()
        assertEquals(StreamId.Feed("feed/2").raw, db.snapshotDao().viewRaw())
        assertEquals(listOf("c"), vm.rows.value?.map { it.id })
        server.complete(Unit)
    }

    @Test
    fun mark_all_ignores_rows_of_another_view() = runTest(main, timeout = 30.seconds) {
        engine()
        db.feedDao().replaceAll(listOf(FeedEntity("feed/1", "News", null, null), FeedEntity("feed/2", "Other", null, null)))
        db.itemDao().upsertKeepingLocal(
            listOf(
                ItemEntity("a", "feed/1", "T a", null, 100, null, read = false),
                ItemEntity("b", "feed/1", "T b", null, 200, null, read = false),
                ItemEntity("c", "feed/2", "T c", null, 300, null, read = false),
            ),
        )
        // the stored list belongs to all unread and holds a newer item of feed 2
        db.snapshotDao().replaceSnapshot(listOf("c", "b", "a"), writtenAtMs = now, viewRaw = StreamId.All.raw)
        val handle = SavedStateHandle().apply { set("view", StreamId.Feed("feed/1").raw) }
        val vm = vm(handle)
        ids(vm, listOf("c", "b", "a"))
        assertEquals(StreamId.Feed("feed/1"), vm.view.value)

        vm.markAllRead()
        awaitMarkAll()

        assertEquals(listOf(StreamId.Feed("feed/1").raw to (200 + 1) * 1_000_000L), api.markAllCalls)
    }
}
