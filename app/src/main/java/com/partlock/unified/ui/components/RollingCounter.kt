package com.partlock.unified.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.partlock.unified.ui.theme.LiquidGlassTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

private class OdometerColumnState(initialCount: Int) {
    var pos by mutableFloatStateOf(initialCount.toFloat())
    var vel by mutableFloatStateOf(0f)
    var target by mutableFloatStateOf(initialCount.toFloat())
    val pendingUpdates = ArrayDeque<Pair<Long, Float>>()
}

/**
 * Bencho-inspired odometer rolling counter wheel for touch vertical drag/fling scrolling.
 * Styled to match Liquid Glass without +/- buttons.
 */
@Composable
fun RollingCounterWheel(
    value: Int,
    onValueChange: (Int) -> Unit,
    minValue: Int = 0,
    maxValue: Int = 99,
    digits: Int = 2,
    label: String? = null,
    bounce: Float = 45f,
    staggerMs: Long = 45L,
    cornerRadius: Dp = 16.dp,
    cellHeight: Dp = 46.dp,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val cellHeightPx = with(density) { cellHeight.toPx() }
    val stepPx = with(density) { 18.dp.toPx() }

    val clampedValue = value.coerceIn(minValue, maxValue)
    val currentValueState by rememberUpdatedState(clampedValue)
    val minState by rememberUpdatedState(minValue)
    val maxState by rememberUpdatedState(maxValue)
    val onValueChangeState by rememberUpdatedState(onValueChange)

    val columns = remember(digits) {
        List(digits) { place ->
            val factor = 10.0.pow(place).toInt()
            OdometerColumnState(clampedValue / factor)
        }
    }

    var springJob by remember { mutableStateOf<Job?>(null) }
    var flingJob by remember { mutableStateOf<Job?>(null) }

    fun startSpringLoop() {
        if (springJob?.isActive == true) return
        springJob = coroutineScope.launch {
            val tune = bounce.coerceIn(0f, 100f)
            val k = 0.08f + (tune / 100f) * 0.16f
            val d = 0.62f + (tune / 100f) * 0.20f

            var prevNanos = 0L
            while (true) {
                val keepRunning = withFrameNanos { frameNanos ->
                    val dt = if (prevNanos == 0L) {
                        1f
                    } else {
                        ((frameNanos - prevNanos) / 1_000_000f / 16.67f).coerceIn(0f, 2.5f)
                    }
                    prevNanos = frameNanos
                    val nowMs = System.nanoTime() / 1_000_000L

                    var busy = false
                    for (col in columns) {
                        while (col.pendingUpdates.isNotEmpty() && col.pendingUpdates.first().first <= nowMs) {
                            col.target = col.pendingUpdates.removeFirst().second
                        }
                        if (col.pendingUpdates.isNotEmpty()) busy = true

                        val gap = col.target - col.pos
                        if (abs(gap) > 24f) {
                            col.pos += ((gap - sign(gap) * 24f) / 10f).roundToInt() * 10f
                        }

                        col.vel += (col.target - col.pos) * k * dt
                        col.vel *= d.toDouble().pow(dt.toDouble()).toFloat()
                        col.pos += col.vel * dt

                        if (abs(col.target - col.pos) < 0.004f && abs(col.vel) < 0.004f) {
                            col.pos = col.target
                            col.vel = 0f
                        } else {
                            busy = true
                        }
                    }
                    busy
                }
                if (!keepRunning) break
            }
            springJob = null
        }
    }

    // Track logical value internally so rapid multi-step drags carry seamlessly without skipping
    var logicalValue by remember { mutableIntStateOf(clampedValue) }

    fun applyValueTarget(newVal: Int) {
        val bounded = newVal.coerceIn(minState, maxState)
        if (bounded != logicalValue) {
            logicalValue = bounded
            onValueChangeState(bounded)
        }
        val nowMs = System.nanoTime() / 1_000_000L
        columns.forEachIndexed { place, col ->
            val factor = 10.0.pow(place).toInt()
            val targetCount = (bounded / factor).toFloat()
            val lastQueued = col.pendingUpdates.lastOrNull()?.second ?: col.target
            if (lastQueued != targetCount) {
                col.pendingUpdates.addLast((nowMs + place * staggerMs) to targetCount)
            }
        }
        startSpringLoop()
    }

    // Sync external value changes (e.g. preset click or min/max clamp)
    LaunchedEffect(clampedValue) {
        if (clampedValue != logicalValue) {
            logicalValue = clampedValue
        }
        val nowMs = System.nanoTime() / 1_000_000L
        columns.forEachIndexed { place, col ->
            val factor = 10.0.pow(place).toInt()
            val targetCount = (clampedValue / factor).toFloat()
            val lastQueued = col.pendingUpdates.lastOrNull()?.second ?: col.target
            if (lastQueued != targetCount) {
                col.pendingUpdates.addLast((nowMs + place * staggerMs) to targetCount)
            }
        }
        startSpringLoop()
    }

    val fadeMask = remember {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.20f to Color.Black,
            0.80f to Color.Black,
            1.0f to Color.Transparent
        )
    }

    val shape = RoundedCornerShape(cornerRadius)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(colors.surfaceGlassLight.copy(alpha = 0.55f))
                .border(1.dp, colors.glassBorderBrush, shape)
                .pointerInput(Unit) {
                    val velocityTracker = VelocityTracker()
                    var acc = 0f
                    var lastDragTime = 0L

                    detectVerticalDragGestures(
                        onDragStart = {
                            flingJob?.cancel()
                            flingJob = null
                            velocityTracker.resetTracking()
                            acc = 0f
                            lastDragTime = System.currentTimeMillis()
                            logicalValue = currentValueState
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            lastDragTime = System.currentTimeMillis()

                            // Dragging UP increases count, dragging DOWN decreases count
                            acc += -dragAmount
                            val steps = if (acc > 0f) floor(acc / stepPx).toInt() else ceil(acc / stepPx).toInt()
                            if (steps != 0) {
                                acc -= steps * stepPx
                                applyValueTarget(logicalValue + steps)
                            }
                        },
                        onDragEnd = {
                            val velPxPerSec = velocityTracker.calculateVelocity().y
                            val pausedBeforeRelease = System.currentTimeMillis() - lastDragTime > 90L
                            var frameVel = if (pausedBeforeRelease) 0f else (-velPxPerSec / 1000f) * 16.67f
                            if (abs(frameVel) >= 2f) {
                                var coastAcc = acc
                                flingJob = coroutineScope.launch {
                                    var prevNanos = 0L
                                    while (abs(frameVel) > 0.4f) {
                                        val shouldContinue = withFrameNanos { frameNanos ->
                                            val dt = if (prevNanos == 0L) {
                                                1f
                                            } else {
                                                ((frameNanos - prevNanos) / 1_000_000f / 16.67f).coerceIn(0.2f, 2.5f)
                                            }
                                            prevNanos = frameNanos
                                            coastAcc += frameVel * dt
                                            val steps = if (coastAcc > 0f) {
                                                floor(coastAcc / stepPx).toInt()
                                            } else {
                                                ceil(coastAcc / stepPx).toInt()
                                            }
                                            if (steps != 0) {
                                                coastAcc -= steps * stepPx
                                                val next = (logicalValue + steps).coerceIn(minState, maxState)
                                                if (next == logicalValue && (next == minState || next == maxState)) {
                                                    frameVel = 0f
                                                } else {
                                                    applyValueTarget(next)
                                                }
                                            }
                                            frameVel *= 0.94f.toDouble().pow(dt.toDouble()).toFloat()
                                            abs(frameVel) > 0.4f
                                        }
                                        if (!shouldContinue) break
                                    }
                                    flingJob = null
                                }
                            }
                        },
                        onDragCancel = {
                            acc = 0f
                        }
                    )
                }
                .padding(horizontal = 16.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .height(cellHeight)
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(brush = fadeMask, blendMode = BlendMode.DstIn)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                // Render highest decimal place on the left down to ones on the right
                for (place in (digits - 1) downTo 0) {
                    val colState = columns[place]
                    OdometerDigitStrip(
                        posProvider = { colState.pos },
                        cellHeight = cellHeight,
                        cellHeightPx = cellHeightPx,
                        textColor = colors.textPrimary
                    )
                }
            }
        }

        if (!label.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.sp,
                color = colors.textMuted
            )
        }
    }
}

@Composable
private fun OdometerDigitStrip(
    posProvider: () -> Float,
    cellHeight: Dp,
    cellHeightPx: Float,
    textColor: Color
) {
    val digitStyle = TextStyle(
        color = textColor,
        fontSize = 30.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
        textAlign = TextAlign.Center
    )

    // Strip of 0..9 + wrapping 0 behind a single-cell clipped window
    Box(
        modifier = Modifier
            .width(22.dp)
            .height(cellHeight)
            .clip(RoundedCornerShape(4.dp)),
        contentAlignment = Alignment.TopCenter
    ) {
        Layout(
            content = {
                for (i in 0..10) {
                    val d = i % 10
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(cellHeight),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = d.toString(),
                            style = digitStyle
                        )
                    }
                }
            }
        ) { measurables, constraints ->
            val cellH = cellHeightPx.roundToInt().coerceAtLeast(1)
            val itemConstraints = constraints.copy(minHeight = cellH, maxHeight = cellH)
            val placeables = measurables.map { it.measure(itemConstraints) }
            val width = placeables.maxOfOrNull { it.width } ?: constraints.minWidth

            layout(width, cellH) {
                val modPos = ((posProvider() % 10f) + 10f) % 10f
                val yOffset = (-modPos * cellH).roundToInt()
                var currentY = yOffset
                for (placeable in placeables) {
                    // Only place cells overlapping the visible window to avoid needless work
                    if (currentY + cellH >= -cellH && currentY <= cellH * 2) {
                        placeable.placeRelative(x = (width - placeable.width) / 2, y = currentY)
                    }
                    currentY += cellH
                }
            }
        }
    }
}
