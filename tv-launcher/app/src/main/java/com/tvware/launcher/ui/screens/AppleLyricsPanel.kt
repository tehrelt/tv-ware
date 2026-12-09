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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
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
import kotlin.math.pow

private val AppleLineStyle = TextStyle(
    fontSize = 40.sp,
    fontWeight = FontWeight.SemiBold,
    lineHeight = 46.sp,
)

private val RestLift = 3.dp
private const val GlowMaxAlpha = 0.06f
private const val GlowTailMs = 200L
private const val GlowCullThreshold = 0.001f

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
                    val topFade = (10.dp.toPx() / size.height).coerceIn(0f, 0.5f)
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
                        else -> 0.55f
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
    val layout = remember(line.text, widthPx, line.isOppositeAligned, density) {
        val width = widthPx.toInt().coerceAtLeast(0)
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
        maxOf(layout.size.height.toDp(), (AppleLineStyle.lineHeight * 2f).toDp())
    }
    val fontSizePx = with(density) { AppleLineStyle.fontSize.toPx() }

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
        val fullRect = Rect(0f, 0f, size.width, size.height)

        var activeIndex = -1
        var activeLineTop = 0f
        var activeLineBottom = 0f
        var activeWordStartX = 0f
        var activeWordEndX = 0f
        var activeWordStartChar = 0
        var activeWordEndChar = 0
        var activeCharIndex = 0
        var activeWordProgress = 0f
        var activeWordLiftPx = 0f
        var activeLetterY = 0f
        var activeWipeX = 0f
        var hasActiveWord = false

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
                    val wipeX = lerp(startX, endX, progress)
                    val visualLine = layout.getLineForOffset(range.start)
                    activeLineTop = layout.getLineTop(visualLine)
                    activeLineBottom = layout.getLineBottom(visualLine)

                    // Lift the whole word, not the sung/unsung halves: a split between the
                    // bright and dim layers would show a vertical step at the wipe edge.
                    val word = appleWordSyllableRange(line.syllables, activeIndex)
                    val wordStartChar = ranges[word.first].start
                    val wordEndChar = ranges[word.last].end
                    val wordStartX = layout.getHorizontalPosition(wordStartChar, usePrimaryDirection = true)
                    val wordEndX = layout.appleEndX(wordEndChar)
                    val sameVisualLine =
                        layout.getLineForOffset(wordStartChar) == visualLine &&
                            layout.getLineForOffset((wordEndChar - 1).coerceAtLeast(wordStartChar)) == visualLine
                    activeWordStartX = if (sameVisualLine) wordStartX else startX
                    activeWordEndX = if (sameVisualLine) wordEndX else endX
                    activeWordStartChar = wordStartChar
                    activeWordEndChar = wordEndChar
                    activeWordProgress = progress
                    activeWipeX = wipeX
                    activeWordLiftPx = RestLift.toPx() * (1f - progress)
                    activeCharIndex = wordStartChar
                    var bestDistance = Float.MAX_VALUE
                    for (charIndex in wordStartChar until wordEndChar) {
                        val charBox = layout.getBoundingBox(charIndex)
                        val center = (charBox.left + charBox.right) * 0.5f
                        val distance = abs(center - wipeX)
                        if (distance < bestDistance) {
                            bestDistance = distance
                            activeCharIndex = charIndex
                        }
                    }
                    activeLetterY = fontSizePx * appleLetterYOffset(progress) * 2f
                    hasActiveWord = true

                    brightPath.addRect(Rect(0f, 0f, size.width, activeLineTop))
                    brightPath.addRect(Rect(0f, activeLineTop, activeWordStartX, activeLineBottom))
                    dimPath.addRect(Rect(activeWordEndX, activeLineTop, size.width, activeLineBottom))
                    dimPath.addRect(Rect(0f, activeLineBottom, size.width, size.height))
                }
            }
        }

        if (mode == AppleLineMode.CURRENT && activeIndex >= 0) {
            val syllable = line.syllables[activeIndex]
            val glowAlpha = appleGlowIntensity(syllable, pos, GlowTailMs) * GlowMaxAlpha
            if (glowAlpha > GlowCullThreshold) {
                val range = ranges[activeIndex]
                val firstBox = layout.getBoundingBox(range.start)
                val lastBox = layout.getBoundingBox((range.end - 1).coerceAtLeast(range.start))
                val pad = (activeLineBottom - activeLineTop) * 0.35f
                val box = Rect(
                    left = minOf(firstBox.left, lastBox.left) - pad,
                    top = minOf(firstBox.top, lastBox.top) - pad,
                    right = maxOf(firstBox.right, lastBox.right) + pad,
                    bottom = maxOf(firstBox.bottom, lastBox.bottom) + pad,
                )
                val center = Offset(box.center.x, box.center.y - activeWordLiftPx - activeLetterY)
                val radius = (activeLineBottom - activeLineTop) * 1.2f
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
        }

        clipPath(brightPath) {
            drawText(layout, color = LauncherColors.TextPrimary)
        }
        translate(top = RestLift.toPx()) {
            clipPath(dimPath) {
                drawText(layout, color = LauncherColors.TextSecondary)
            }
        }
        if (hasActiveWord) {
            // Spicy Lyrics' proximity wave: only the active letter and its close
            // neighbours scale/lift; the falloff makes a wave pass through the word.
            for (charIndex in activeWordStartChar until activeWordEndChar) {
                val charBox = layout.getBoundingBox(charIndex)
                if (charBox.width <= 0f || charBox.height <= 0f) continue
                val distance = abs(charIndex - activeCharIndex).toFloat()
                val falloff = 1f / (1f + distance.pow(2.8f))
                val scale = 1f + (appleLetterScale(activeWordProgress) - 1f) * falloff
                val letterY = fontSizePx * appleLetterYOffset(activeWordProgress) * 2f * falloff
                val line = layout.getLineForOffset(charIndex)
                val pivot = Offset(charBox.center.x, layout.getLineBaseline(line))
                withTransform({
                    translate(left = 0f, top = activeWordLiftPx + letterY)
                    scale(scaleX = scale, scaleY = scale, pivot = pivot)
                }) {
                    clipRect(charBox.left, charBox.top, charBox.right, charBox.bottom) {
                        when {
                            charBox.right <= activeWipeX ->
                                drawText(layout, color = LauncherColors.TextPrimary)

                            charBox.left >= activeWipeX ->
                                drawText(layout, color = LauncherColors.TextSecondary)

                            else -> {
                                clipRect(charBox.left, charBox.top, activeWipeX, charBox.bottom) {
                                    drawText(layout, color = LauncherColors.TextPrimary)
                                }
                                clipRect(activeWipeX, charBox.top, charBox.right, charBox.bottom) {
                                    drawText(layout, color = LauncherColors.TextSecondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun appleLetterScale(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return if (p <= 0.7f) {
        lerp(0.95f, 1.175f, p / 0.7f)
    } else {
        lerp(1.175f, 1f, (p - 0.7f) / 0.3f)
    }
}

private fun appleLetterYOffset(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    return if (p <= 0.9f) {
        lerp(0.01f, -1f / 56f, p / 0.9f)
    } else {
        lerp(-1f / 56f, 0f, (p - 0.9f) / 0.1f)
    }
}

private fun TextLayoutResult.appleEndX(endChar: Int): Float {
    val offset = (endChar - 1).coerceIn(0, layoutInput.text.length - 1)
    return getBoundingBox(offset).right
}
