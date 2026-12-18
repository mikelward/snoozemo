package app.snoozemo.ui

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Pages open and close in the short slide and fade, and a back swipe draws
 * the close as the finger moves (travelmo's transitions).
 *
 * Driven through the activity's real `OnBackPressedDispatcher`, which is what
 * the platform feeds a predictive back gesture into. Robolectric can't show
 * what it looks like; a device check owns that.
 */
@RunWith(RobolectricTestRunner::class)
class PageHostTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var page by mutableStateOf(ROOT)

    // The pages composed on top, as they report it.
    private val onTop = mutableListOf<String>()

    private fun show(start: String = SUB) {
        page = start
        composeRule.setContent {
            PageHost(
                page = page,
                depth = { if (it == ROOT) 0 else 1 },
                backTo = if (page == SUB) ROOT else null,
                onBack = { page = it },
                contentKey = { it },
            ) { shown ->
                val top = LocalPageOnTop.current
                SideEffect { if (top) onTop.add(shown) else onTop.remove(shown) }
                DisposableEffect(shown) { onDispose { onTop.remove(shown) } }
                Box(Modifier.fillMaxSize().testTag(shown))
            }
        }
        composeRule.waitForIdle()
    }

    private val dispatcher get() = composeRule.activity.onBackPressedDispatcher

    private fun swipe(progress: Float) =
        BackEventCompat(touchX = 0f, touchY = 0f, progress = progress, swipeEdge = BackEventCompat.EDGE_LEFT)

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    @Test
    fun `mid-swipe the page slides a little at full size and the one beneath shows`() {
        show()
        val full = bounds(SUB).width.value

        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(swipe(0f))
            dispatcher.dispatchOnBackProgressed(swipe(0.4f))
        }
        composeRule.waitForIdle()

        assertEquals(full, bounds(SUB).width.value, 0.5f)
        val left = bounds(SUB).left.value
        assertTrue("slid toward the end: $left", left > 0f)
        assertTrue("by no more than the short slide: $left", left <= full / PAGE_SLIDE_PARTS + 1f)
        composeRule.onNodeWithTag(ROOT).assertExists()
        assertEquals(SUB, page)
        // A glimpse of the page underneath doesn't put it on top.
        assertEquals(listOf(SUB), onTop)
    }

    @Test
    fun `a cancelled swipe puts the page back as it was`() {
        show()

        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(swipe(0f))
            dispatcher.dispatchOnBackProgressed(swipe(0.4f))
        }
        composeRule.waitForIdle()
        composeRule.runOnUiThread { dispatcher.dispatchOnBackCancelled() }
        composeRule.waitForIdle()

        assertEquals(0f, bounds(SUB).left.value, 0.5f)
        composeRule.onNodeWithTag(ROOT).assertDoesNotExist()
        assertEquals(SUB, page)
    }

    @Test
    fun `a committed swipe goes back`() {
        show()

        composeRule.runOnUiThread {
            dispatcher.dispatchOnBackStarted(swipe(0f))
            dispatcher.dispatchOnBackProgressed(swipe(0.4f))
            dispatcher.onBackPressed()
        }
        composeRule.waitForIdle()

        assertEquals(ROOT, page)
        composeRule.onNodeWithTag(SUB).assertDoesNotExist()
        composeRule.onNodeWithTag(ROOT).assertExists()
    }

    @Test
    fun `the back button closes the page in the short slide`() {
        show()
        composeRule.mainClock.autoAdvance = false

        composeRule.runOnUiThread { dispatcher.onBackPressed() }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(PAGE_CLOSE_MILLIS / 2L)
        // Mid-close the page going is only its last frame: out of composition,
        // so it composes on and starts nothing.
        composeRule.onNodeWithTag(SUB).assertDoesNotExist()
        composeRule.onNodeWithTag(ROOT).assertExists()
        assertEquals(listOf(ROOT), onTop)

        // A few frames' slack for the clock's frame rounding.
        composeRule.mainClock.advanceTimeBy(PAGE_CLOSE_MILLIS / 2L + 100L)
        composeRule.onNodeWithTag(SUB).assertDoesNotExist()
        assertEquals(ROOT, page)
    }

    @Test
    fun `a tapped page opens in the short slide`() {
        show(start = ROOT)
        composeRule.mainClock.autoAdvance = false

        composeRule.runOnUiThread {
            page = SUB
            Snapshot.sendApplyNotifications()
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.mainClock.advanceTimeBy(PAGE_OPEN_MILLIS / 2L)
        composeRule.onNodeWithTag(ROOT).assertExists()
        composeRule.onNodeWithTag(SUB).assertExists()
        // The page opened over stays composed, but the new one is on top.
        assertEquals(listOf(SUB), onTop)

        composeRule.mainClock.advanceTimeBy(PAGE_OPEN_MILLIS / 2L + 100L)
        composeRule.onNodeWithTag(ROOT).assertDoesNotExist()
        assertEquals(0f, bounds(SUB).left.value, 0.5f)
    }

    @Test
    fun `with nowhere to go back to, back is left to the activity`() {
        show(start = ROOT)

        assertTrue(!dispatcher.hasEnabledCallbacks())
    }

    private companion object {
        const val ROOT = "root"
        const val SUB = "sub"
    }
}
