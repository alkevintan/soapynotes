package com.docnotes.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Google Photos–style date scrubber for a list built from [index]. Grab the thumb, or press and
 * hold anywhere on the right edge, then drag. Dragging fast jumps by year; slowing down jumps by
 * month. A bubble shows where you are and year markers appear along the edge.
 *
 * Performance: the scroll position is only read inside layout/draw lambdas and gesture code, never
 * while composing, so scrolling moves the thumb without recomposing the list ([content]).
 * Gestures are read in the Initial pass and only consumed once a scrub starts, so taps and normal
 * scrolling still reach the list. No animations (see WritingSection).
 *
 * @param lead number of list items before index.rows[0] (cards above the dated rows).
 */
@Composable
fun FastScroller(
    listState: LazyListState,
    index: DateIndex,
    lead: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val rows = index.rows.size
    val enabled = rows >= MIN_ROWS
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val longPressMs = LocalViewConfiguration.current.longPressTimeoutMillis

    val s = remember { ScrubState() }
    var trackPx by remember { mutableIntStateOf(0) }
    var widthPx by remember { mutableIntStateOf(0) }

    // Rows that fit on screen; only needed roughly, so sampled once per size change.
    var visibleRows by remember { mutableIntStateOf(8) }
    LaunchedEffect(listState, trackPx) {
        visibleRows = listState.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
    }
    val listFraction: State<Float> = remember(rows, lead) {
        derivedStateOf {
            val first = (listState.firstVisibleItemIndex - lead).coerceAtLeast(0)
            (first.toFloat() / (rows - visibleRows).coerceAtLeast(1)).coerceIn(0f, 1f)
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) s.recentlyScrolled.value = true
            else { delay(1500); s.recentlyScrolled.value = false }
        }
    }

    val thumbH = with(density) { THUMB_HEIGHT.toPx() }
    val edgePx = with(density) { EDGE_WIDTH.toPx() }
    val fastPxPerMs = with(density) { FAST_DP_PER_MS.dp.toPx() }
    val slowPxPerMs = with(density) { SLOW_DP_PER_MS.dp.toPx() }
    fun thumbTop(f: Float) = f * (trackPx - thumbH)

    val thumbIdle = MaterialTheme.colorScheme.outline
    val thumbActive = MaterialTheme.colorScheme.primary
    val thumbW = with(density) { 6.dp.toPx() }
    val thumbWActive = with(density) { 10.dp.toPx() }
    val thumbInset = with(density) { 4.dp.toPx() }
    Box(
        modifier
            .onSizeChanged { trackPx = it.height; widthPx = it.width }
            .drawWithContent {
                drawContent()
                if (!enabled) return@drawWithContent
                val drag = s.dragging.value
                if (!drag && !s.recentlyScrolled.value) return@drawWithContent
                val f = if (drag) s.fraction.floatValue else listFraction.value
                val w = if (drag) thumbWActive else thumbW
                drawRoundRect(
                    color = if (drag) thumbActive else thumbIdle,
                    topLeft = Offset(size.width - thumbInset - w, f * (size.height - thumbH)),
                    size = Size(w, thumbH),
                    cornerRadius = CornerRadius(w / 2),
                )
            }
            .pointerInput(enabled, index, lead) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (down.position.x < widthPx - edgePx) return@awaitEachGesture
                    val top = thumbTop(listFraction.value)
                    val onThumb = s.recentlyScrolled.value && down.position.y in (top - thumbH / 2)..(top + thumbH * 1.5f)
                    if (!onThumb) {
                        // Press and hold on the edge. Lifting or moving first (a normal scroll) aborts;
                        // a timeout (null) means the finger was held still long enough.
                        val aborted = withTimeoutOrNull(longPressMs) {
                            while (true) {
                                val c = awaitPointerEvent(PointerEventPass.Initial).changes
                                    .firstOrNull { it.id == down.id } ?: break
                                if (!c.pressed || (c.position - down.position).getDistance() > touchSlop) break
                            }
                            true
                        }
                        if (aborted == true) return@awaitEachGesture
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    down.consume()
                    s.mode.value = ScrubMode.Month
                    var speed = 0f
                    var lastY = down.position.y
                    var lastT = down.uptimeMillis
                    var lastLabel = ""
                    fun scrubTo(y: Float) {
                        s.fraction.floatValue = ((y - thumbH / 2) / (trackPx - thumbH)).coerceIn(0f, 1f)
                        s.target.intValue = index.indexFor(s.fraction.floatValue, s.mode.value)
                        // Non-suspending and coalesced: applied on the next layout pass, so a fast
                        // drag never queues up scrolls behind each other.
                        listState.requestScrollToItem(lead + s.target.intValue)
                        val label = index.label(s.target.intValue, s.mode.value)
                        if (label != lastLabel) {
                            if (lastLabel.isNotEmpty()) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            lastLabel = label
                        }
                    }
                    scrubTo(down.position.y)
                    s.dragging.value = true
                    while (true) {
                        val c = awaitPointerEvent(PointerEventPass.Initial).changes
                            .firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) { c.consume(); break }
                        if (c.positionChange() == Offset.Zero) continue
                        c.consume()
                        val dt = (c.uptimeMillis - lastT).coerceAtLeast(1)
                        speed = 0.6f * speed + 0.4f * (abs(c.position.y - lastY) / dt) // smoothed px/ms
                        // Hysteresis so the label doesn't flicker between modes.
                        s.mode.value = when {
                            speed > fastPxPerMs -> ScrubMode.Year
                            speed < slowPxPerMs -> ScrubMode.Month
                            else -> s.mode.value
                        }
                        lastY = c.position.y
                        lastT = c.uptimeMillis
                        scrubTo(c.position.y)
                    }
                    s.dragging.value = false
                }
            }
    ) {
        content()
        if (enabled) ScrubberOverlay(s, index, thumbH, trackPx)
    }
}

/** State touched every frame lives here, read only by the overlay. */
private class ScrubState {
    val dragging = mutableStateOf(false)
    val fraction = mutableFloatStateOf(0f)
    val mode = mutableStateOf(ScrubMode.Month)
    val target = mutableIntStateOf(0)
    val recentlyScrolled: MutableState<Boolean> = mutableStateOf(false)
}

/** Bubble and year markers, composed only while a scrub is in progress. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ScrubberOverlay(
    s: ScrubState,
    index: DateIndex,
    thumbH: Float,
    trackPx: Int,
) {
    val dragging by s.dragging
    if (!dragging) return
    val markers = remember(index) { index.yearMarkers() }
    markers.forEach { (year, f) ->
        Text(
            year.toString(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.TopEnd)
                .offset { IntOffset(-20.dp.roundToPx(), (f * (trackPx - thumbH)).roundToInt()) }
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp),
        )
    }
    val mode by s.mode
    val target by s.target
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(24.dp),
        shadowElevation = 4.dp,
        modifier = Modifier.align(Alignment.TopEnd).offset {
            IntOffset(-64.dp.roundToPx(), (s.fraction.floatValue * (trackPx - thumbH)).roundToInt())
        },
    ) {
        Text(
            index.label(target, mode),
            style = if (mode == ScrubMode.Year) MaterialTheme.typography.headlineSmall
            else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

private const val MIN_ROWS = 30
private val THUMB_HEIGHT = 48.dp
private val EDGE_WIDTH = 40.dp
/** Above this finger speed the scrubber jumps by year… */
private const val FAST_DP_PER_MS = 1.6f
/** …and drops back to months below this one. */
private const val SLOW_DP_PER_MS = 0.6f
