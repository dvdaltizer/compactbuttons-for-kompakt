package app.kompaktkeys

// Copied from CompactCast (Clearcast/android/app/src/main/java/app/clearcast/android/ui/Paging.kt, 1.0.41 and later:
// whole rows only, no line under a page's last row): keep the two in step.

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.foundation.lazy.LazyItemScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/*
 * Lists that move a whole screen at a time, as E Ink wants: a swipe (or the
 * ▲ ▼ arrows) turns one page, with no smooth scrolling in between. Pages are
 * measured in pixels, not rows: the row cut off at the bottom is not drawn (nor
 * can it be touched), and it becomes the top of the next page, so a page never
 * ends mid-row or mid-line and nothing is skipped, however tall the rows are.
 * Whole rows only (the author, Nov 24): a sliver of a row at the top or bottom made
 * him "second guess ... whether i already saw that item, or i skipped something".
 * Until then a 24 dp sliver of the row before stayed at the top and the next row
 * peeked in at the bottom, as in Mudita's Phone app. A heading ([PageHeading])
 * never ends a page: it goes to the next one with the row under it.
 * Even the last page starts on a whole row: just enough blank space is added
 * after the final row for that. The scroll bar's thumb is the screen's share of the whole list, so it keeps
 * one size as you go.
 *
 * A list draws once when it opens. E Ink shows every extra draw, and a second one sent while the panel is still
 * changing waits in line behind it. So the bar's room is decided before the first layout ([barSeen]), and the bar
 * itself is drawn from the list's state in the draw that follows the layout, never through composition.
 */

/**
 * Whether each list (by its place on screen) had a scroll bar when last seen. A list only knows if it overflows once
 * it's laid out, and adding the bar then narrowed every row: a second layout, and text rewrapping on screen. Going by
 * last time gets it right; the first time a list is seen, its row count is the guess, and it's put right if wrong.
 */
private val barSeen = HashMap<Int, Boolean>()

/**
 * Lets a row inside a [PagedColumn] add page breaks of its own: each line of
 * a long text box, so a page never starts on half a line.
 */
class PageBreaks {
    internal var column: androidx.compose.ui.layout.LayoutCoordinates? = null
    internal val extra = androidx.compose.runtime.mutableStateMapOf<Any, List<Pair<Int, Int>>>()

    fun forget(key: Any) { extra.remove(key) }

    /** [lines] are each line's top and height in [coords]. */
    fun report(key: Any, coords: androidx.compose.ui.layout.LayoutCoordinates, lines: List<Pair<Float, Float>>) {
        val c = column ?: return
        if (!c.isAttached || !coords.isAttached) return
        extra[key] = lines.map { (t, h) -> c.localPositionOf(coords, Offset(0f, t)).y.toInt() to h.toInt() }
    }
}

val LocalPageBreaks = androidx.compose.runtime.staticCompositionLocalOf<PageBreaks?> { null }

/**
 * Top of the row or line that crosses the bottom of the page, or null when
 * every unit on the page fits. A unit taller than the page (it starts at the
 * scroll position) is left to the 90% step in [PagedColumn]; it is not a cut.
 */
internal fun pageCutTop(scroll: Int, view: Int, units: Iterable<Pair<Int, Int>>): Int? {
    if (view <= 0) return null
    val bottom = scroll + view
    return units
        .filter { (t, h) -> h > 0 && t > scroll + 1 && t < bottom && t + h > bottom + 1 }
        .minOfOrNull { it.first }
}

/** Rows for a [PagedColumn], written like a lazy list's (item { } and items(list) { }). */
class PagedScope {
    internal data class Row(val key: Any, val heading: Boolean, val content: @Composable () -> Unit)
    internal val rows = mutableListOf<Row>()
    /** [heading]: a title for the rows under it, which never ends a page by itself. */
    fun item(key: Any? = null, heading: Boolean = false, content: @Composable () -> Unit) { rows += Row(key ?: "position:${rows.size}", heading, content) }
    fun <T> items(list: List<T>, key: ((T) -> Any)? = null, content: @Composable (T) -> Unit) {
        for (x in list) item(key?.invoke(x)) { content(x) }
    }
}

/** Pixels of room over what a last page needs: converted to dp and back it can come out one short, and the row before would show by a pixel. */
private const val ROOM_SLACK = 2

/** A lazy list's item with this contentType is a heading: it never ends a page by itself. */
const val PageHeading = "heading"

/** Capture identities before layout so reordering invalidates page history even at the same count. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class PageItems : LazyListScope {
    val keys = mutableListOf<Any>()
    val emit = mutableListOf<LazyListScope.() -> Unit>()
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val identity = key ?: "position:${keys.size}"
        keys += identity
        emit += { item(identity, contentType, content) }
    }
    override fun items(count: Int, key: ((Int) -> Any)?, contentType: (Int) -> Any?, itemContent: @Composable LazyItemScope.(Int) -> Unit) {
        val base = keys.size
        val identities = List(count) { key?.invoke(it) ?: "position:${base + it}" }
        keys.addAll(identities)
        emit += { items(count, { identities[it] }, contentType, itemContent) }
    }
    override fun stickyHeader(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        val identity = key ?: "position:${keys.size}"
        keys += identity
        emit += { stickyHeader(identity, contentType, content) }
    }
}

/**
 * A list for screens of a known length (Settings, show and episode pages): all
 * rows are laid out, so the scroll bar is exact.
 * [scrollBar] false leaves the bar off for running text read or written as one piece (the instructions box): it
 * gets the full width, and swipes and a screen reader still turn its pages.
 * [expectBar] leaves room for the bar on the first draw of a page that's nearly always long, and [settled] false says
 * rows are still to come, so the page isn't judged too short for a bar yet.
 */
@Composable
fun PagedColumn(modifier: Modifier = Modifier, scrollBar: Boolean = true, expectBar: Boolean = false, settled: Boolean = true, content: PagedScope.() -> Unit) {
    val breaks = remember { PageBreaks() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val pageJob = remember { arrayOfNulls<Job>(1) }
    fun turn(block: suspend () -> Unit) {
        if (pageJob[0]?.isActive == true) return
        pageJob[0] = scope.launch { withTimeoutOrNull(1_500) { block() } }
    }
    val rows = PagedScope().apply(content).rows
    val layoutKey = Triple(rows.map { it.key }, LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale)
    // Each row's top and height, to page by. Plain, not state: filling it in mustn't compose the page again, and
    // [placed] tells the bar's drawing when it changes.
    val tops = remember { HashMap<Any, Pair<Int, Int>>() }
    var placed by remember { mutableIntStateOf(0) }
    DisposableEffect(layoutKey) { onDispose { pageJob[0]?.cancel() } }
    // Blank space after the last row, so the last page can start on a whole row too.
    var extra by remember(layoutKey) { mutableIntStateOf(0) }
    // Where each page turn started, so going back lands exactly on the page you came from.
    val history = remember(layoutKey) { ArrayDeque<Int>() }
    var landed by remember(layoutKey) { mutableIntStateOf(-1) }
    val headings = rows.filter { it.heading }.mapTo(HashSet()) { it.key }
    /** Where the next page starts (top and height; height 0 for a step down a row taller than the screen), or null on the last page. */
    fun nextStart(): Pair<Int, Int>? {
        val view = scroll.viewportSize
        val bottom = scroll.value + view
        // Rows, and the lines of any long text box in them.
        val all = tops.values + breaks.extra.values.flatten()
        // The row (or line) cut off at the bottom, nearest the top of the screen... or none: the last page.
        var next = all.filter { (t, h) -> t + h > bottom + 1 && t > scroll.value }.minByOrNull { it.first }
            ?: return if (all.any { (t, h) -> t + h > bottom + 1 }) (minOf(scroll.maxValue, scroll.value + view * 9 / 10) to 0) else null // taller than the screen
        // A heading goes with the row under it.
        while (true) {
            next = tops.entries.firstOrNull { (k, at) -> k in headings && at.first > scroll.value && at.first < next.first && kotlin.math.abs(at.first + at.second - next.first) <= 1 }?.value ?: break
        }
        return next
    }
    /** Where this page stops showing its rows, down from its top: the top of the row that starts the next page. Null when everything on screen is whole. */
    fun hiddenFrom(): Int? {
        val next = nextStart() ?: return null
        return if (next.second == 0) null else (next.first - scroll.value).takeIf { it < scroll.viewportSize }
    }
    fun forward() = turn {
        if (scroll.value != landed) history.clear()
        val from = scroll.value
        val to = (nextStart() ?: return@turn).first
        if (to > scroll.maxValue) {
            extra += to - scroll.maxValue + ROOM_SLACK
            withTimeoutOrNull(1_000) { snapshotFlow { scroll.maxValue }.first { it >= to - 2 } }
        }
        scroll.scrollTo(to)
        // Only a page turn that moved goes in the history (else the next swipe back would do nothing).
        if (scroll.value != from) history.addLast(from)
        landed = scroll.value
    }
    fun back() = turn {
        val view = scroll.viewportSize
        if (scroll.value == landed && history.isNotEmpty()) {
            scroll.scrollTo(history.removeLast())
            landed = scroll.value
            return@turn
        }
        history.clear()
        val target = scroll.value - view
        if (target <= 0) { scroll.scrollTo(0); return@turn }
        // Line the page up with the top of the row that would be cut off there, unless that row is taller than
        // half the screen (a long text box): then just go back a page, as forward does.
        val row = (tops.values + breaks.extra.values.flatten()).filter { (t, h) -> t < target && target < t + h && h <= view / 2 }.maxByOrNull { it.first }
        scroll.scrollTo(row?.first ?: maxOf(0, scroll.value - view * 9 / 10))
        landed = scroll.value
    }
    val barKey = androidx.compose.runtime.currentCompositeKeyHash
    var hasBar by remember { mutableStateOf(barSeen[barKey] ?: (expectBar || rows.size >= 8)) }
    // Read only through derivedStateOf, in the bar's drawing: nothing here composes the page again.
    val place = remember(layoutKey, settled) { derivedStateOf {
        placed
        val view = scroll.viewportSize
        if (!settled) return@derivedStateOf null
        val units = tops.values.toList() + breaks.extra.values.flatten()
        if (view <= 0 || scroll.maxValue <= 0 || tops.isEmpty()) return@derivedStateOf null
        val starts = pageStarts(units, view, headings = tops.filterKeys { it in headings }.values.mapTo(HashSet()) { it.first })
        if (starts.size <= 1) return@derivedStateOf null
        val (start, span) = pagePlace(starts, scroll.value)
        val more = units.any { (t, h) -> t + h > scroll.value + view + 1 }
        BarPlace(start, span, scroll.value > 0, more || (extra == 0 && scroll.value < scroll.maxValue))
    } }
    if (scrollBar) androidx.compose.runtime.LaunchedEffect(barKey, place) {
        if (!settled) return@LaunchedEffect
        snapshotFlow { if (scroll.viewportSize <= 0) null else place.value != null }.filterNotNull()
            .collect { barSeen[barKey] = it; hasBar = it }
    }
    Row(modifier) {
        Box(Modifier.weight(1f).fillMaxHeight().pageSwipes({ forward() }, { back() })) {
            // The row cut off at the bottom isn't drawn: the next page starts with it whole. Read as it draws, so
            // nothing here composes the page again.
            Column(Modifier.fillMaxSize()
                .then(if (scrollBar) Modifier else Modifier.pageActions({ back() }, { forward() }))
                .drawWithContent {
                    placed
                    val to = hiddenFrom()
                    if (to == null) drawContent() else { val canvas = this; clipRect(bottom = to.toFloat()) { canvas.drawContent() } }
                    // No line under the page's last row ([lastRowLine]).
                    val end = scroll.value + (to ?: scroll.viewportSize)
                    tops.values.filter { (t, h) -> h > 0 && t + h <= end + 1 }.maxOfOrNull { (t, h) -> t + h }
                        ?.let { lastRowLine(it - scroll.value) }
                }
                .verticalScroll(scroll, enabled = false)
                .onPlaced { breaks.column = it }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalPageBreaks provides breaks) {
                rows.forEach { row -> key(row.key) {
                    DisposableEffect(tops, row.key) { onDispose { tops.remove(row.key) } }
                    // A column, as a lazy list's item is: a row may hold a title, a note and a button, stacked.
                    Column(Modifier.fillMaxWidth().onPlaced {
                        val at = it.positionInParent().y.toInt() to it.size.height
                        if (tops.put(row.key, at) != at) placed++
                    }) { row.content() }
                }
                }
                }
                if (extra > 0) Spacer(Modifier.height(with(LocalDensity.current) { extra.toDp() }))
                // Rows that went away (a section hidden) don't count any more.
                tops.keys.retainAll(rows.map { it.key }.toSet())
            }
            HiddenRowGuard { placed; hiddenFrom() }
        }
        if (scrollBar && hasBar) Bar({ place.value }, { back() }, { forward() })
    }
}

/**
 * A lazy list (feeds, a show's episodes, transcripts) paged the same way. [scrollBar] false leaves the bar off
 * for running text (the transcript), as [PagedColumn]'s does.
 * Rows not seen yet are taken to be the average height of those seen, so the
 * thumb settles after the first page and stays put.
 */
@Composable
fun PagedLazyColumn(modifier: Modifier = Modifier, state: LazyListState = rememberLazyListState(), onUserPage: () -> Unit = {}, edgePadding: androidx.compose.ui.unit.Dp = 0.dp,
                    home: Int? = null, hideCutRow: Boolean = true, lineBottoms: Map<Int, IntArray>? = null, scrollBar: Boolean = true,
                    content: LazyListScope.() -> Unit) {
    val pageItems = PageItems().apply(content)
    val layoutKey = Triple(pageItems.keys.toList(), LocalConfiguration.current.screenWidthDp, LocalDensity.current.fontScale)
    val scope = rememberCoroutineScope()
    val pageJob = remember { arrayOfNulls<Job>(1) }
    fun turn(block: suspend () -> Unit) {
        if (pageJob[0]?.isActive == true) return
        pageJob[0] = scope.launch { withTimeoutOrNull(1_500) { block() } }
    }
    val sizes = remember(layoutKey) { mutableMapOf<Int, Int>() }
    DisposableEffect(layoutKey) { onDispose { pageJob[0]?.cancel() } }
    // Blank space after the last row, so the last page can start on a whole row too. It outlives a change to the rows:
    // without it, an episode deleted or finishing its edit on a late page pulled the whole list back.
    var extra by remember { mutableIntStateOf(0) }
    suspend fun room(px: Int) {
        if (px <= extra) return
        extra = px
        // px → dp → px can come back a pixel short; allow for it so this never waits forever.
        withTimeoutOrNull(1_000) { snapshotFlow { state.layoutInfo.afterContentPadding }.first { it >= px - 2 } }
    }
    suspend fun forwardPage() {
        val info = state.layoutInfo
        for (row in info.visibleItemsInfo) sizes[row.index] = row.size
        val view = info.viewportEndOffset - info.viewportStartOffset
        // The page ends where you can see it end. (CompactCast also takes off its feedback bar; Buttons has none.)
        val end = info.viewportEndOffset
        val total = info.totalItemsCount
        val last = info.visibleItemsInfo.lastOrNull() ?: return
        val tall = info.visibleItemsInfo.firstOrNull { it.offset + it.size > end + 1 }
        if (tall != null && tall.index == state.firstVisibleItemIndex) return state.scrollBy(view * 0.9f).let {} // taller than the screen
        // The row cut off at the bottom (or the heading over it), or else the first one below the screen.
        val target = cutRow(info, end)?.index ?: (last.index + 1)
        if (target >= total) return // the last page
        val avg = sizes.values.average().toFloat().takeIf { !it.isNaN() } ?: last.size.toFloat()
        val rest = (target until total).sumOf { (sizes[it]?.toFloat() ?: avg).toDouble() }.toInt()
        // Near the end, a whole page of room first, whatever the rows still to be measured come to: the row then lands
        // at the top in one go. Room worked out from a guess at their heights came up short when they were shorter
        // than the rows seen so far, and the list stopped with the end of the row before showing at the top (its
        // dotted line), for one draw, before landing again (the author saw it on My Feed's last page, 1.0.40).
        if (rest < view * 2) room(view)
        state.scrollToItem(target, info.beforeContentPadding)
        if (state.firstVisibleItemIndex != target || state.firstVisibleItemScrollOffset != info.beforeContentPadding) {
            room(extra + view)
            state.scrollToItem(target, info.beforeContentPadding)
        }
        // Then only the room this page needs, which changes nothing on screen: what's left under the last row, and a
        // couple of pixels over (px → dp → px can come back one short, which would let the row before show by a pixel).
        val l = state.layoutInfo
        val lastRow = l.visibleItemsInfo.lastOrNull()
        extra = if (lastRow != null && lastRow.index == total - 1) maxOf(0, l.viewportEndOffset - (lastRow.offset + lastRow.size)) + ROOM_SLACK else 0
    }
    suspend fun backPage() {
        val info = state.layoutInfo
        val view = info.viewportEndOffset - info.viewportStartOffset
        state.scrollBy(-view.toFloat())
        // Line up with the top of the row cut off there (not for a row taller than half the screen).
        val top = state.layoutInfo.visibleItemsInfo.firstOrNull()
        if (state.firstVisibleItemScrollOffset > 0 && state.canScrollBackward && top != null && top.size <= view / 2)
            state.scrollToItem(state.firstVisibleItemIndex, info.beforeContentPadding)
    }
    // Where each page turn started, so going back lands exactly on the page you came from.
    val history = remember(layoutKey) { ArrayDeque<Pair<Int, Int>>() }
    var landed by remember(layoutKey) { androidx.compose.runtime.mutableStateOf(-1 to -1) }
    fun here() = state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset
    fun forward() = turn {
        onUserPage()
        if (here() != landed) history.clear()
        val from = here()
        forwardPage()
        if (here() != from) { history.addLast(from); landed = here() }
    }
    fun back() = turn {
        onUserPage()
        if (here() == landed && history.isNotEmpty()) {
            val (i, off) = history.removeLast()
            state.scrollToItem(i, off)
            landed = here()
            return@turn
        }
        history.clear()
        backPage()
        landed = here()
    }
    // Opened near the end (a chapter list showing a late chapter), the list stops at its bottom edge and slices
    // the top row: add the end room then too, so the first page starts on a whole row.
    suspend fun wholeTopRow() {
        val first = state.layoutInfo.visibleItemsInfo.firstOrNull() ?: return
        val hidden = state.firstVisibleItemScrollOffset
        if (edgePadding == 0.dp && hidden > 0 && !state.canScrollForward && first.index + 1 < state.layoutInfo.totalItemsCount) {
            room(extra + first.size - hidden + ROOM_SLACK)
            state.scrollToItem(first.index + 1)
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        snapshotFlow { state.layoutInfo.visibleItemsInfo.size }.first { it > 0 }
        wholeTopRow()
    }
    // Left untouched for 5 s away from [home] (the chapter you're on), the list comes back to it in one jump,
    // with it second from the top as when the list opens. Any touch on the list starts the wait again. Touches are
    // counted in a flow, not in state: a swipe is a stream of them, and each one recomposed the whole list.
    val touches = remember { MutableStateFlow(0) }
    androidx.compose.runtime.LaunchedEffect(home, layoutKey) {
        val h = home ?: return@LaunchedEffect
        touches.collectLatest {
            kotlinx.coroutines.delay(5_000)
            val info = state.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.index == h }
            if (row != null && row.offset >= info.viewportStartOffset - 1 && row.offset + row.size <= info.viewportEndOffset + 1) return@collectLatest
            pageJob[0]?.cancel()
            turn {
                state.scrollToItem(maxOf(0, h - 1))
                wholeTopRow()
                history.clear()
                landed = here()
            }
        }
    }
    val barKey = androidx.compose.runtime.currentCompositeKeyHash
    var hasBar by remember { mutableStateOf(barSeen[barKey] ?: (pageItems.keys.size >= 6)) }
    // Which rows are headings, noted as they're seen (the bar counts pages over rows it hasn't seen yet).
    val headingRows = remember(layoutKey) { HashSet<Int>() }
    // Keyed like [sizes], so it always fills in the map the page turns read. layoutInfo is new after every layout, so
    // it's read through derivedStateOf, and only in the bar's drawing: read in composition, every layout recomposed
    // the list, which handed LazyColumn its rows anew and laid it out again: a frame every vsync, with nothing on
    // screen changing (about 45 a second on the Kompakt, idle on Home).
    val place = remember(state, layoutKey) { derivedStateOf { barPlace(state, sizes, headingRows) } }
    if (scrollBar) androidx.compose.runtime.LaunchedEffect(barKey) {
        snapshotFlow { if (state.layoutInfo.totalItemsCount == 0) null else state.canScrollForward || state.canScrollBackward }.filterNotNull()
            .collect { barSeen[barKey] = it; hasBar = it }
    }
    // A row gone from a list with a bar: blank room takes up the slack at the end, here rather than in an effect, so it's
    // there for this layout. Nothing above the row moves, and the bar stays so the rows keep their width.
    val total = pageItems.keys.size
    val lastTotal = remember { intArrayOf(0) }
    val pageHeight = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.roundToPx() }
    if (total < lastTotal[0] && hasBar) extra = maxOf(extra, pageHeight)
    lastTotal[0] = total
    // The page's last row gone, leaving nothing on it: back a page, rather than a blank one.
    androidx.compose.runtime.LaunchedEffect(total) {
        androidx.compose.runtime.withFrameNanos { }
        val info = state.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return@LaunchedEffect
        if (state.canScrollBackward && last.offset + last.size <= info.viewportStartOffset + 1) back()
    }
    Row(modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touches.value++ }
        }
    }) {
        // The swipes are on the box, so one that starts over a hidden row's place still turns the page.
        Box(Modifier.weight(1f).fillMaxHeight().pageSwipes({ forward() }, { back() })) {
            val listMod = Modifier.fillMaxSize()
                .then(if (scrollBar) Modifier else Modifier.pageActions({ back() }, { forward() }))
                .then(if (hideCutRow) Modifier.clipCutRow(state, lineBottoms) else Modifier)
            LazyColumn(listMod, state = state, userScrollEnabled = false,
                contentPadding = PaddingValues(top = edgePadding, bottom = edgePadding + with(LocalDensity.current) { extra.toDp() }), content = { pageItems.emit.forEach { it() } })
            if (hideCutRow) HiddenRowGuard { hiddenFrom(state.layoutInfo, lineBottoms) }
        }
        if (scrollBar && hasBar) Bar({ place.value }, { back() }, { forward() })
    }
}

/** Where a [PagedLazyColumn]'s thumb starts and its span, and whether there's a page back or more ahead. */
private data class BarPlace(val start: Float, val span: Float, val canBack: Boolean, val more: Boolean)

/**
 * The scroll bar of a lazy list, or null when it fits on one page. Notes the height of each row on screen in
 * [sizes] on the way.
 */
private fun barPlace(state: LazyListState, sizes: MutableMap<Int, Int>, headingRows: MutableSet<Int>): BarPlace? {
    val info = state.layoutInfo
    for (it in info.visibleItemsInfo) { sizes[it.index] = it.size; if (it.contentType == PageHeading) headingRows += it.index }
    val total = info.totalItemsCount
    if (total <= 0 || !(state.canScrollForward || state.canScrollBackward)) return null
    sizes.keys.retainAll { it < total }
    // No rows measured: a row of 1 (average() of nothing is NaN, which coerceAtLeast lets through; review 8.13).
    val avg = sizes.values.average().toFloat().takeIf { !it.isNaN() }?.coerceAtLeast(1f) ?: 1f
    fun height(i: Int) = (sizes[i]?.toFloat() ?: avg).toInt()
    // Rows not seen yet count as the average row, so the pages (and the thumb) settle after the first page.
    var top = 0
    val units = List(total) { i -> val h = height(i); (top to h).also { top += h } }
    val above = (0 until state.firstVisibleItemIndex).sumOf { height(it) } + state.firstVisibleItemScrollOffset
    // More to come only while a row is cut off at the bottom or below it (not just blank room).
    val more = info.visibleItemsInfo.any { it.offset + it.size > info.viewportEndOffset + 1 } || (info.visibleItemsInfo.lastOrNull()?.index ?: 0) < total - 1
    val headings = headingRows.mapNotNullTo(HashSet()) { units.getOrNull(it)?.first }
    val (start, span) = pagePlace(pageStarts(units, info.viewportEndOffset - info.viewportStartOffset, headings = headings), above)
    return BarPlace(start, span, state.canScrollBackward, more)
}

/**
 * Where each page starts when you swipe down from the top: at the row (or line) the page before cuts off,
 * or 9/10 of a page on past a row taller than the screen, as a page turn does. [units] are (top, height).
 */
internal fun pageStarts(units: List<Pair<Int, Int>>, view: Int, headings: Set<Int> = emptySet()): IntArray {
    if (view <= 0 || units.isEmpty()) return intArrayOf(0)
    val sorted = units.sortedBy { it.first }
    val end = sorted.maxOf { it.first + it.second }
    val starts = ArrayList<Int>().apply { add(0) }
    var at = 0
    var i = 0
    while (starts.size < 5_000) {
        val bottom = at + view
        while (i < sorted.size && sorted[i].first <= at) i++
        var j = i
        while (j < sorted.size && sorted[j].first + sorted[j].second <= bottom + 1) j++
        val next = when {
            j < sorted.size -> {
                // A heading (by its top) goes to the next page with the row under it.
                var k = j
                while (k > 0 && sorted[k - 1].first in headings && sorted[k - 1].first > at &&
                    kotlin.math.abs(sorted[k - 1].first + sorted[k - 1].second - sorted[k].first) <= 1) k--
                sorted[k].first
            }
            sorted.any { (t, h) -> t <= at && t + h > bottom + 1 } -> minOf(at + view * 9 / 10, end - view)
            else -> break
        }
        if (next <= at) break
        starts += next
        at = next
    }
    return starts.toIntArray()
}

/**
 * The thumb as Mudita draws it: one page's share of the bar (two pages, half; ten pages, a tenth), the same
 * size the whole way down, moving one thumb-length per page and touching the bottom on the last page.
 * Returns where it starts (0 to 1 − span) and its span.
 */
internal fun pagePlace(starts: IntArray, at: Int): Pair<Float, Float> {
    val n = starts.size
    if (n <= 1) return 0f to 1f
    val i = starts.indexOfLast { it <= at + 1 }.coerceAtLeast(0)
    // Between two page starts (going back lines up on a row, not always a page start): part of the way.
    val part = if (i < n - 1) ((at - starts[i]).toFloat() / (starts[i + 1] - starts[i])).coerceIn(0f, 1f) else 0f
    val span = 1f / n
    return ((i + part) * span).coerceIn(0f, 1f - span) to span
}

/**
 * The row that crosses the bottom of the page is not drawn, so a list never ends mid-line. A row that reports
 * its lines ([lineBottoms]: how far each line's bottom is above the row's bottom) keeps the lines that fit, so a long passage
 * fills the page to its last whole line instead of leaving a gap.
 * [LazyListItemInfo.offset] is in the same coordinates as [LazyListLayoutInfo.viewportStartOffset].
 */
/**
 * The first row a page doesn't show: the one cut off at the bottom ([end]), or the heading over it, which goes to the
 * next page with it. A heading that just fits at the bottom, its rows still to come, counts too. Null when every row
 * on screen is whole.
 */
private fun cutRow(info: androidx.compose.foundation.lazy.LazyListLayoutInfo, end: Int = info.viewportEndOffset): androidx.compose.foundation.lazy.LazyListItemInfo? {
    val start = info.viewportStartOffset
    val rows = info.visibleItemsInfo
    var i = rows.indexOfFirst { it.offset > start + 1 && it.offset + it.size > end + 1 }
    if (i < 0) {
        val last = rows.lastOrNull() ?: return null
        if (last.contentType != PageHeading || last.index >= info.totalItemsCount - 1 || last.offset <= start + 1) return null
        i = rows.lastIndex
    }
    while (i > 0 && rows[i - 1].contentType == PageHeading && rows[i - 1].offset > start + 1) i--
    return rows[i]
}

/** Where a lazy list stops showing its rows, down from its top, or null when every row on screen is whole. */
private fun hiddenFrom(info: androidx.compose.foundation.lazy.LazyListLayoutInfo, lineBottoms: Map<Int, IntArray>?): Int? {
    val cut = cutRow(info) ?: return null
    // A row that reports its lines (a transcript passage) shows the whole lines that fit.
    val fits = lineBottoms?.get(cut.index)?.map { cut.size - it }?.lastOrNull { cut.offset + it <= info.viewportEndOffset } ?: 0
    return (cut.offset + fits - info.viewportStartOffset).coerceAtLeast(0)
}

/**
 * Stops touches reaching rows a page doesn't draw: without it a tap on the white space under the last whole row would
 * open, switch or delete a row nobody can see. It lies over the list from [from] down; swipes there still reach the
 * list's own box, behind it, and turn the page. [from] is read as it's laid out, so it composes nothing.
 */
@Composable
private fun HiddenRowGuard(from: () -> Int?) {
    Box(Modifier.fillMaxSize().layout { measurable, constraints ->
        val top = (from() ?: constraints.maxHeight).coerceIn(0, constraints.maxHeight)
        val guard = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(constraints.maxWidth, constraints.maxHeight - top))
        layout(constraints.maxWidth, constraints.maxHeight) { guard.place(0, top) }
    }.pointerInput(Unit) { })
}

private fun Modifier.clipCutRow(state: LazyListState, lineBottoms: Map<Int, IntArray>? = null): Modifier = drawWithContent {
    val info = state.layoutInfo
    val start = info.viewportStartOffset
    val cut = hiddenFrom(info, lineBottoms)
    val bottom = if (cut == null) size.height else cut.toFloat().coerceIn(0f, size.height)
    // A row that reports its lines and starts above the page (the transcript, centred on the line being read)
    // shows from its first whole line, so the top doesn't begin on half a line either.
    val over = info.visibleItemsInfo.firstOrNull { it.offset < start - 1 && it.offset + it.size > start }
    val firstWhole = over?.let { o -> lineBottoms?.get(o.index)?.map { o.offset + o.size - it }?.firstOrNull { it >= start } }
    val top = firstWhole?.let { (it - start).toFloat().coerceIn(0f, bottom) } ?: 0f
    if (cut == null && top == 0f) drawContent()
    else {
        val canvas = this
        clipRect(top = top, bottom = bottom) { canvas.drawContent() }
        if (top > 0f) drawRect(Color.White, size = Size(size.width, top))
        if (bottom < size.height) drawRect(Color.White, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
    }
    // No line under the page's last row ([lastRowLine]); running text (the transcript) has no lines to drop.
    if (lineBottoms == null) info.visibleItemsInfo.lastOrNull { it.offset + it.size - start <= bottom + 1 }
        ?.let { lastRowLine(it.offset + it.size - start) }
}

/**
 * Paints out the dotted line under a page's last whole row, whose foot is [bottom] (the author, Nov 24: "matching how you
 * dont have a dot dot dot line on top of a list"): a page then has lines only between its rows, and ends as it starts.
 * A row's line is its last 1 dp, so that much is painted white as the list draws; nothing is composed or laid out for it.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.lastRowLine(bottom: Int) {
    val line = kotlin.math.ceil(1.dp.toPx())
    drawRect(Color.White, topLeft = Offset(0f, bottom - line), size = Size(size.width, line))
}

/**
 * Mudita's scroll bar: ▲, an outlined track with a black thumb, ▼. An arrow is solid while there's a page that
 * way and faint, finely hatched, at the end, as in the Phone and Contacts apps; each one turns a page.
 * [place] is read as it draws, after the list's layout: the bar is right in the list's first draw, and a page turn
 * redraws it without composing anything. Null while the list is still finding out: the bar keeps its room, undrawn.
 */
/** The room the scroll bar takes at the right of a list, for rows whose height mustn't depend on whether it's there. */
internal val ScrollBarRoom get() = 48.dp + Space.GutterEnd

@Composable
private fun Bar(place: () -> BarPlace?, onBack: () -> Unit, onForward: () -> Unit) {
    Column(Modifier.padding(end = Space.GutterEnd).width(48.dp).fillMaxHeight().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Arrow(up = true, enabled = { place()?.canBack }, onClick = onBack)
        Box(Modifier.weight(1f).padding(vertical = 8.dp).width(9.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val p = place() ?: return@Canvas
                val w = size.width
                val r = CornerRadius(w / 2)
                drawRoundRect(Color.Black, cornerRadius = r, style = Stroke(1.5.dp.toPx()))
                val thumb = p.span.coerceIn(0f, 1f)
                // Never shorter than a fingertip's glance, and placed so the last page always touches the bottom.
                val h = maxOf(size.height * thumb, minOf(size.height, 20.dp.toPx()))
                val top = if (thumb >= 1f) 0f else (p.start / (1f - thumb)).coerceIn(0f, 1f) * (size.height - h)
                drawRoundRect(Color.Black, topLeft = Offset(0f, top), size = Size(w, h), cornerRadius = r)
            }
        }
        Arrow(up = false, enabled = { place()?.more }, onClick = onForward)
    }
}

/** [enabled] is null while the list is still finding out: nothing is drawn yet. At the end, a tap does nothing. */
@Composable
private fun Arrow(up: Boolean, enabled: () -> Boolean?, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).semantics {
        contentDescription = if (up) "Previous page" else "Next page"
        if (enabled() != true) disabled()
    }.clickable(role = Role.Button) { if (enabled() == true) onClick() }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(width = 18.dp, height = 11.dp)) {
            val on = enabled() ?: return@Canvas
            val p = Path().apply {
                if (up) { moveTo(size.width / 2, 0f); lineTo(size.width, size.height); lineTo(0f, size.height) }
                else { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height) }
                close()
            }
            if (on) drawPath(p, Color.Black)
            else clipPath(p) {
                // Nowhere to go: fine vertical hatching, light, like Mudita's.
                var x = 0f
                while (x < size.width) { drawLine(Color.Black.copy(alpha = 0.45f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f); x += 2.5f }
            }
        }
    }
}

/** One page per swipe: up for the next, down for the one before. Nothing moves while the finger does. */
@Composable
private fun Modifier.pageSwipes(forward: () -> Unit, back: () -> Unit): Modifier {
    val ahead by rememberUpdatedState(forward)
    val previous by rememberUpdatedState(back)
    return pointerInput(Unit) {
    var total = 0f
    // Counted from where the finger passes the touch slop (8 dp here; CompactCast raises its own and uses 19 dp), so
    // about 32 dp of travel turns a page.
    val min = 24.dp.toPx()
    detectVerticalDragGestures(
        onDragStart = { total = 0f },
        onDragEnd = { if (total < -min) ahead() else if (total > min) previous() },
        onDragCancel = { total = 0f },
    ) { change, dy -> change.consume(); total += dy }
}

}

/**
 * Without the scroll bar there are no ▲ ▼ keys, so the list itself offers the page turns to a screen reader.
 */
private fun Modifier.pageActions(back: () -> Unit, forward: () -> Unit): Modifier = semantics {
    customActions = listOf(
        CustomAccessibilityAction("Previous page") { back(); true },
        CustomAccessibilityAction("Next page") { forward(); true },
    )
}
