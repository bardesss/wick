package io.github.bardesss.wick.ui.list

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.bardesss.wick.R
import io.github.bardesss.wick.api.StreamId
import io.github.bardesss.wick.data.LinkTarget
import io.github.bardesss.wick.ui.HeaderIcon
import io.github.bardesss.wick.ui.isWebUrl
import io.github.bardesss.wick.ui.openLink
import io.github.bardesss.wick.ui.picker.ARM_TIMEOUT_MS
import io.github.bardesss.wick.ui.picker.MarkAllArm
import io.github.bardesss.wick.ui.picker.PickerDrawer
import io.github.bardesss.wick.ui.picker.show
import io.github.bardesss.wick.ui.rememberHaptics
import io.github.bardesss.wick.ui.rememberReducedMotion
import io.github.bardesss.wick.ui.resolve
import io.github.bardesss.wick.ui.sheet.SheetBody
import io.github.bardesss.wick.ui.sheet.SummarySheet
import io.github.bardesss.wick.ui.theme.InstrumentSans
import io.github.bardesss.wick.ui.theme.TapTarget
import io.github.bardesss.wick.ui.theme.WickColors
import io.github.bardesss.wick.ui.theme.WickText
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val CountStyle = TextStyle(fontFamily = InstrumentSans, fontSize = 14.sp, fontFeatureSettings = "tnum")
private val ToastStyle = TextStyle(fontFamily = InstrumentSans, fontSize = 13.5.sp)
private val ToastShape = RoundedCornerShape(12.dp)
private val FlameSize = 28.dp
private val MarkAllHeight = 32.dp
private val MarkAllShape = RoundedCornerShape(18.dp)
private val ArmedStyle = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Medium, fontSize = 12.5.sp)
private val PillShape = RoundedCornerShape(16.dp)
private val PillStyle = TextStyle(fontFamily = InstrumentSans, fontWeight = FontWeight.Medium, fontSize = 13.sp)
private val SearchStyle = TextStyle(fontFamily = InstrumentSans, fontSize = 15.sp)
private val SearchShape = RoundedCornerShape(12.dp)
private const val ARM_TIMEOUT_MS = 4000L

/** The gap must hold this long before the pill shows, since a row turns read a moment before the count drops. */
const val PILL_DELAY_MS = 600L

// the snapshot lands a moment after the refresh reports done
private const val SETTLE_MS = 400L
private const val FOOTER_KEY = 0

/**
 * How many unread items the header counts that the list does not show. Background sync moves the
 * count; the list only changes on a refresh. A [capped] snapshot cannot take more, and a refresh that did not close the gap leaves the count it ended on in
 * [suppressedAt] until the count moves again; neither is worth offering a refresh for.
 */
fun newItems(count: Int, unreadRowsInSnapshot: Int, capped: Boolean = false, suppressedAt: Int? = null): Int = when {
    capped || count == suppressedAt -> 0
    else -> (count - unreadRowsInSnapshot).coerceAtLeast(0)
}

/** A refresh that left the gap no smaller than it found it, so another one would not help either. */
fun refreshGainedNothing(gapBefore: Int, gapAfter: Int): Boolean = gapBefore > 0 && gapAfter >= gapBefore

/** The rows whose title or feed name holds each word of [query], ignoring case. A blank query keeps them all. */
fun searchRows(rows: List<RowModel>, query: String): List<RowModel> {
    val words = query.split(' ', '\t').filter { it.isNotEmpty() }
    if (words.isEmpty()) return rows
    return rows.filter { row -> words.all { row.title.contains(it, ignoreCase = true) || row.source.contains(it, ignoreCase = true) } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(vm: ListViewModel, onOpenSettings: () -> Unit) {
    val context = LocalContext.current
    val rows by vm.rows.collectAsStateWithLifecycle()
    val read = vm.read.collectAsStateWithLifecycle()
    val count by vm.count.collectAsStateWithLifecycle()
    val name by vm.viewName.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val capped by vm.capped.collectAsStateWithLifecycle()
    val view by vm.view.collectAsStateWithLifecycle()
    val picker by vm.picker.collectAsStateWithLifecycle()
    val thumbnails by vm.thumbnails.collectAsStateWithLifecycle()
    val source = thumbnails
    val thumbnailOf: (@Composable (RowModel) -> String?)? =
        if (source == null || source == Thumbnails.Off) null else ({ row -> rememberThumbnail(vm, row, source) })
    val listState = rememberLazyListState()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val arm = remember { MarkAllArm() }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onBackground() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onForeground() }

    // ages only move once a minute
    val nowSec by produceState(System.currentTimeMillis() / 1000) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            value = System.currentTimeMillis() / 1000
        }
    }

    TopOnNewSnapshot(remember(rows) { rows?.map { it.id } }, listState)

    val haptics = rememberHaptics(vm.haptics)
    val reducedMotion by rememberReducedMotion()
    val scope = rememberCoroutineScope()
    // closing the drawer, however it happens, disarms "Mark all read"
    LaunchedEffect(drawerState) {
        snapshotFlow { drawerState.currentValue }.collect { if (it == DrawerValue.Closed) arm.disarm() }
    }
    // an armed "Mark all read" is dropped after a pause, and when the list moves
    LaunchedEffect(arm.armed) {
        if (arm.armed) {
            delay(ARM_TIMEOUT_MS)
            arm.disarm()
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { if (it) arm.disarm() }
    }
    val snackbar = remember { SnackbarHostState() }
    val toast = remember { arrayOfNulls<Job>(1) }
    val markedRead = stringResource(R.string.list_marked_read)
    val markedUnread = stringResource(R.string.list_marked_unread)
    var sheetId by rememberSaveable { mutableStateOf<String?>(null) }

    val linkTarget by vm.linkTarget.collectAsStateWithLifecycle(LinkTarget.InApp)
    val noBrowser = stringResource(R.string.list_no_browser)
    val open = remember(vm, context, linkTarget, noBrowser) {
        { row: RowModel ->
            row.url?.takeIf(::isWebUrl)?.let { url ->
                // a row is read only once its link really opened
                if (openLink(context, url, linkTarget)) {
                    vm.open(row.id)
                } else {
                    toast[0]?.cancel()
                    toast[0] = scope.launch { snackbar.showSnackbar(noBrowser) }
                }
            }
            Unit
        }
    }

    PickerDrawer(
        state = drawerState,
        entries = picker,
        selected = view,
        markCount = count,
        armed = arm.armed,
        animate = !reducedMotion,
        onToggleFolder = vm::toggleFolder,
        onSelect = { v ->
            // a view switch must not leave an armed mark all to confirm against the new view
            arm.disarm()
            vm.select(v)
            scope.launch { drawerState.show(open = false, animate = !reducedMotion) }
        },
        onMarkAll = {
            if (arm.tap(count > 0)) {
                haptics.confirm()
                vm.markAllRead()
                scope.launch { drawerState.show(open = false, animate = !reducedMotion) }
            }
        },
        onSettings = {
            scope.launch { drawerState.show(open = false, animate = false) }
            onOpenSettings()
        },
    ) {
    ListContent(
        viewName = when {
            view == StreamId.Read -> stringResource(R.string.list_recently_read)
            else -> name ?: stringResource(R.string.list_all_unread)
        },
        history = view == StreamId.Read,
        count = count,
        message = message?.resolve(),
        capped = capped,
        // held back until the settings are read, so the rows do not change shape after they show
        rows = rows.takeIf { thumbnails != null },
        read = read,
        nowSec = nowSec,
        refreshing = refreshing,
        listState = listState,
        onRefresh = vm::refresh,
        onOpenPicker = { scope.launch { drawerState.show(open = true, animate = !reducedMotion) } },
        markArmed = arm.armed,
        onMarkAll = {
            if (arm.tap(count > 0)) {
                haptics.confirm()
                vm.markAllRead()
            }
        },
        onOpen = open,
        onFrame = vm::onVisible,
        onShowText = { row -> sheetId = row.id },
        onToggle = { row ->
            val nowRead = row.id !in read.value
            vm.toggleRead(row.id)
            // a new note replaces the one showing at once
            toast[0]?.cancel()
            toast[0] = scope.launch { snackbar.showSnackbar(if (nowRead) markedRead else markedUnread) }
        },
        onSwipeTick = haptics::threshold,
        reducedMotion = reducedMotion,
        snackbar = snackbar,
        thumbnailOf = thumbnailOf,
    )
    }

    // a refresh may drop the row; the open sheet keeps showing it until the user closes it
    // the kept row lives in the view model so it survives rotation too
    val sheetRow = sheetId?.let { id -> rows?.firstOrNull { it.id == id } ?: vm.sheetKept?.takeIf { it.id == id } }
    vm.sheetKept = sheetRow
    // an id with no row anywhere (process death) must not reopen the sheet by itself later
    LaunchedEffect(sheetId, rows) {
        if (sheetId != null && rows != null && sheetRow == null) sheetId = null
    }
    if (sheetRow != null) {
        // the sheet has no half-open step, so only hidden and expanded are allowed
        val sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )
        val body by produceState<SheetBody>(SheetBody.Loading, sheetRow.id) {
            val ready = vm.sheetBody(sheetRow.id, sheetRow.url)
            value = ready
            // the text is up already; an image from the article's page joins it when it is found
            if (ready.imageUrl == null) vm.sheetPageImage(sheetRow.url)?.let { value = ready.copy(imageUrl = it) }
        }
        SummarySheet(
            row = sheetRow,
            body = body,
            nowSec = nowSec,
            linkTarget = linkTarget,
            sheetState = sheetState,
            onOpen = {
                open(sheetRow)
                scope.launch { sheetState.hide() }.invokeOnCompletion { sheetId = null }
            },
            onDismiss = { sheetId = null },
        )
    }
}

/** The address of the image for [row], or null while it is not known or when there is none. */
@Composable
private fun rememberThumbnail(vm: ListViewModel, row: RowModel, source: Thumbnails): String? {
    val image by produceState(vm.knownThumbnail(row, source), row.id, row.url, source) {
        value = vm.thumbnail(row, source)
    }
    return image
}

/**
 * A new snapshot starts at the top; the first one keeps any restored position. An empty list
 * counts as shown, or a view that fills in after opening empty would keep the old position.
 */
@Composable
internal fun TopOnNewSnapshot(ids: List<String>?, listState: LazyListState) {
    var shownIds by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(ids) {
        if (ids == null) return@LaunchedEffect
        if (shownIds != null && shownIds != ids) listState.scrollToItem(0)
        shownIds = ids
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListContent(
    viewName: String,
    /** True for the recently read view: no count, no mark all and no end of list to check from. */
    history: Boolean = false,
    count: Int,
    message: String?,
    /** True when the list was cut at the item limit, so the server holds more than it shows. */
    capped: Boolean = false,
    /** Null until the stored list has been read; nothing is laid out until then. */
    rows: List<RowModel>?,
    read: State<Set<String>>,
    nowSec: Long,
    refreshing: Boolean,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onOpenPicker: () -> Unit,
    onOpen: (RowModel) -> Unit,
    onFrame: (ListFrame) -> Boolean,
    markArmed: Boolean = false,
    onMarkAll: () -> Unit = {},
    onShowText: (RowModel) -> Unit = {},
    onToggle: (RowModel) -> Unit = {},
    onSwipeTick: () -> Unit = {},
    reducedMotion: Boolean = false,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    /** Fixed sideways offsets in px by row id, for previews; only the snapshot tests set it. */
    swipePreview: Map<String, Float> = emptyMap(),
    /** A search that is already open, for previews; only the snapshot tests set it. */
    searchPreview: String? = null,
    /** Gives a row's article image, or null while thumbnails are off and rows show the feed icon. */
    thumbnailOf: (@Composable (RowModel) -> String?)? = null,
) {
    // null while the search is closed; only the recently read view has one, and leaving it closes it
    var query by rememberSaveable(history) { mutableStateOf(searchPreview?.takeIf { history }) }
    BackHandler(enabled = query != null) { query = null }
    val found = remember(rows, query) { query?.let { q -> rows?.let { searchRows(it, q) } } ?: rows }
    // each new search starts at the top of what it found; a restored one keeps its position
    var scrolledFor by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        if (query == null) {
            scrolledFor = null
        } else if (query != scrolledFor) {
            listState.scrollToItem(0)
            scrolledFor = query
        }
    }
    val frameSink by rememberUpdatedState(onFrame)
    val shownRows by rememberUpdatedState(found)
    LaunchedEffect(listState) {
        // every layout change, then every frame while a row on screen still needs dwell time
        snapshotFlow { listState.layoutInfo }.collectLatest {
            do {
                val more = withFrameMillis { t -> frameSink(listState.layoutInfo.toFrame(t, shownRows)) }
            } while (more)
        }
    }
    val lock = remember { SwipeLock() }
    val showTextLabel = stringResource(R.string.row_show_text)
    val markReadLabel = stringResource(R.string.row_mark_read)
    val markUnreadLabel = stringResource(R.string.row_mark_unread)

    Box(Modifier.fillMaxSize().background(WickColors.Night)) {
        Column(Modifier.fillMaxSize()) {
            Header(
                viewName,
                if (history) null else count,
                animate = !reducedMotion,
                markArmed,
                onMarkAll,
                onOpenPicker,
                onSearch = if (history && query == null) ({ query = "" }) else null,
            )
            query?.let { q -> SearchField(q, onQuery = { query = it }, onClose = { query = null }) }
            if (message != null) {
                Text(
                    message,
                    style = WickText.Note,
                    color = WickColors.Meta,
                    modifier = Modifier.padding(start = 22.dp, end = 22.dp, bottom = 8.dp),
                )
            }
            val pull = rememberPullToRefreshState()
            val gap by remember(rows, count, capped) {
                derivedStateOf {
                    if (rows == null || history) 0 else newItems(count, rows.count { it.id !in read.value }, capped)
                }
            }
            val gapNow by rememberUpdatedState(gap)
            val countNow by rememberUpdatedState(count)
            // a refresh that did not close the gap hides the pill until the count moves
            var suppressedAt by remember { mutableStateOf<Int?>(null) }
            var settling by remember { mutableStateOf(false) }
            var gapBefore by remember { mutableIntStateOf(0) }
            LaunchedEffect(refreshing) {
                if (refreshing) {
                    gapBefore = gapNow
                    settling = true
                } else if (settling) {
                    delay(SETTLE_MS)
                    if (refreshGainedNothing(gapBefore, gapNow)) suppressedAt = countNow
                    settling = false
                }
            }
            LaunchedEffect(count) { if (suppressedAt != count) suppressedAt = null }
            val newCount = if (suppressedAt == count) 0 else gap
            // the pill shows once the gap has held for a moment while the list is still, and goes at once
            val scrolling = listState.isScrollInProgress
            val busy = refreshing || settling
            var pillShown by remember { mutableStateOf(false) }
            LaunchedEffect(newCount > 0, scrolling, busy) {
                if (newCount <= 0) {
                    pillShown = false
                } else if (!pillShown && !scrolling && !busy) {
                    delay(PILL_DELAY_MS)
                    pillShown = true
                }
            }
            // the pill keeps its place while a refresh runs, so the list does not move until the new snapshot is in
            val pillCount = remember { intArrayOf(0) }
            if (newCount > 0) pillCount[0] = newCount
            AnimatedVisibility(
                visible = pillShown,
                enter = if (reducedMotion) EnterTransition.None else fadeIn(tween(120)) + expandVertically(tween(160)),
                exit = if (reducedMotion) ExitTransition.None else fadeOut(tween(120)) + shrinkVertically(tween(160)),
            ) {
                NewItemsPill(pillCount[0], enabled = !busy, onClick = onRefresh)
            }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = onRefresh,
                state = pull,
                modifier = Modifier.fillMaxSize(),
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pull,
                        isRefreshing = refreshing,
                        containerColor = WickColors.Raised,
                        color = WickColors.Amber,
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                },
            ) {
                // laying out an empty list before the rows arrive would reset a restored scroll position
                if (found != null) BoxWithConstraints(Modifier.fillMaxSize()) {
                    val footerHeight = maxHeight
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("list")) {
                        itemsIndexed(found, key = { _, row -> row.id }, contentType = { _, _ -> "item" }) { index, row ->
                            val isRead by remember(row.id) { derivedStateOf { row.id in read.value } }
                            SwipeRow(
                                id = row.id,
                                lock = lock,
                                reducedMotion = reducedMotion,
                                onThreshold = onSwipeTick,
                                onSwipe = { outcome ->
                                    when (outcome) {
                                        SwipeOutcome.OpenSheet -> onShowText(row)
                                        SwipeOutcome.ToggleRead -> onToggle(row)
                                        SwipeOutcome.None -> Unit
                                    }
                                },
                                startOffsetPx = swipePreview[row.id] ?: 0f,
                            ) { moved ->
                                ItemRow(
                                    row = row,
                                    read = isRead,
                                    nowSec = nowSec,
                                    divider = index > 0,
                                    onClick = { onOpen(row) },
                                    thumbnail = thumbnailOf != null,
                                    image = thumbnailOf?.invoke(row),
                                    modifier = moved.testTag("row").semantics {
                                        customActions = listOf(
                                            CustomAccessibilityAction(showTextLabel) { onShowText(row); true },
                                            CustomAccessibilityAction(if (isRead) markUnreadLabel else markReadLabel) {
                                                onToggle(row)
                                                true
                                            },
                                        )
                                    },
                                )
                            }
                        }
                        if (history) {
                            if (found.isEmpty()) {
                                item(key = FOOTER_KEY, contentType = "history_empty") {
                                    Text(
                                        stringResource(if (rows.isNullOrEmpty()) R.string.list_recent_empty else R.string.list_search_empty),
                                        style = WickText.Note,
                                        color = WickColors.Meta,
                                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                                    )
                                }
                            }
                        } else {
                            item(key = FOOTER_KEY, contentType = "caught_up") {
                                CaughtUp(onRefresh = onRefresh, refreshing = refreshing, modifier = Modifier.height(footerHeight))
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
        ) { data ->
            Text(
                data.visuals.message,
                style = ToastStyle,
                color = WickColors.Paper,
                modifier = Modifier
                    .background(WickColors.Raised, ToastShape)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/** Says that the header counts items the list does not show; a tap refreshes. Unseen and inert while that runs. */
@Composable
private fun NewItemsPill(count: Int, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0f)
            // unseen is not enough, a screen reader would still find it
            .then(if (enabled) Modifier else Modifier.semantics { hideFromAccessibility() }),
        contentAlignment = Alignment.Center,
    ) {
        // the pill is smaller than a finger, so the tap target around it is 48dp
        Box(
            Modifier
                .heightIn(min = TapTarget)
                .widthIn(min = TapTarget)
                .semantics { role = Role.Button }
                .clickable(enabled = enabled, onClick = onClick)
                .testTag("new_items"),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                pluralStringResource(R.plurals.list_new_items, count, count),
                style = PillStyle,
                color = WickColors.Amber,
                maxLines = 1,
                modifier = Modifier
                    .background(WickColors.Raised, PillShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun Header(
    name: String,
    /** Null for a view that counts nothing. */
    count: Int?,
    animate: Boolean,
    markArmed: Boolean,
    onMarkAll: () -> Unit,
    onClick: () -> Unit,
    /** Opens the search; null hides the control. */
    onSearch: (() -> Unit)? = null,
) {
    val chooseView = stringResource(R.string.list_choose_view)
    var tick by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(count) }
    LaunchedEffect(count) {
        if (count != shown) {
            shown = count
            // no flash when the system has animations off
            if (!animate) return@LaunchedEffect
            tick = true
            delay(350)
            tick = false
        }
    }
    val target = if (tick) WickColors.Amber else WickColors.Meta
    val animated by animateColorAsState(target, tween(300), label = "count")
    val countColor = if (animate) animated else target
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("header")
            .clickable(interactionSource = null, indication = null, onClickLabel = chooseView, role = Role.Button, onClick = onClick)
            .statusBarsPadding()
            .padding(start = 22.dp, end = 22.dp, top = 20.dp, bottom = 6.dp)
            // the mark all tap target sets the height, so it does not change when that control hides
            .heightIn(min = TapTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f)) {
            Image(
                painter = painterResource(R.drawable.ic_flame),
                contentDescription = null,
                // the flame stands 10% above the bottom of its box, so that edge goes on the title's baseline
                modifier = Modifier.size(FlameSize).alignBy { (it.measuredHeight * 0.9f).roundToInt() },
            )
            Spacer(Modifier.width(6.dp))
            Text(
                name,
                style = WickText.Header.copy(letterSpacing = (-0.4).sp),
                color = WickColors.Paper,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.alignByBaseline().weight(1f, fill = false).semantics { heading() },
            )
            if (count != null) {
                Spacer(Modifier.width(10.dp))
                Text(count.toString(), style = CountStyle, color = countColor, modifier = Modifier.alignByBaseline())
            }
        }
        if (count != null && count > 0) {
            Spacer(Modifier.width(4.dp))
            MarkAll(count, markArmed, animate, onMarkAll)
        }
        if (onSearch != null) {
            Spacer(Modifier.width(4.dp))
            HeaderIcon(R.drawable.ic_search, stringResource(R.string.list_search), onSearch, "search")
        }
    }
}

/** The search line under the header; it takes the keyboard as it opens. */
@Composable
private fun SearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    val hint = stringResource(R.string.list_search_hint)
    // the field holds the text and reports every change upwards, where the screen keeps the query
    val state = rememberTextFieldState(query)
    val sink by rememberUpdatedState(onQuery)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { sink(it) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, bottom = 8.dp)
            .background(WickColors.Raised, SearchShape)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            state = state,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = SearchStyle.copy(color = WickColors.Paper),
            cursorBrush = SolidColor(WickColors.Amber),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            onKeyboardAction = { keyboard?.hide() },
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus)
                .semantics { contentDescription = hint }
                .testTag("search_field"),
            decorator = TextFieldDecorator { field ->
                Box {
                    if (state.text.isEmpty()) Text(hint, style = SearchStyle, color = WickColors.Meta, maxLines = 1)
                    field()
                }
            },
        )
        HeaderIcon(R.drawable.ic_close, stringResource(R.string.list_search_close), onClose, "search_close")
    }
}

/** The check icon that turns into "Tap again to mark N read" once armed. */
@Composable
private fun MarkAll(count: Int, armed: Boolean, animate: Boolean, onClick: () -> Unit) {
    val fillTarget = if (armed) WickColors.Amber else Color.Transparent
    val inkTarget = if (armed) WickColors.Night else WickColors.Amber
    val fill by animateColorAsState(fillTarget, tween(200), label = "fill")
    val ink by animateColorAsState(inkTarget, tween(200), label = "ink")
    val label = if (armed) stringResource(R.string.picker_mark_all_armed, count) else stringResource(R.string.picker_mark_all)
    // the pill is smaller than a finger, so the tap target around it is 48dp
    Box(
        Modifier
            .heightIn(min = TapTarget)
            .widthIn(min = TapTarget)
            .semantics { role = Role.Button; contentDescription = label }
            .clickable(onClick = onClick)
            .testTag("mark_all"),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier
                .height(MarkAllHeight)
                .clip(MarkAllShape)
                .background(if (animate) fill else fillTarget)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_done_all),
                contentDescription = null,
                tint = if (animate) ink else inkTarget,
                modifier = Modifier.size(20.dp),
            )
            if (armed) {
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.list_mark_all_armed, count),
                    style = ArmedStyle,
                    color = if (animate) ink else inkTarget,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun LazyListLayoutInfo.toFrame(nowMs: Long, shown: List<RowModel>?): ListFrame {
    val items = ArrayList<FrameItem>(visibleItemsInfo.size)
    for (info in visibleItemsInfo) {
        val id = info.key as? String ?: continue
        items += FrameItem(id, info.index, info.offset, info.size)
    }
    return ListFrame(nowMs, viewportStartOffset, viewportEndOffset, items, shown)
}
