package com.markercheck.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * A thin scrollbar on the right edge, shown while the content is taller than
 * the view (Compose has none built in on Android). Like Android's own, it
 * appears while scrolling and fades out shortly after. Put it before
 * `verticalScroll(state)` in the modifier chain, so it draws in the viewport.
 */
@Composable
fun Modifier.verticalScrollbar(
    state: ScrollState,
    color: Color = Color(0x99FFFFFF),
    width: Dp = 3.dp,
    minThumb: Dp = 24.dp,
): Modifier {
    val alpha by scrollbarAlpha(state.isScrollInProgress)
    return drawWithContent {
        drawContent()
        if (alpha == 0f) return@drawWithContent
        val max = state.maxValue
        if (max <= 0 || max == Int.MAX_VALUE) return@drawWithContent
        drawThumb(state.value.toFloat(), max.toFloat(), size.height + max, color.fade(alpha), width, minThumb)
    }
}

/**
 * The same scrollbar for a LazyColumn. Only the visible items are measured,
 * so the content height is estimated from their average size.
 */
@Composable
fun Modifier.verticalScrollbar(
    state: LazyListState,
    color: Color = Color(0x99FFFFFF),
    width: Dp = 3.dp,
    minThumb: Dp = 24.dp,
): Modifier {
    val alpha by scrollbarAlpha(state.isScrollInProgress)
    return drawWithContent {
        drawContent()
        if (alpha == 0f) return@drawWithContent
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo
        if (visible.isEmpty()) return@drawWithContent
        val viewport = (info.viewportEndOffset - info.viewportStartOffset).toFloat()
        val average = visible.sumOf { it.size }.toFloat() / visible.size
        val total = average * info.totalItemsCount
        val max = total - viewport
        if (max <= 0f) return@drawWithContent
        val scrolled = state.firstVisibleItemIndex * average + state.firstVisibleItemScrollOffset
        drawThumb(scrolled.coerceIn(0f, max), max, total, color.fade(alpha), width, minThumb)
    }
}

/** How long the bar stays after scrolling stops, as on Android. */
private const val FADE_DELAY_MS = 1000L

/** 1 while scrolling, then fades to 0 [FADE_DELAY_MS] after the scroll ends. */
@Composable
private fun scrollbarAlpha(scrolling: Boolean): State<Float> {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(scrolling) {
        if (scrolling) {
            visible = true
        } else {
            delay(FADE_DELAY_MS)
            visible = false
        }
    }
    return animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 150 else 250), label = "scrollbar")
}

private fun Color.fade(alpha: Float) = copy(alpha = this.alpha * alpha)

private fun ContentDrawScope.drawThumb(
    scrolled: Float, max: Float, total: Float, color: Color, width: Dp, minThumb: Dp,
) {
    val inset = 4.dp.toPx()
    val track = size.height - 2 * inset
    if (track <= 0f) return
    val thumb = maxOf(track * size.height / total, minThumb.toPx()).coerceAtMost(track)
    val top = inset + scrolled / max * (track - thumb)
    val w = width.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(size.width - w - 4.dp.toPx(), top),
        size = Size(w, thumb),
        cornerRadius = CornerRadius(w / 2, w / 2),
    )
}
