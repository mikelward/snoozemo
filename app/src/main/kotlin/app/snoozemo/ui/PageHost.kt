package app.snoozemo.ui

import android.util.Log
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

/**
 * How a page opens over the one it was opened from, and closes back to it, as
 * in travelmo and stopdash: a short slide, an eighth of the width, as it fades,
 * in a quarter of a second, and a little faster closing. Closing is also what
 * the predictive back gesture draws as the finger moves.
 */
internal const val PAGE_OPEN_MILLIS = 250
internal const val PAGE_CLOSE_MILLIS = 200
internal const val PAGE_SLIDE_PARTS = 8

/** A page opening: it slides in from the end side as the page under it slides away toward the start. */
internal fun pageOpens(rtl: Boolean): ContentTransform {
    val toward = if (rtl) -1 else 1
    return (
        slideInHorizontally(tween(PAGE_OPEN_MILLIS)) { toward * it / PAGE_SLIDE_PARTS } + fadeIn(tween(PAGE_OPEN_MILLIS))
        ) togetherWith (
        slideOutHorizontally(tween(PAGE_OPEN_MILLIS)) { -toward * it / PAGE_SLIDE_PARTS } + fadeOut(tween(PAGE_OPEN_MILLIS))
        )
}

/** The reverse of [pageOpens], which the back gesture also draws as the user swipes. */
internal fun pageCloses(rtl: Boolean): ContentTransform {
    val toward = if (rtl) -1 else 1
    return (
        slideInHorizontally(tween(PAGE_CLOSE_MILLIS)) { -toward * it / PAGE_SLIDE_PARTS } + fadeIn(tween(PAGE_CLOSE_MILLIS))
        ) togetherWith (
        slideOutHorizontally(tween(PAGE_CLOSE_MILLIS)) { toward * it / PAGE_SLIDE_PARTS } + fadeOut(tween(PAGE_CLOSE_MILLIS))
        )
}

/**
 * Whether the page composing here is the one the user is on. A page can be
 * composed without being on top: drawn under the page a back swipe is taking
 * away, for a swipe the user may still let go of, or under a page opening over
 * it. Anything a page would start for the user waits for this, so a glimpse
 * of it starts nothing, as in stopdash. True where nothing provides it.
 */
internal val LocalPageOnTop = compositionLocalOf { true }

/**
 * Shows [page], animating between pages with [pageOpens] and [pageCloses], and
 * owns Back for it: a back press or a back swipe goes to [backTo], the swipe
 * drawing the close as the finger moves (cancelled, it settles back). With no
 * [backTo], Back is left to whatever handles it beneath (the activity, or a
 * page's own handler). A page's own `BackHandler`, registered after this one,
 * still wins while it is enabled.
 *
 * Deeper pages ([depth]) open over shallower ones; going to a shallower one
 * closes. Pages of equal depth open, as moving forward does. Pages with the
 * same [contentKey] are the same page: a change between them redraws it in
 * place rather than animating. The key is a string because it goes into the
 * positional keys `rememberSaveable` restores by: an enum's or a class's hash
 * changes from one process to the next, which would drop a page's saved state
 * after the process died (Codex, simmo PR #401).
 *
 * As in stopdash, a page closing keeps the look it had as it goes, its last
 * frame, rather than drawing what closing reset or composing on: it is gone
 * from composition as soon as it closes. The page under it stays composed
 * while another opens over it or a back swipe reveals it, but only [page] is
 * on top ([LocalPageOnTop]).
 */
@Composable
internal fun <T> PageHost(
    page: T,
    depth: (T) -> Int,
    backTo: T?,
    onBack: (T) -> Unit,
    contentKey: (T) -> String,
    content: @Composable (T) -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val state = remember { SeekableTransitionState(page) }
    val transition = rememberTransition(state, label = "page")
    val scope = rememberCoroutineScope()
    val currentPage by rememberUpdatedState(page)
    val currentOnBack by rememberUpdatedState(onBack)

    // Every change of page, by a tap or a committed back, animates there from
    // wherever the transition is, so a committed swipe finishes from the
    // finger's position rather than restarting.
    LaunchedEffect(page) {
        if (state.currentState != page || state.targetState != page) state.animateTo(page)
    }

    PredictiveBackHandler(enabled = backTo != null) { progress ->
        val target = backTo ?: return@PredictiveBackHandler
        try {
            progress.collect { event -> state.seekTo(event.progress, targetState = target) }
            currentOnBack(target)
        } catch (e: CancellationException) {
            // The user let go without committing: settle back on the page
            // they stayed on. Not an error, but logged so a stuck page has a
            // trail.
            Log.d(TAG, "back swipe cancelled")
            scope.launch { state.animateTo(currentPage) }
            throw e
        }
    }

    transition.AnimatedContent(
        contentKey = contentKey,
        transitionSpec = {
            if (depth(targetState) < depth(initialState)) pageCloses(rtl) else pageOpens(rtl)
        },
    ) { shown ->
        val look = rememberGraphicsLayer()
        val live = contentKey(shown) == contentKey(page) || depth(shown) < depth(page)
        if (!live) {
            Spacer(Modifier.fillMaxSize().drawBehind { drawLayer(look) })
            return@AnimatedContent
        }
        Box(
            Modifier.drawWithContent {
                look.record { this@drawWithContent.drawContent() }
                drawLayer(look)
            },
        ) {
            CompositionLocalProvider(LocalPageOnTop provides (contentKey(shown) == contentKey(page))) {
                content(shown)
            }
        }
    }
}

private const val TAG = "PageHost"
