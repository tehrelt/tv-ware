package com.tvware.launcher.ui.screens

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.tvware.launcher.data.LyricLine
import com.tvware.launcher.data.LyricsData
import com.tvware.launcher.data.LyricsIdleGap
import com.tvware.launcher.ui.theme.LauncherColors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sqrt

private val AppleMainStyle = TextStyle(
    fontSize = 40.sp,
    fontWeight = FontWeight.SemiBold,
    lineHeight = 46.sp,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 2f), blurRadius = 6f),
)

private val AppleBackgroundStyle = TextStyle(
    fontSize = 26.sp,
    fontWeight = FontWeight.Medium,
    lineHeight = 32.sp,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 2f), blurRadius = 6f),
)

private val FloatLift = 3.dp
private val GlowMinRadius = 4.dp
private val GlowMaxRadius = 12.dp
private val HorizontalInset = 12.dp
private val VerticalInset = 10.dp
private val BackgroundInset = 4.dp
private val RowGap = 20.dp
private const val ActiveAnchorFraction = 0.35f
private const val WindowRadius = 3
private const val StaggerMs = 35
private const val MaxStaggerMs = 140
private const val VisualTransitionMs = 420
private const val IdleRevealDelayMs = 600
private const val DampingRatio = 0.92f
private const val DimAlpha = 0.35f
private const val GlowMaxAlpha = 0.04f
private const val SustainGlowRampMs = 600f
private const val SustainGlowBoost = 1.8f
private const val SustainGlowRadiusBoost = 0.4f
private const val GlowCullThreshold = 0.001f
private const val ScaleMax = 0.08f
private const val RiseMs = 500L
private const val GlowFadeMs = 320L
private const val SettleDistancePx = 0.35f
private const val SettleVelocityPx = 1.5f
private const val MinSpringStiffness = 120f
private const val MaxSpringStiffness = 180f

internal data class AppleLyricRow(
    val id: Int,
    val primary: LyricLine,
    val backgrounds: List<LyricLine>,
)

internal data class AppleLineVisuals(
    val alpha: Float,
    val scale: Float,
    val blurDp: Float,
)

internal enum class AppleLineRender { ANIMATED, STATIC_BRIGHT, STATIC_DIM }

internal fun buildAppleLyricRows(lines: List<LyricLine>): List<AppleLyricRow> {
    if (lines.isEmpty()) return emptyList()
    val rows = ArrayList<AppleLyricRow>(lines.size)
    lines.forEachIndexed { index, line ->
        if (line.isBackground) {
            val last = rows.lastOrNull() ?: return@forEachIndexed
            rows[rows.lastIndex] = last.copy(backgrounds = last.backgrounds + line)
        } else {
            rows += AppleLyricRow(id = index, primary = line, backgrounds = emptyList())
        }
    }
    return rows
}

internal fun appleLineVisuals(distance: Int): AppleLineVisuals =
    when (distance.coerceAtLeast(0)) {
        0 -> AppleLineVisuals(alpha = 1f, scale = 1f, blurDp = 0f)
        1 -> AppleLineVisuals(alpha = 0.82f, scale = 0.985f, blurDp = 0f)
        2 -> AppleLineVisuals(alpha = 0.55f, scale = 0.975f, blurDp = 0f)
        3 -> AppleLineVisuals(alpha = 0.32f, scale = 0.97f, blurDp = 2.5f)
        else -> AppleLineVisuals(alpha = 0.15f, scale = 0.97f, blurDp = 3f)
    }

internal fun appleStaggerDelayMs(order: Int): Int =
    (order.coerceAtLeast(0) * StaggerMs).coerceAtMost(MaxStaggerMs)

internal fun appleSpringStiffness(intervalMs: Long): Float {
    val interval = intervalMs.coerceAtLeast(1L).toFloat()
    return (210f - interval / 40f).coerceIn(MinSpringStiffness, MaxSpringStiffness)
}

internal fun appleSpringStep(
    position: Float,
    velocity: Float,
    target: Float,
    stiffness: Float,
    dtSec: Float,
): Pair<Float, Float> {
    val damping = 2f * sqrt(stiffness) * DampingRatio
    val acceleration = stiffness * (target - position) - damping * velocity
    val nextVelocity = velocity + acceleration * dtSec
    return (position + nextVelocity * dtSec) to nextVelocity
}

@Composable
internal fun AppleLyricsPanel(
    lyrics: LyricsData,
    clock: LyricsPlaybackClock,
    isVisible: Boolean,
    modifier: Modifier = Modifier,
) {
    val rows = remember(lyrics) { buildAppleLyricRows(lyrics.lines) }
    if (rows.isEmpty()) return

    val activeLineIndex = clock.lineIndex.intValue
    val activeRowIndex = rows.indexOfFirst { it.id == activeLineIndex }.takeIf { it >= 0 } ?: 0
    val idleGap = clock.idleGap.value
    val density = LocalDensity.current
    val rowGapPx = with(density) { RowGap.roundToPx() }
    val estimatedPrimaryPx = with(density) {
        AppleMainStyle.lineHeight.toDp().toPx() + VerticalInset.toPx() * 2f
    }
    val estimatedBackgroundPx = with(density) {
        AppleBackgroundStyle.lineHeight.toDp().toPx() +
            VerticalInset.toPx() * 2f +
            2.dp.toPx()
    }
    val rowHeights = remember(lyrics) { mutableStateMapOf<Int, Int>() }
    val primaryHeights = remember(lyrics) { mutableStateMapOf<Int, Int>() }

    fun estimatedRowHeight(row: AppleLyricRow): Float =
        estimatedPrimaryPx + row.backgrounds.size * estimatedBackgroundPx

    fun rowHeight(index: Int): Float =
        rowHeights[rows[index].id]?.toFloat() ?: estimatedRowHeight(rows[index])

    val lastActiveRow = remember(lyrics) { mutableIntStateOf(activeRowIndex) }
    val activeDelta = activeRowIndex - lastActiveRow.intValue
    val instant = activeDelta > 1 || activeDelta < -1
    val movingUp = activeDelta > 0
    LaunchedEffect(activeRowIndex) { lastActiveRow.intValue = activeRowIndex }
    // Freeze the transition mode for this active row: resetting lastActiveRow
    // must not reorder the stagger or restart snaps mid-flight.
    val snapForActive = remember(activeRowIndex) { instant }
    val staggerFromTop = remember(activeRowIndex) { movingUp || activeDelta == 0 }
    val initialGap = idleGap != null && activeLineIndex < 0

    val visibleStart = if (initialGap) {
        0
    } else {
        (activeRowIndex - WindowRadius).coerceAtLeast(0)
    }
    val visibleEnd = if (initialGap) {
        WindowRadius.coerceAtMost(rows.lastIndex)
    } else {
        (activeRowIndex + WindowRadius).coerceAtMost(rows.lastIndex)
    }
    val activeRow = rows[activeRowIndex]
    val activePrimaryHeight = primaryHeights[activeRow.id]?.toFloat() ?: estimatedPrimaryPx
    val activeRowHeight = rowHeights[activeRow.id]?.toFloat() ?: estimatedRowHeight(activeRow)
    val enterDirection = remember(activeRowIndex) { activeDelta.coerceIn(-1, 1) }
    val enterShiftPx = if (snapForActive || enterDirection == 0) {
        0f
    } else if (enterDirection > 0 && activeRowIndex > 0) {
        rowGapPx + rowHeight(activeRowIndex - 1)
    } else if (enterDirection < 0) {
        rowGapPx + rowHeight(activeRowIndex)
    } else {
        0f
    }
    val enterOffsetY = if (enterDirection > 0) enterShiftPx else -enterShiftPx
    val idleActive = !initialGap && idleGap != null && activeRow.primary.endMs <= idleGap.startMs
    val idleShiftPx = if (idleActive) activeRowHeight + rowGapPx else 0f
    val phraseIntervalMs = if (activeRowIndex > 0) {
        activeRow.primary.startMs - rows[activeRowIndex - 1].primary.startMs
    } else {
        activeRow.primary.endMs - activeRow.primary.startMs
    }
    val stiffness = appleSpringStiffness(phraseIntervalMs)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds(),
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val containerHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(0f)
        val anchorCenterY = containerHeightPx * ActiveAnchorFraction
        val activeTop = anchorCenterY - activePrimaryHeight / 2f
        val dotsAnchorHeight = if (initialGap) estimatedPrimaryPx else activePrimaryHeight
        val dotsAnchorTop = anchorCenterY - dotsAnchorHeight / 2f

        val targets = HashMap<Int, Float>(visibleEnd - visibleStart + 1)
        if (initialGap) {
            var nextTop = dotsAnchorTop + dotsAnchorHeight + rowGapPx
            for (index in visibleStart..visibleEnd) {
                targets[index] = nextTop
                nextTop += rowHeight(index) + rowGapPx
            }
        } else {
            var y = activeTop
            for (index in activeRowIndex downTo visibleStart) {
                if (index != activeRowIndex) {
                    y -= rowGapPx + rowHeight(index)
                }
                targets[index] = if (idleActive) y - idleShiftPx else y
            }
            y = activeTop + activeRowHeight
            for (index in activeRowIndex + 1..visibleEnd) {
                y += rowGapPx
                targets[index] = y
                y += rowHeight(index)
            }
        }

        for (index in visibleStart..visibleEnd) {
            val row = rows[index]
            val distance = if (initialGap) index + 1 else abs(index - activeRowIndex)
            val visuals = appleLineVisuals(distance)
            val order = if (staggerFromTop) index - visibleStart else visibleEnd - index
            val delayMs = if (idleActive || !snapForActive) {
                appleStaggerDelayMs(order)
            } else {
                0
            }
            val instant = if (idleActive) false else snapForActive
            val render = if (initialGap) {
                AppleLineRender.STATIC_DIM
            } else {
                when {
                    index == activeRowIndex -> AppleLineRender.ANIMATED
                    index < activeRowIndex -> AppleLineRender.STATIC_BRIGHT
                    else -> AppleLineRender.STATIC_DIM
                }
            }
            key(row.id) {
                AppleLyricRow(
                    row = row,
                    positionMs = clock.positionMs,
                    widthPx = widthPx,
                    targetY = targets.getValue(index),
                    delayMs = delayMs,
                    stiffness = stiffness,
                    instant = instant,
                    enterOffsetY = enterOffsetY,
                    visuals = visuals,
                    render = render,
                    isVisible = isVisible,
                    onRowSize = { rowHeights[row.id] = it },
                    onPrimarySize = { primaryHeights[row.id] = it },
                )
            }
        }

        val idleDotsGap = if (initialGap || idleActive) idleGap else null
        val lastIdleGap = remember(lyrics) { mutableStateOf<LyricsIdleGap?>(null) }
        LaunchedEffect(idleDotsGap) {
            if (idleDotsGap != null) lastIdleGap.value = idleDotsGap
        }
        val dotsTop = remember { mutableFloatStateOf(0f) }
        val dotsHeight = remember { mutableFloatStateOf(0f) }
        LaunchedEffect(idleDotsGap) {
            if (idleDotsGap != null) {
                dotsTop.floatValue = dotsAnchorTop
                dotsHeight.floatValue = dotsAnchorHeight
            }
        }
        val dotsAlpha = animateFloatAsState(
            targetValue = if (idleDotsGap != null) 1f else 0f,
            animationSpec = if (idleDotsGap != null) {
                tween(
                    durationMillis = 300,
                    delayMillis = IdleRevealDelayMs,
                    easing = FastOutSlowInEasing,
                )
            } else {
                tween(durationMillis = 200, easing = FastOutSlowInEasing)
            },
            label = "appleIdleDots",
        )
        val dotsGap = lastIdleGap.value
        if (dotsGap != null) {
            AppleWaitingDots(
                gap = dotsGap,
                positionMs = clock.positionMs,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(with(density) { dotsHeight.floatValue.toDp() })
                    .graphicsLayer {
                        translationY = dotsTop.floatValue
                        alpha = dotsAlpha.value
                    },
            )
        }
    }
}

internal fun appleLineTailEndMs(line: LyricLine): Long =
    if (line.syllables.isEmpty()) {
        line.endMs
    } else {
        maxOf(line.endMs, line.syllables.maxOf { it.endMs }) + RiseMs
    }

internal fun appleLineTailActive(tailEndMs: Long, positionMs: Long): Boolean =
    positionMs <= tailEndMs

internal fun appleLineStartMs(line: LyricLine): Long =
    if (line.syllables.isEmpty()) line.startMs else minOf(line.startMs, line.syllables.minOf { it.startMs })

internal fun appleLineStarted(startMs: Long, positionMs: Long): Boolean =
    positionMs >= startMs

internal fun appleEffectiveRender(render: AppleLineRender, animating: Boolean): AppleLineRender =
    if (render != AppleLineRender.ANIMATED && animating) AppleLineRender.ANIMATED else render

@Composable
private fun AppleLyricRow(
    row: AppleLyricRow,
    positionMs: LongState,
    widthPx: Float,
    targetY: Float,
    delayMs: Int,
    stiffness: Float,
    instant: Boolean,
    enterOffsetY: Float,
    visuals: AppleLineVisuals,
    render: AppleLineRender,
    isVisible: Boolean,
    onRowSize: (Int) -> Unit,
    onPrimarySize: (Int) -> Unit,
) {
    val motion = remember(row.id) { AppleRowMotion(targetY + enterOffsetY) }
    val tailEndMs = remember(row) {
        (listOf(row.primary) + row.backgrounds).maxOf { appleLineTailEndMs(it) }
    }
    val startMs = remember(row) {
        (listOf(row.primary) + row.backgrounds).minOf { appleLineStartMs(it) }
    }
    val animatingOverride = remember(row.id) { mutableStateOf(false) }
    LaunchedEffect(targetY, instant) {
        motion.request(targetY = targetY, stiffness = stiffness, delayMs = delayMs, instant = instant)
    }
    LaunchedEffect(motion, isVisible, render, tailEndMs, startMs) {
        if (!isVisible) return@LaunchedEffect
        when (render) {
            AppleLineRender.ANIMATED -> animatingOverride.value = true
            AppleLineRender.STATIC_DIM -> animatingOverride.value = false
            AppleLineRender.STATIC_BRIGHT -> Unit
        }
        var lastNanos = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dtSec = ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            lastNanos = now
            if (dtSec > 0f) motion.advance(now, dtSec)
            when (render) {
                AppleLineRender.STATIC_BRIGHT -> {
                    val tail = appleLineTailActive(tailEndMs, positionMs.longValue)
                    if (tail != animatingOverride.value) animatingOverride.value = tail
                }
                AppleLineRender.STATIC_DIM -> {
                    val started = appleLineStarted(startMs, positionMs.longValue)
                    if (started != animatingOverride.value) animatingOverride.value = started
                }
                AppleLineRender.ANIMATED -> Unit
            }
        }
    }

    val visualSpec: AnimationSpec<Float> = if (instant) {
        snap()
    } else {
        tween(
            durationMillis = VisualTransitionMs,
            delayMillis = delayMs,
            easing = FastOutSlowInEasing,
        )
    }
    val alphaState = animateFloatAsState(
        targetValue = visuals.alpha,
        animationSpec = visualSpec,
        label = "appleRowAlpha",
    )
    val scaleState = animateFloatAsState(
        targetValue = visuals.scale,
        animationSpec = visualSpec,
        label = "appleRowScale",
    )

    val effectiveRender = appleEffectiveRender(render, animatingOverride.value)

    val blurModifier = if (visuals.blurDp > 0f) {
        Modifier.blur(visuals.blurDp.dp)
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { onRowSize(it.height) }
            .graphicsLayer {
                translationY = motion.position.floatValue
                alpha = alphaState.value
                scaleX = scaleState.value
                scaleY = scaleState.value
                transformOrigin = TransformOrigin(0.5f, 0.5f)
            }
            .then(blurModifier),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { onPrimarySize(it.height) },
        ) {
            AppleLyricLine(
                line = row.primary,
                positionMs = positionMs,
                widthPx = widthPx,
                style = AppleMainStyle,
                render = effectiveRender,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        row.backgrounds.forEach { background ->
            AppleLyricLine(
                line = background,
                positionMs = positionMs,
                widthPx = widthPx,
                style = AppleBackgroundStyle,
                render = effectiveRender,
                verticalInset = BackgroundInset,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = 0.65f },
            )
        }
    }
}

private class AppleRowMotion(initial: Float) {
    val position = mutableFloatStateOf(initial)
    private var velocity = 0f
    private var target = initial
    private var stiffness = 150f
    private var pendingTarget: Float? = null
    private var pendingStiffness = 150f
    private var pendingAtNanos = 0L

    fun request(targetY: Float, stiffness: Float, delayMs: Int, instant: Boolean) {
        if (instant) {
            pendingTarget = null
            this.target = targetY
            velocity = 0f
            if (position.floatValue != targetY) position.floatValue = targetY
            return
        }
        val pending = pendingTarget
        if (pending == null && targetY == this.target && abs(velocity) < SettleVelocityPx) return
        if (pending != null && pending == targetY) return
        pendingTarget = targetY
        pendingStiffness = stiffness
        pendingAtNanos = System.nanoTime() + delayMs * 1_000_000L
    }

    fun advance(nowNanos: Long, dtSec: Float) {
        val pending = pendingTarget
        if (pending != null && nowNanos >= pendingAtNanos) {
            target = pending
            stiffness = pendingStiffness
            pendingTarget = null
        }
        val current = position.floatValue
        val distance = target - current
        if (pendingTarget == null &&
            abs(distance) < SettleDistancePx &&
            abs(velocity) < SettleVelocityPx
        ) {
            if (current != target) position.floatValue = target
            velocity = 0f
            return
        }
        val (next, nextVelocity) = appleSpringStep(
            position = current,
            velocity = velocity,
            target = target,
            stiffness = stiffness,
            dtSec = dtSec,
        )
        velocity = nextVelocity
        position.floatValue = next
    }
}

@Composable
private fun AppleWaitingDots(
    gap: LyricsIdleGap,
    positionMs: LongState,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val dotRadius = with(density) { 5.dp.toPx() }
    val dotStep = with(density) { 18.dp.toPx() }
    val startX = with(density) { (HorizontalInset + 5.dp).toPx() }
    Canvas(modifier = modifier) {
        val span = (gap.endMs - gap.startMs).coerceAtLeast(1L)
        val progress = ((positionMs.longValue - gap.startMs).toFloat() / span).coerceIn(0f, 1f)
        val y = size.height / 2f
        repeat(3) { index ->
            val dotProgress = ((progress - index / 3f) * 3f).coerceIn(0f, 1f)
            val radius = dotRadius * (0.85f + 0.25f * dotProgress)
            drawCircle(
                color = LauncherColors.TextPrimary.copy(alpha = 0.22f + 0.78f * dotProgress),
                radius = radius,
                center = Offset(startX + index * dotStep, y),
            )
        }
    }
}

@Composable
private fun AppleLyricLine(
    line: LyricLine,
    positionMs: LongState,
    widthPx: Float,
    style: TextStyle,
    render: AppleLineRender = AppleLineRender.ANIMATED,
    verticalInset: Dp = VerticalInset,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val horizontalInsetPx = with(density) { HorizontalInset.toPx() }
    val verticalInsetPx = with(density) { verticalInset.toPx() }
    val textWidthPx = (widthPx - horizontalInsetPx * 2f).coerceAtLeast(1f)
    val layout = remember(line.text, textWidthPx, line.isOppositeAligned, density, style) {
        val width = textWidthPx.toInt().coerceAtLeast(1)
        measurer.measure(
            text = AnnotatedString(line.text),
            style = style.copy(
                textAlign = if (line.isOppositeAligned) TextAlign.End else TextAlign.Start,
            ),
            constraints = Constraints(minWidth = width, maxWidth = width),
        )
    }
    val ranges = remember(line.text, line.syllables) {
        appleSyllableCharRanges(line.syllables, line.text)
    }
    val rowHeight = with(density) {
        layout.size.height.toDp() + verticalInset * 2
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(rowHeight)
            .semantics { contentDescription = line.text },
    ) {
        val hasSyllables = ranges.isNotEmpty()
        val brightPath = Path()
        val dimPath = Path()
        val dimColor = LauncherColors.TextPrimary.copy(alpha = DimAlpha)
        val x0 = horizontalInsetPx
        val y0 = verticalInsetPx
        val floatLiftPx = FloatLift.toPx()
        val textOffset = Offset(x0, y0)
        val fullRect = Rect(0f, 0f, size.width, size.height)

        if (render != AppleLineRender.ANIMATED) {
            if (render == AppleLineRender.STATIC_BRIGHT) {
                withTransform({ translate(left = 0f, top = -floatLiftPx) }) {
                    drawText(layout, color = LauncherColors.TextPrimary, topLeft = textOffset)
                }
            } else {
                drawText(layout, color = dimColor, topLeft = textOffset)
            }
            return@Canvas
        }

        val pos = positionMs.longValue

        var activeIndex = -1
        var activeVisualLine = 0
        var activeLineTop = 0f
        var activeLineBottom = 0f
        var activeSyllableStartX = 0f
        var activeSyllableEndX = 0f
        var activeSyllableProgress = 0f
        var activeRange = AppleCharRange(0, 0)
        var animSyllable = 0

        fun charTiming(syllableIndex: Int, charIndex: Int): Pair<Long, Long> {
            val syllable = line.syllables[syllableIndex]
            val range = ranges[syllableIndex]
            val startX = layout.getHorizontalPosition(range.start, usePrimaryDirection = true)
            val endX = layout.appleEndX(range.end)
            val width = (endX - startX).coerceAtLeast(1f)
            val durationMs = (syllable.endMs - syllable.startMs).coerceAtLeast(1L)
            val box = layout.getBoundingBox(charIndex)
            val startFraction = ((box.left - startX) / width).coerceIn(0f, 1f)
            val endFraction = ((box.right - startX) / width).coerceIn(0f, 1f)
            return syllable.startMs + (durationMs * startFraction).toLong() to
                syllable.startMs + (durationMs * endFraction).toLong()
        }

        fun syllableAnimationEnd(syllableIndex: Int): Long {
            val range = ranges[syllableIndex]
            if (range.end <= range.start) return 0L
            val (charStart, charEnd) = charTiming(syllableIndex, range.end - 1)
            return maxOf(charStart + RiseMs, charEnd + GlowFadeMs)
        }

        if (!hasSyllables) {
            if (pos >= line.startMs) {
                brightPath.addRect(fullRect)
            } else {
                dimPath.addRect(fullRect)
            }
        } else {
            activeIndex = appleActiveSyllableIndex(line.syllables, pos)
            if (activeIndex < 0) {
                dimPath.addRect(fullRect)
            } else {
                activeRange = ranges[activeIndex]
                val startX = layout.getHorizontalPosition(activeRange.start, usePrimaryDirection = true)
                val endX = layout.appleEndX(activeRange.end)
                activeSyllableStartX = startX
                activeSyllableEndX = endX
                activeSyllableProgress = appleSyllableProgress(line.syllables[activeIndex], pos)
                activeVisualLine = layout.getLineForOffset(activeRange.start)
                activeLineTop = layout.getLineTop(activeVisualLine) + y0
                activeLineBottom = layout.getLineBottom(activeVisualLine) + y0

                // A char keeps rising after its syllable ends; start drawing
                // per-char from the earliest syllable whose tail is still animating.
                animSyllable = activeIndex
                while (animSyllable > 0 && pos < syllableAnimationEnd(animSyllable - 1)) {
                    animSyllable--
                }
                val animStartChar = ranges[animSyllable].start
                val animLine = layout.getLineForOffset(animStartChar)
                val animLineTop = layout.getLineTop(animLine) + y0
                val animLineBottom = layout.getLineBottom(animLine) + y0
                val animCharLeft = layout.getBoundingBox(animStartChar).left

                brightPath.addRect(Rect(0f, 0f, size.width, animLineTop))
                brightPath.addRect(
                    Rect(x0, animLineTop, x0 + animCharLeft, animLineBottom),
                )
                dimPath.addRect(Rect(x0 + endX, activeLineTop, size.width, activeLineBottom))
                dimPath.addRect(Rect(0f, activeLineBottom, size.width, size.height))
            }
        }

        withTransform({ translate(left = 0f, top = -floatLiftPx) }) {
            clipPath(brightPath) {
                drawText(layout, color = LauncherColors.TextPrimary, topLeft = textOffset)
            }
        }
        clipPath(dimPath) {
            drawText(layout, color = dimColor, topLeft = textOffset)
        }

        if (activeIndex >= 0) {
            val wipeX = lerp(activeSyllableStartX, activeSyllableEndX, activeSyllableProgress)

            var syllableIndex = animSyllable
            var syllableRange = ranges[syllableIndex]
            var syllable = line.syllables[syllableIndex]
            var startX = layout.getHorizontalPosition(syllableRange.start, usePrimaryDirection = true)
            var endX = layout.appleEndX(syllableRange.end)
            var syllableWidth = (endX - startX).coerceAtLeast(1f)
            var durationMs = (syllable.endMs - syllable.startMs).coerceAtLeast(1L)
            var durationFactor = ((durationMs - 350f) / 900f).coerceIn(0f, 1f)

            for (charIndex in ranges[animSyllable].start until activeRange.end) {
                if (charIndex >= syllableRange.end) {
                    syllableIndex++
                    syllableRange = ranges[syllableIndex]
                    syllable = line.syllables[syllableIndex]
                    startX = layout.getHorizontalPosition(syllableRange.start, usePrimaryDirection = true)
                    endX = layout.appleEndX(syllableRange.end)
                    syllableWidth = (endX - startX).coerceAtLeast(1f)
                    durationMs = (syllable.endMs - syllable.startMs).coerceAtLeast(1L)
                    durationFactor = ((durationMs - 350f) / 900f).coerceIn(0f, 1f)
                }
                val charBox = layout.getBoundingBox(charIndex)
                if (charBox.width <= 0f || charBox.height <= 0f) continue
                val charLine = layout.getLineForOffset(charIndex)
                val baselineY = layout.getLineBaseline(charLine) + y0
                val startFraction = ((charBox.left - startX) / syllableWidth).coerceIn(0f, 1f)
                val endFraction = ((charBox.right - startX) / syllableWidth).coerceIn(0f, 1f)
                val charStart = syllable.startMs + (durationMs * startFraction).toLong()
                val charEnd = syllable.startMs + (durationMs * endFraction).toLong()
                val rise = smoothStep01((pos - charStart).toFloat() / RiseMs)
                val settle = smoothStep01((pos - charEnd).toFloat() / GlowFadeMs)
                val glowSettle = smoothStep01((pos - syllable.endMs).toFloat() / GlowFadeMs)
                val liftPx = floatLiftPx * rise
                val scale = 1f + ScaleMax * durationFactor * rise * (1f - settle)
                // Held syllables keep glowing stronger; at the first moment
                // sustain is 0, so the old glow is the floor. Glow itself fades
                // with the syllable, letting a sustained note build up.
                val sustain = appleSustainFraction(pos - syllable.startMs)
                val glowAlpha = GlowMaxAlpha * durationFactor * rise * (1f - glowSettle) *
                    (1f + SustainGlowBoost * sustain)
                val charCenterX = x0 + charBox.center.x
                val charCenterY = y0 + charBox.center.y
                val isPastLine = charLine < activeVisualLine

                if (glowAlpha > GlowCullThreshold) {
                    val radius = lerp(GlowMinRadius.toPx(), GlowMaxRadius.toPx(), durationFactor) *
                        (1f + SustainGlowRadiusBoost * sustain)
                    val center = Offset(charCenterX, charCenterY - liftPx)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to Color.White.copy(alpha = glowAlpha),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                }

                withTransform({
                    translate(left = 0f, top = -liftPx)
                    scale(
                        scaleX = scale,
                        scaleY = scale,
                        pivot = Offset(charCenterX, baselineY),
                    )
                }) {
                    val left = x0 + charBox.left
                    val top = y0 + charBox.top
                    val right = x0 + charBox.right
                    val bottom = y0 + charBox.bottom
                    val wipe = x0 + wipeX
                    when {
                        isPastLine || charBox.right <= wipeX -> clipRect(left, top, right, bottom) {
                            drawText(layout, color = LauncherColors.TextPrimary, topLeft = textOffset)
                        }

                        charBox.left >= wipeX -> clipRect(left, top, right, bottom) {
                            drawText(layout, color = dimColor, topLeft = textOffset)
                        }

                        else -> {
                            // Dim underlay, then the bright glyph with a soft
                            // horizontal mask at the wipe edge.
                            clipRect(left, top, right, bottom) {
                                drawText(layout, color = dimColor, topLeft = textOffset)
                            }
                            drawIntoCanvas { canvas ->
                                val bounds = Rect(left, top, right, bottom)
                                canvas.saveLayer(bounds, Paint())
                                clipRect(left, top, right, bottom) {
                                    drawText(
                                        layout,
                                        color = LauncherColors.TextPrimary,
                                        topLeft = textOffset,
                                    )
                                }
                                val feather = (charBox.width * 0.3f)
                                    .coerceIn(4.dp.toPx(), 14.dp.toPx())
                                drawRect(
                                    brush = Brush.horizontalGradient(
                                        0f to Color.White,
                                        1f to Color.Transparent,
                                        startX = wipe - feather,
                                        endX = wipe + feather,
                                    ),
                                    topLeft = Offset(left, top),
                                    size = Size(right - left, bottom - top),
                                    blendMode = BlendMode.DstIn,
                                )
                                canvas.restore()
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun appleSustainFraction(heldMs: Long): Float =
    smoothStep01(heldMs.toFloat() / SustainGlowRampMs)

private fun smoothStep01(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun TextLayoutResult.appleEndX(endChar: Int): Float {
    val offset = (endChar - 1).coerceIn(0, layoutInput.text.length - 1)
    return getBoundingBox(offset).right
}
