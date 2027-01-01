package com.lumina.pdfai.ui.reader

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as LineStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lumina.pdfai.data.Stroke
import kotlinx.coroutines.flow.distinctUntilChanged

/** Continuous vertical scrolling, the default reading mode. */
@Composable
internal fun ContinuousReader(
    state: ReaderUiState,
    viewModel: ReaderViewModel
) {
    if (state.pageCount == 0) return
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = state.currentPage.coerceIn(0, state.pageCount - 1)
    )
    var reported by remember { mutableIntStateOf(state.currentPage) }
    val speed = with(LocalDensity.current) { 42.dp.toPx() }

    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                val page = index.coerceIn(0, state.pageCount - 1)
                reported = page
                viewModel.onPageChanged(page)
            }
    }

    // Jumps coming from search, the outline or the slider must move the list.
    LaunchedEffect(state.currentPage) {
        if (state.currentPage != reported) {
            reported = state.currentPage
            runCatching { listState.scrollToItem(state.currentPage) }
        }
    }

    // Hands-free reading.
    LaunchedEffect(state.autoScroll) {
        if (!state.autoScroll) return@LaunchedEffect
        var last = withFrameNanos { it }
        var pending = 0f
        while (true) {
            val now = withFrameNanos { it }
            pending += speed * (now - last) / 1_000_000_000f
            last = now
            if (pending >= 1f) {
                val step = pending.toInt().toFloat()
                // A touch takes over the scroll; that ends this effect cleanly.
                runCatching { listState.scrollBy(step) }
                pending -= step
                if (!listState.canScrollForward) break
            }
        }
        viewModel.setAutoScroll(false)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = !state.drawMode,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(top = 96.dp, bottom = 190.dp, start = 10.dp, end = 10.dp)
    ) {
        items(
            count = state.pageCount,
            key = { index -> "page-$index" }
        ) { index ->
            PdfPage(
                state = state,
                viewModel = viewModel,
                page = index,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** One page per screen, horizontally swipeable. */
@Composable
internal fun PagedReader(
    state: ReaderUiState,
    viewModel: ReaderViewModel
) {
    if (state.pageCount == 0) return
    val pagerState = rememberPagerState(
        initialPage = state.currentPage.coerceIn(0, state.pageCount - 1),
        pageCount = { state.pageCount }
    )
    var reported by remember { mutableIntStateOf(state.currentPage) }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { page ->
                reported = page
                viewModel.onPageChanged(page)
            }
    }

    LaunchedEffect(state.currentPage) {
        if (state.currentPage != reported) {
            reported = state.currentPage
            runCatching { pagerState.animateScrollToPage(state.currentPage) }
        }
    }

    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = !state.drawMode,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 96.dp),
        pageSpacing = 12.dp
    ) { page ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            PdfPage(state = state, viewModel = viewModel, page = page, modifier = Modifier)
        }
    }
}

/**
 * A single rendered page with its own zoom/pan state and annotation layer.
 *
 * While the bitmap is being produced a placeholder with the correct aspect ratio
 * is shown, so the scroll position never jumps when the image lands.
 */
@Composable
internal fun PdfPage(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    page: Int,
    modifier: Modifier = Modifier
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var aspect by remember(page) { mutableStateOf(1.414f) }
    var bitmap by remember(page) { mutableStateOf<Bitmap?>(null) }
    var scale by remember(page) { mutableStateOf(1f) }
    var offset by remember(page) { mutableStateOf(Offset.Zero) }
    var drawing by remember(page) { mutableStateOf<List<Float>>(emptyList()) }
    val latest by rememberUpdatedState(state)

    fun clamp(value: Offset, zoom: Float): Offset {
        val x = size.width * (zoom - 1f) / 2f
        val y = size.height * (zoom - 1f) / 2f
        return Offset(value.x.coerceIn(-x, x), value.y.coerceIn(-y, y))
    }

    LaunchedEffect(page) { aspect = viewModel.pageAspect(page) }

    // Zoomed pages are re-rendered sharper, in two steps to limit memory.
    val detail = if (scale > 1.3f) 2 else 1
    LaunchedEffect(page, size.width, detail, state.settings.filter) {
        if (size.width <= 0) return@LaunchedEffect
        bitmap = viewModel.pageBitmap(page, (size.width * detail).coerceAtMost(2600)) ?: bitmap
    }

    LaunchedEffect(state.drawMode) {
        if (state.drawMode) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(1f / aspect)
            .onSizeChanged { size = it }
            .shadow(6.dp, RoundedCornerShape(8.dp))
            .clip(RoundedCornerShape(8.dp))
            .background(Color.White)
            .pointerInput(page, state.drawMode) {
                if (state.drawMode) return@pointerInput
                // Two fingers zoom; one finger is left to the list or pager
                // unless the page is already zoomed in.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        if (fingers >= 2 || scale > 1.01f) {
                            val next = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            val pan = event.calculatePan() * next
                            scale = next
                            offset = if (next <= 1.01f) Offset.Zero else clamp(offset + pan, next)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(page, state.drawMode) {
                if (state.drawMode) return@pointerInput
                detectTapGestures(
                    onTap = { viewModel.toggleChrome() },
                    onDoubleTap = {
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.4f
                        }
                    }
                )
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
            // Inside the transformed layer, so coordinates are page coordinates.
            .pointerInput(page, state.drawMode) {
                if (!state.drawMode) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    fun add(position: Offset) {
                        drawing = drawing +
                            (position.x / this@pointerInput.size.width).coerceIn(0f, 1f) +
                            (position.y / this@pointerInput.size.height).coerceIn(0f, 1f)
                    }
                    drawing = emptyList()
                    add(down.position)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        add(change.position)
                    }
                    if (drawing.size >= 4) {
                        viewModel.addStroke(
                            Stroke(
                                page = page,
                                color = latest.penColor,
                                width = if (latest.highlighter) 0.028f else 0.005f,
                                highlight = latest.highlighter,
                                points = drawing
                            )
                        )
                    }
                    drawing = emptyList()
                }
            }
    ) {
        val current = bitmap
        if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = "Halaman ${page + 1}",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(strokeWidth = 1.5.dp, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Hal. ${page + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                }
            }
        }

        val strokes = state.strokes.filter { it.page == page }
        if (strokes.isNotEmpty() || drawing.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize()) {
                strokes.forEach { drawStrokeLine(it.points, it.color, it.width, it.highlight) }
                if (drawing.isNotEmpty()) {
                    drawStrokeLine(
                        drawing, state.penColor,
                        if (state.highlighter) 0.028f else 0.005f, state.highlighter
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawStrokeLine(points: List<Float>, color: Int, width: Float, highlight: Boolean) {
    if (points.size < 4) return
    val path = Path().apply {
        moveTo(points[0] * size.width, points[1] * size.height)
        for (i in 2 until points.size - 1 step 2) {
            lineTo(points[i] * size.width, points[i + 1] * size.height)
        }
    }
    drawPath(
        path = path,
        color = Color(color).copy(alpha = if (highlight) 0.38f else 1f),
        style = LineStyle(width = width * size.width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}
