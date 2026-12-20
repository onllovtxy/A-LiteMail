package com.litemail.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.litemail.app.ui.theme.LocalGlassTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * 阻尼弹性下拉刷新（复用自 XYCulina-android）。
 *
 * - 下拉时列表按阻尼曲线跟随手指，越拉越费力；
 * - 顶部圆形箭头随拉动距离旋转，超过 70dp 翻转朝上并提示“松手刷新”；
 * - 松手后以带回弹的弹簧停在 60dp，箭头切换为旋转加载圈；
 * - 等待调用方传入的真实刷新任务完成后，列表再弹性收回。
 */
@Composable
fun PullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val controller = remember(scope, density) { PullToRefreshController(scope, density) }
    val latestRefreshing = rememberUpdatedState(isRefreshing)
    val latestOnRefresh = rememberUpdatedState(onRefresh)

    val connection = remember(controller) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y >= 0f) {
                    return Offset.Zero
                }
                return Offset(0f, controller.consumeUpwardDrag(available.y))
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) {
                    return Offset.Zero
                }
                if (latestRefreshing.value || controller.isBusy) {
                    // 刷新和回弹期间吞掉继续向下的越界手势，避免列表被再次拉走。
                    return Offset(0f, available.y)
                }
                if (controller.isAnimating) {
                    return Offset.Zero
                }
                controller.onPull(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!controller.isDragging) return Velocity(0f, 0f)
                val shouldRefresh = controller.shouldTriggerRefresh && !latestRefreshing.value
                val hasVisibleOffset = controller.displayOffset > 0.5f
                val consumedY = if (hasVisibleOffset && available.y > 0f) available.y else 0f

                controller.onDragEnd(
                    triggerRefresh = shouldRefresh,
                    releaseVelocityY = available.y,
                )
                if (shouldRefresh) {
                    latestOnRefresh.value()
                }
                return Velocity(0f, consumedY)
            }
        }
    }

    LaunchedEffect(isRefreshing, controller) {
        controller.syncRefreshing(isRefreshing)
    }

    Box(
        modifier = modifier
            .nestedScroll(connection)
            .clipToBounds()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = controller.displayOffset
                },
            contentAlignment = contentAlignment,
        ) {
            content()
        }

        PullToRefreshIndicator(
            controller = controller,
            modifier = Modifier.align(Alignment.TopCenter),
        )
    }
}

/**
 * 把下拉手势和真实加载状态绑定起来。
 *
 * 下拉开始后先进入刷新态；一旦 ViewModel 的请求开始，就等到请求真正结束再收起，
 * 若回调没有发起请求，短暂等待后也会自动结束，避免卡死。
 */
@Composable
internal fun rememberPullRefreshState(globalLoading: Boolean): Pair<Boolean, () -> Unit> {
    var pullRefreshing by remember { mutableStateOf(false) }
    var refreshStarted by remember { mutableStateOf(false) }

    LaunchedEffect(pullRefreshing, globalLoading) {
        if (!pullRefreshing) {
            refreshStarted = false
            return@LaunchedEffect
        }
        if (globalLoading) {
            refreshStarted = true
            return@LaunchedEffect
        }
        if (refreshStarted) {
            pullRefreshing = false
            refreshStarted = false
        } else {
            delay(RefreshStartGraceMillis)
            if (!refreshStarted) {
                pullRefreshing = false
            }
        }
    }

    return pullRefreshing to {
        if (!pullRefreshing) {
            refreshStarted = false
            pullRefreshing = true
        }
    }
}

internal enum class PullPhase {
    Idle,
    Pulling,
    Refreshing,
    Returning,
}

@Stable
internal class PullToRefreshController(
    private val scope: CoroutineScope,
    density: Density,
) {
    val thresholdPx = with(density) { 70.dp.toPx() }
    private val holdPx = with(density) { 60.dp.toPx() }
    private val maxDampedOffsetPx = with(density) { 160.dp.toPx() }

    var offset by mutableFloatStateOf(0f)
        private set
    var dragDistance by mutableFloatStateOf(0f)
        private set
    var phase by mutableStateOf(PullPhase.Idle)
        private set

    private var rawPull = 0f
    private var dragging = false
    private var dragAnimating = false
    private var dragAnimationJob: Job? = null
    private var dragGeneration = 0L
    private var refreshJob: Job? = null
    private var refreshGeneration = 0L

    val displayOffset: Float
        get() = offset.coerceAtLeast(0f)
    val indicatorProgress: Float
        get() = (dragDistance / thresholdPx).coerceAtLeast(0f)
    val isDragging: Boolean
        get() = dragging
    val isAnimating: Boolean
        get() = dragAnimating
    val isBusy: Boolean
        get() = phase == PullPhase.Refreshing || phase == PullPhase.Returning
    val shouldTriggerRefresh: Boolean
        get() = rawPull >= thresholdPx

    fun onPull(deltaY: Float) {
        if (phase != PullPhase.Idle && phase != PullPhase.Pulling) return
        if (dragAnimating || deltaY <= 0f) return
        if (!dragging) {
            dragging = true
            phase = PullPhase.Pulling
        }
        rawPull += deltaY
        dragDistance = rawPull
        offset = dampedOffsetFor(rawPull)
    }

    /** 手指反向回推时先收起列表位移，剩余位移继续交给内部列表滚动。 */
    fun consumeUpwardDrag(deltaY: Float): Float {
        if (phase != PullPhase.Pulling || dragAnimating || deltaY >= 0f || rawPull <= 0f) {
            return 0f
        }
        val previous = rawPull
        val next = (previous + deltaY).coerceAtLeast(0f)
        val consumed = next - previous
        rawPull = next
        dragDistance = next
        offset = dampedOffsetFor(next)
        return consumed
    }

    fun onDragEnd(
        triggerRefresh: Boolean,
        releaseVelocityY: Float,
    ) {
        if (!dragging) return
        dragging = false
        val releasedRaw = rawPull
        val downwardVelocity = releaseVelocityY.coerceAtLeast(0f)

        if (triggerRefresh) {
            phase = PullPhase.Refreshing
            rawPull = thresholdPx
            dragDistance = thresholdPx
            holdForRefresh(downwardVelocity)
        } else if (releasedRaw <= 0.01f) {
            rawPull = 0f
            dragDistance = 0f
            offset = 0f
            phase = PullPhase.Idle
        } else {
            reboundToRest(releasedRaw, downwardVelocity)
        }
    }

    /** 由真实加载状态驱动刷新结束，避免固定时长动画抢在请求完成前结束。 */
    fun syncRefreshing(refreshing: Boolean) {
        if (refreshing) {
            if (!dragging && !dragAnimating && phase == PullPhase.Idle) {
                phase = PullPhase.Refreshing
                rawPull = thresholdPx
                dragDistance = thresholdPx
                holdForRefresh(0f)
            }
        } else if (phase == PullPhase.Refreshing) {
            finishRefresh()
        }
    }

    private fun holdForRefresh(downwardVelocity: Float) {
        refreshJob?.cancel()
        refreshGeneration += 1
        refreshJob = scope.launch {
            animateOffsetTo(
                target = holdPx,
                spec = BouncySpring,
                initialVelocity = downwardVelocity.coerceAtMost(2400f) * 0.22f,
            )
        }
    }

    private fun finishRefresh() {
        refreshJob?.cancel()
        val generation = ++refreshGeneration
        phase = PullPhase.Returning
        refreshJob = scope.launch {
            animateOffsetTo(
                target = 0f,
                spec = BouncySpring,
                initialVelocity = 0f,
            )
            if (generation == refreshGeneration) {
                offset = 0f
                rawPull = 0f
                dragDistance = 0f
                phase = PullPhase.Idle
                refreshJob = null
            }
        }
    }

    private fun reboundToRest(releasedRaw: Float, downwardVelocity: Float) {
        dragAnimationJob?.cancel()
        val generation = ++dragGeneration
        dragAnimating = true
        dragAnimationJob = scope.launch {
            val animation = Animatable(releasedRaw)
            animation.animateTo(
                targetValue = 0f,
                animationSpec = BouncySpring,
                initialVelocity = downwardVelocity.coerceAtMost(1600f) * 0.14f,
            ) {
                val nextRaw = value.coerceAtLeast(0f)
                rawPull = nextRaw
                dragDistance = nextRaw
                offset = dampedOffsetFor(nextRaw)
            }
            if (generation == dragGeneration) {
                rawPull = 0f
                dragDistance = 0f
                offset = 0f
                dragAnimating = false
                dragAnimationJob = null
                phase = PullPhase.Idle
            }
        }
    }

    private suspend fun animateOffsetTo(
        target: Float,
        spec: SpringSpec<Float>,
        initialVelocity: Float,
    ) {
        val animation = Animatable(offset)
        animation.animateTo(
            targetValue = target,
            animationSpec = spec,
            initialVelocity = initialVelocity,
        ) {
            offset = value
        }
    }

    /** 100dp 手指位移约对应 48.5dp 列表位移，且导数随拉动距离递减。 */
    private fun dampedOffsetFor(rawPullPx: Float): Float =
        dampedPullOffset(rawPullPx, maxDampedOffsetPx)
}

internal fun dampedPullOffset(
    rawPullPx: Float,
    maxOffsetPx: Float,
): Float {
    if (rawPullPx <= 0f || maxOffsetPx <= 0f) return 0f
    return maxOffsetPx * (
        1f - exp(-DampingCoefficient * rawPullPx / maxOffsetPx)
        )
}

@Composable
private fun PullToRefreshIndicator(
    controller: PullToRefreshController,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalGlassTokens.current
    val density = LocalDensity.current
    val phase = controller.phase
    if (phase == PullPhase.Idle || phase == PullPhase.Returning) return
    val progress = controller.indicatorProgress
    val refreshing = phase == PullPhase.Refreshing
    val label = when (phase) {
        PullPhase.Refreshing -> "正在刷新"
        PullPhase.Returning -> ""
        else -> if (progress >= 1f) "松手刷新" else "下拉刷新"
    }
    val alpha = if (phase == PullPhase.Pulling) {
        (progress * 2.5f).coerceIn(0f, 1f)
    } else {
        1f
    }
    val labelColor = if (refreshing || progress >= 1f) tokens.primary else tokens.textSecondary
    val rowHeight = 34.dp
    val rowHeightPx = with(density) { rowHeight.toPx() }

    Row(
        modifier = modifier
            .height(rowHeight)
            .offset {
                val centerY = controller.displayOffset * 0.5f
                IntOffset(
                    x = 0,
                    y = (centerY - rowHeightPx / 2f).roundToInt().coerceAtLeast(0),
                )
            }
            .graphicsLayer { this.alpha = alpha },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (refreshing) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = tokens.primary,
                strokeWidth = 2.4.dp,
            )
        } else {
            CircularPullArrow(
                progress = progress.coerceIn(0f, 1.5f),
                tint = labelColor,
            )
        }
        Text(
            text = label,
            color = labelColor,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
        )
    }
}

@Composable
private fun CircularPullArrow(
    progress: Float,
    tint: Color,
) {
    val rotation = progress.coerceIn(0f, 1f) * 180f
    val overshoot = (progress - 1f).coerceIn(0f, 0.5f)
    val scale = 1f + overshoot * 0.20f
    Canvas(
        modifier = Modifier
            .size(26.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
    ) {
        val stroke = 1.8.dp.toPx()
        val arrowStroke = 2.dp.toPx()
        val centerPoint = center
        val radius = size.minDimension / 2f - stroke / 2f

        drawCircle(
            color = tint,
            radius = radius,
            center = centerPoint,
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )

        rotate(degrees = rotation, pivot = centerPoint) {
            val shaftTop = Offset(centerPoint.x, centerPoint.y - 5.4.dp.toPx())
            val shaftBottom = Offset(centerPoint.x, centerPoint.y + 5.4.dp.toPx())
            drawLine(
                color = tint,
                start = shaftTop,
                end = shaftBottom,
                strokeWidth = arrowStroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = tint,
                start = shaftBottom,
                end = Offset(centerPoint.x - 3.8.dp.toPx(), centerPoint.y + 1.7.dp.toPx()),
                strokeWidth = arrowStroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = tint,
                start = shaftBottom,
                end = Offset(centerPoint.x + 3.8.dp.toPx(), centerPoint.y + 1.7.dp.toPx()),
                strokeWidth = arrowStroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

private const val RefreshStartGraceMillis = 500L
private const val DampingCoefficient = 0.60f

private val BouncySpring: SpringSpec<Float> = spring(
    dampingRatio = 0.55f,
    stiffness = 320f,
)
