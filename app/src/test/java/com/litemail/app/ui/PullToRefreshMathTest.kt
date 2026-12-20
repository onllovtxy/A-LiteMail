package com.litemail.app.ui

import androidx.compose.ui.unit.Density
import com.litemail.app.ui.components.PullPhase
import com.litemail.app.ui.components.PullToRefreshController
import com.litemail.app.ui.components.dampedPullOffset
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PullToRefreshMathTest {
    @Test
    fun hundredPixelPullMovesListAboutHalfAndKeepsGettingMoreResistant() {
        val first = dampedPullOffset(rawPullPx = 100f, maxOffsetPx = 160f)
        val second = dampedPullOffset(rawPullPx = 200f, maxOffsetPx = 160f)
        val third = dampedPullOffset(rawPullPx = 300f, maxOffsetPx = 160f)

        assertTrue("100px 拉动应移动约 50px，实际为 $first", abs(first - 50f) < 2f)
        assertTrue("位移应继续增加但越来越费力", second - first > third - second)
        assertTrue("位移增量应小于前一段", third - second < first)
    }

    @Test
    fun repeatedPullEventsKeepAccumulatingAfterEnteringPullingState() {
        val scope = CoroutineScope(SupervisorJob())
        try {
            val controller = PullToRefreshController(scope, Density(2.75f))
            val step = controller.thresholdPx / 5f

            repeat(5) { controller.onPull(step) }

            assertEquals(PullPhase.Pulling, controller.phase)
            assertEquals(controller.thresholdPx, controller.dragDistance, 0.01f)
            assertEquals(1f, controller.indicatorProgress, 0.01f)
            assertTrue(controller.shouldTriggerRefresh)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun upwardDragRetractsPullBeforeAccumulatingAgain() {
        val scope = CoroutineScope(SupervisorJob())
        try {
            val controller = PullToRefreshController(scope, Density(2.75f))
            val threshold = controller.thresholdPx

            controller.onPull(threshold * 0.8f)
            val consumed = controller.consumeUpwardDrag(-threshold * 0.3f)

            assertEquals(-threshold * 0.3f, consumed, 0.01f)
            assertEquals(threshold * 0.5f, controller.dragDistance, 0.01f)

            controller.onPull(threshold * 0.6f)

            assertEquals(threshold * 1.1f, controller.dragDistance, 0.01f)
            assertTrue(controller.shouldTriggerRefresh)
        } finally {
            scope.cancel()
        }
    }
}
