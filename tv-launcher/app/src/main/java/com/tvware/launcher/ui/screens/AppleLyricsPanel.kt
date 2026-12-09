package com.tvware.launcher.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

private val AppleMainStyle = TextStyle(
    fontSize = 40.sp,
    fontWeight = FontWeight.SemiBold,
    lineHeight = 46.sp,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 2f), blurRadius = 6f),
)

private val AppleNextStyle = TextStyle(
    fontSize = 32.sp,
    fontWeight = FontWeight.SemiBold,
    lineHeight = 38.sp,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 2f), blurRadius = 6f),
)

private val AppleBackgroundStyle = TextStyle(
    fontSize = 26.sp,
    fontWeight = FontWeight.Medium,
    lineHeight = 32.sp,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 2f), blurRadius = 6f),
)

private val AppleParallelStyle = TextStyle(
    fontSize = 34.sp,
    fontWeight = FontWeight.Medium,
    lineHeight = 40.sp,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 2f), blurRadius = 6f),
)

private val FloatLift = 3.dp
private val GlowMinRadius = 4.dp
private val GlowMaxRadius = 12.dp
private val HorizontalInset = 12.dp
private val VerticalInset = 10.dp
private const val DimAlpha = 0.35f
private const val GlowMaxAlpha = 0.04f
private const val GlowCullThreshold = 0.001f
private const val ScaleMax = 0.08f
private const val RiseMs = 300L
private const val GlowFadeMs = 320L

private enum class AppleLineMode { CURRENT, NEXT, PAST }

private data class AppleLyricBlock(
    val primaryIndex: Int,
    val primary: LyricLine?,
    val backgrounds: List<LyricLine>,
    val parallel: LyricLine?,
    val next: LyricLine?,
)

private sealed interface AppleSlot {
    data class Waiting(val gap: LyricsIdleGap) : AppleSlot
    data class Lines(val block: AppleLyricBlock) : AppleSlot
}

@Composable
internal fun AppleLyricsPanel(
    lyrics: LyricsData,
    clock: LyricsPlaybackClock,
    isVisible: Boolean,
    modifier: Modifier = Modifier,
) {
    val primaryIndex = clock.lineIndex.intValue
    val backgroundIndices = clock.backgroundLines.value
    val parallelIndex = clock.parallelLineIndex.intValue
    val idleGap = clock.idleGap.value
    val nextIndex = idleGap?.nextIndex ?: clock.nextLineIndex.intValue
    val nextLine = lyrics.lines.getOrNull(nextIndex)

    val block = remember(lyrics, primaryIndex, backgroundIndices, parallelIndex, nextIndex) {
        AppleLyricBlock(
            primaryIndex = primaryIndex,
            primary = lyrics.lines.getOrNull(primaryIndex),
            backgrounds = backgroundIndices.mapNotNull { lyrics.lines.getOrNull(it) },
            parallel = lyrics.lines.getOrNull(parallelIndex),
            next = nextLine,
        )
    }
    val slot = when {
        idleGap != null -> AppleSlot.Waiting(idleGap)
        block.primary != null -> AppleSlot.Lines(block)
        else -> null
    }
    // Height of the outgoing current block, so the next line starts exactly
    // where it was before the swap and travels up into the main slot.
    val groupHeights = remember { mutableMapOf<Int, Int>() }
    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.roundToPx() }
    val mainRowHeight = with(density) { AppleMainStyle.lineHeight.toDp() + VerticalInset * 2 }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        Column(modifier = Modifier.fillMaxWidth()) {
            AnimatedContent(
                targetState = slot,
                contentKey = { current ->
                    when (current) {
                        is AppleSlot.Waiting -> "waiting"
                        is AppleSlot.Lines -> current.block.primaryIndex
                        null -> "empty"
                    }
                },
                transitionSpec = {
                    val from = initialState as? AppleSlot.Lines
                    val to = targetState as? AppleSlot.Lines
                    if (from != null && to != null) {
                        val distance = (groupHeights[from.block.primaryIndex] ?: 0) + gapPx
                        (fadeIn(tween(260, easing = FastOutSlowInEasing)) +
                            slideInVertically(tween(320, easing = FastOutSlowInEasing)) {
                                if (distance > 0) distance else it
                            })
                            .togetherWith(
                                fadeOut(tween(240, easing = FastOutSlowInEasing)) +
                                    slideOutVertically(tween(320, easing = FastOutSlowInEasing)) {
                                        if (distance > 0) -distance else -it
                                    },
                            )
                    } else {
                        fadeIn(tween(300, easing = FastOutSlowInEasing))
                            .togetherWith(fadeOut(tween(240, easing = FastOutSlowInEasing)))
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clipToBounds(),
                label = "appleLyricsBlock",
            ) { current ->
                when (current) {
                    is AppleSlot.Waiting -> Column(modifier = Modifier.fillMaxWidth()) {
                        AppleWaitingDots(
                            gap = current.gap,
                            positionMs = clock.positionMs,
                            height = mainRowHeight,
                        )
                        lyrics.lines.getOrNull(current.gap.nextIndex)?.let { next ->
                            AppleNextLine(next, clock.positionMs, widthPx)
                        }
                    }
                    is AppleSlot.Lines -> Column(modifier = Modifier.fillMaxWidth()) {
                        AppleCurrentBlock(
                            block = current.block,
                            positionMs = clock.positionMs,
                            widthPx = widthPx,
                            modifier = Modifier.onSizeChanged {
                                groupHeights[current.block.primaryIndex] = it.height
                            },
                        )
                        current.block.next?.let { next ->
                            AppleNextLine(next, clock.positionMs, widthPx)
                        }
                    }
                    null -> Unit
                }
            }
        }
    }
}

@Composable
private fun AppleNextLine(
    line: LyricLine,
    positionMs: LongState,
    widthPx: Float,
) {
    Spacer(Modifier.height(6.dp))
    AppleLyricLine(
        line = line,
        positionMs = positionMs,
        mode = AppleLineMode.NEXT,
        widthPx = widthPx,
        style = AppleNextStyle,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = 0.70f },
    )
}

@Composable
private fun AppleCurrentBlock(
    block: AppleLyricBlock,
    positionMs: LongState,
    widthPx: Float,
    modifier: Modifier = Modifier,
) {
    val primary = block.primary ?: return
    Column(modifier = modifier.fillMaxWidth()) {
        AppleLyricLine(
            line = primary,
            positionMs = positionMs,
            mode = AppleLineMode.CURRENT,
            widthPx = widthPx,
            style = AppleMainStyle,
            modifier = Modifier.fillMaxWidth(),
        )
        block.backgrounds.forEach { background ->
            Spacer(Modifier.height(2.dp))
            AppleLyricLine(
                line = background,
                positionMs = positionMs,
                mode = AppleLineMode.CURRENT,
                widthPx = widthPx,
                style = AppleBackgroundStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = 0.65f },
            )
        }
        block.parallel?.let { parallel ->
            Spacer(Modifier.height(4.dp))
            AppleLyricLine(
                line = parallel,
                positionMs = positionMs,
                mode = AppleLineMode.CURRENT,
                widthPx = widthPx,
                style = AppleParallelStyle,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = 0.82f },
            )
        }
    }
}

@Composable
private fun AppleWaitingDots(
    gap: LyricsIdleGap,
    positionMs: LongState,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val dotRadius = with(density) { 5.dp.toPx() }
    val dotStep = with(density) { 18.dp.toPx() }
    val startX = with(density) { (HorizontalInset + 5.dp).toPx() }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height),
    ) {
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
    mode: AppleLineMode,
    widthPx: Float,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val horizontalInsetPx = with(density) { HorizontalInset.toPx() }
    val verticalInsetPx = with(density) { VerticalInset.toPx() }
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
        layout.size.height.toDp() + VerticalInset * 2
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(rowHeight)
            .semantics { contentDescription = line.text },
    ) {
        val pos = positionMs.longValue
        val hasSyllables = ranges.isNotEmpty()
        val brightPath = Path()
        val dimPath = Path()
        val dimColor = LauncherColors.TextPrimary.copy(alpha = DimAlpha)
        val x0 = horizontalInsetPx
        val y0 = verticalInsetPx
        val floatLiftPx = FloatLift.toPx()
        val textOffset = Offset(x0, y0)
        val fullRect = Rect(0f, 0f, size.width, size.height)

        var activeIndex = -1
        var activeLineTop = 0f
        var activeLineBottom = 0f
        var activeSyllableStartX = 0f
        var activeSyllableEndX = 0f
        var activeSyllableProgress = 0f

        when {
            mode == AppleLineMode.PAST || (mode == AppleLineMode.CURRENT && !hasSyllables) ->
                brightPath.addRect(fullRect)

            mode == AppleLineMode.NEXT ->
                dimPath.addRect(fullRect)

            else -> {
                activeIndex = appleActiveSyllableIndex(line.syllables, pos)
                if (activeIndex < 0) {
                    dimPath.addRect(fullRect)
                } else {
                    val range = ranges[activeIndex]
                    val startX = layout.getHorizontalPosition(range.start, usePrimaryDirection = true)
                    val endX = layout.appleEndX(range.end)
                    val progress = appleSyllableProgress(line.syllables[activeIndex], pos)
                    val visualLine = layout.getLineForOffset(range.start)
                    activeSyllableStartX = startX
                    activeSyllableEndX = endX
                    activeSyllableProgress = progress
                    activeLineTop = layout.getLineTop(visualLine) + y0
                    activeLineBottom = layout.getLineBottom(visualLine) + y0
                    brightPath.addRect(Rect(0f, 0f, size.width, activeLineTop))
                    brightPath.addRect(Rect(x0, activeLineTop, x0 + startX, activeLineBottom))
                    dimPath.addRect(Rect(x0 + endX, activeLineTop, size.width, activeLineBottom))
                    dimPath.addRect(Rect(0f, activeLineBottom, size.width, size.height))
                }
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

        if (mode == AppleLineMode.CURRENT && activeIndex >= 0) {
            val syllable = line.syllables[activeIndex]
            val range = ranges[activeIndex]
            val startX = activeSyllableStartX
            val endX = activeSyllableEndX
            val durationMs = (syllable.endMs - syllable.startMs).coerceAtLeast(1L)
            val wipeX = lerp(startX, endX, activeSyllableProgress)
            val syllableWidth = (endX - startX).coerceAtLeast(1f)
            val durationFactor = ((durationMs - 350f) / 900f).coerceIn(0f, 1f)

            for (charIndex in range.start until range.end) {
                val charBox = layout.getBoundingBox(charIndex)
                if (charBox.width <= 0f || charBox.height <= 0f) continue
                val charLine = layout.getLineForOffset(charIndex)
                val baselineY = layout.getLineBaseline(charLine) + y0
                val startFraction = ((charBox.left - startX) / syllableWidth).coerceIn(0f, 1f)
                val endFraction = ((charBox.right - startX) / syllableWidth).coerceIn(0f, 1f)
                val charStart = syllable.startMs + (durationMs * startFraction).toLong()
                val charEnd = syllable.startMs + (durationMs * endFraction).toLong()
                val rise = smoothStep01((pos - charStart).toFloat() / RiseMs)
                val liftPx = floatLiftPx * rise
                val scale = 1f + ScaleMax * durationFactor * rise
                val glowFade = 1f - smoothStep01((pos - charEnd).toFloat() / GlowFadeMs)
                val glowAlpha = GlowMaxAlpha * durationFactor * rise * glowFade
                val charCenterX = x0 + charBox.center.x
                val charCenterY = y0 + charBox.center.y

                if (glowAlpha > GlowCullThreshold) {
                    val radius = lerp(GlowMinRadius.toPx(), GlowMaxRadius.toPx(), durationFactor)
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
                        charBox.right <= wipeX -> clipRect(left, top, right, bottom) {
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

private fun smoothStep01(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun TextLayoutResult.appleEndX(endChar: Int): Float {
    val offset = (endChar - 1).coerceIn(0, layoutInput.text.length - 1)
    return getBoundingBox(offset).right
}
