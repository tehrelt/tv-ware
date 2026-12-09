package com.tvware.launcher.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.tvware.launcher.data.LyricLine
import com.tvware.launcher.data.LyricsData
import com.tvware.launcher.ui.theme.LauncherColors
import kotlin.math.abs

private val AppleLineStyle = TextStyle(
    fontSize = 40.sp,
    fontWeight = FontWeight.SemiBold,
    lineHeight = 46.sp,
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
private const val FloatRise = 0.25f
private const val FloatFallStart = 0.65f

private enum class AppleLineMode { CURRENT, NEXT, PAST }

@Composable
internal fun AppleLyricsPanel(
    lyrics: LyricsData,
    clock: LyricsPlaybackClock,
    isVisible: Boolean,
    modifier: Modifier = Modifier,
) {
    val slotHeight = 128.dp
    val viewport = slotHeight * 2
    val listState = rememberLazyListState()
    val displayIndex = clock.lineIndex.intValue.coerceAtLeast(0)
    val parallelIndex = clock.parallelLineIndex.intValue
    val density = LocalDensity.current
    val slotHeightPx = remember(density) { with(density) { slotHeight.toPx() } }

    var isFirstScroll by remember(lyrics.trackId) { mutableStateOf(true) }

    LaunchedEffect(clock.lineIndex.intValue, lyrics.trackId, lyrics.lines.size) {
        if (lyrics.lines.isEmpty()) return@LaunchedEffect
        val target = displayIndex.coerceAtMost(lyrics.lines.lastIndex)
        if (isFirstScroll) {
            isFirstScroll = false
            listState.scrollToItem(target)
            return@LaunchedEffect
        }
        val current = listState.firstVisibleItemIndex
        if (target == current && listState.firstVisibleItemScrollOffset == 0) return@LaunchedEffect
        val delta = target - current
        // Only animate from a stable position; an interrupted handoff would leave a sub-slot offset.
        if (abs(delta) == 1 && listState.firstVisibleItemScrollOffset == 0) {
            listState.animateScrollBy(
                value = delta * slotHeightPx,
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
            )
        } else {
            listState.scrollToItem(target)
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        LazyColumn(
            state = listState,
            userScrollEnabled = false,
            // Bottom padding lets the last line reach the top slot.
            contentPadding = PaddingValues(bottom = slotHeight),
            modifier = Modifier
                .fillMaxWidth()
                .height(viewport)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    if (size.height <= 0f) return@drawWithContent
                    // Short fade: the current line starts 10dp into the slot and must not be faded.
                    val topFade = (6.dp.toPx() / size.height).coerceIn(0f, 0.5f)
                    val bottomFade = (16.dp.toPx() / size.height).coerceIn(0f, 0.5f)
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            topFade to Color.Black,
                            (1f - bottomFade) to Color.Black,
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
        ) {
            itemsIndexed(
                items = lyrics.lines,
                key = { index, line -> "${lyrics.trackId}_${index}_${line.startMs}" },
            ) { index, line ->
                val isPrimary = index == displayIndex
                val isParallel = index == parallelIndex
                val isPast = index < displayIndex
                val isCurrent = isPrimary || isParallel
                val mode = when {
                    isCurrent -> AppleLineMode.CURRENT
                    isPast -> AppleLineMode.PAST
                    else -> AppleLineMode.NEXT
                }
                val scale by animateFloatAsState(
                    targetValue = when {
                        isPast || isPrimary -> 1f
                        isParallel -> if (line.isBackground) 0.86f else 0.92f
                        else -> 0.82f
                    },
                    animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                    label = "appleLineScale",
                )
                val lineAlpha by animateFloatAsState(
                    targetValue = when {
                        isPast || isPrimary -> 1f
                        isParallel -> if (line.isBackground) 0.70f else 0.82f
                        else -> 0.85f
                    },
                    animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                    label = "appleLineAlpha",
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(slotHeight),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    AppleLyricLine(
                        line = line,
                        positionMs = clock.positionMs,
                        mode = mode,
                        widthPx = widthPx,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                alpha = lineAlpha
                                transformOrigin = TransformOrigin(0f, 1f)
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppleLyricLine(
    line: LyricLine,
    positionMs: LongState,
    mode: AppleLineMode,
    widthPx: Float,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val horizontalInsetPx = with(density) { HorizontalInset.toPx() }
    val verticalInsetPx = with(density) { VerticalInset.toPx() }
    val textWidthPx = (widthPx - horizontalInsetPx * 2f).coerceAtLeast(1f)
    val layout = remember(line.text, textWidthPx, line.isOppositeAligned, density) {
        val width = textWidthPx.toInt().coerceAtLeast(1)
        measurer.measure(
            text = AnnotatedString(line.text),
            style = AppleLineStyle.copy(
                textAlign = if (line.isOppositeAligned) TextAlign.End else TextAlign.Start,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            constraints = Constraints(minWidth = width, maxWidth = width),
        )
    }
    val ranges = remember(line.text, line.syllables) {
        appleSyllableCharRanges(line.syllables, line.text)
    }
    // Fixed two-line box keeps the first baseline steady between one- and two-line rows.
    val rowHeight = with(density) {
        maxOf(layout.size.height.toDp(), (AppleLineStyle.lineHeight * 2f).toDp()) + VerticalInset * 2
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

        clipPath(brightPath) {
            drawText(layout, color = LauncherColors.TextPrimary, topLeft = textOffset)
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
                val charProgress = when {
                    charEnd <= charStart -> if (pos >= charEnd) 1f else 0f
                    else -> ((pos - charStart).toFloat() / (charEnd - charStart)).coerceIn(0f, 1f)
                }
                val envelope = appleFloatEnvelope(charProgress)
                val liftPx = FloatLift.toPx() * envelope
                val scale = 1f + ScaleMax * durationFactor * envelope
                val glowAlpha = GlowMaxAlpha * durationFactor * envelope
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

private fun appleFloatEnvelope(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    val rise = smoothStep01(p / FloatRise)
    val fall = 1f - smoothStep01((p - FloatFallStart) / (1f - FloatFallStart))
    return rise * fall
}

private fun smoothStep01(value: Float): Float {
    val t = value.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun TextLayoutResult.appleEndX(endChar: Int): Float {
    val offset = (endChar - 1).coerceIn(0, layoutInput.text.length - 1)
    return getBoundingBox(offset).right
}
