package com.tvware.launcher.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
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
import com.tvware.launcher.data.LyricSyllable
import com.tvware.launcher.data.LyricsData
import com.tvware.launcher.ui.theme.LauncherColors
import kotlin.math.abs

private val AppleLineStyle = TextStyle(
    fontSize = 32.sp,
    fontWeight = FontWeight.SemiBold,
    lineHeight = 38.sp,
)

private val RestLift = 3.dp
private const val GlowMaxAlpha = 0.12f
private const val GlowTailMs = 200L
private const val GlowCullThreshold = 0.001f

private enum class AppleLineMode { CURRENT, NEXT, PAST }

private data class AppleCharRange(val start: Int, val end: Int)

@Composable
internal fun AppleLyricsPanel(
    lyrics: LyricsData,
    clock: LyricsPlaybackClock,
    isVisible: Boolean,
    modifier: Modifier = Modifier,
) {
    val slotHeight = 96.dp
    val viewport = slotHeight * 2
    val listState = rememberLazyListState()
    val displayIndex = clock.lineIndex.intValue.coerceAtLeast(0)
    val slotHeightPx = with(LocalDensity.current) { slotHeight.toPx() }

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
        if (abs(delta) == 1) {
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
            modifier = Modifier
                .fillMaxWidth()
                .height(viewport)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    if (size.height <= 0f) return@drawWithContent
                    val topFade = (40.dp.toPx() / size.height).coerceIn(0f, 0.5f)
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
                val mode = when {
                    index < displayIndex -> AppleLineMode.PAST
                    index > displayIndex -> AppleLineMode.NEXT
                    else -> AppleLineMode.CURRENT
                }
                val isCurrent = index == displayIndex
                val isPast = index < displayIndex
                val scale by animateFloatAsState(
                    targetValue = if (isCurrent || isPast) 1f else 0.82f,
                    animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                    label = "appleLineScale",
                )
                val lineAlpha by animateFloatAsState(
                    targetValue = if (isCurrent || isPast) 1f else 0.55f,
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
    val textHeight = with(density) { layout.size.height.toDp() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(textHeight)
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
                    brightPath.addRect(Rect(0f, 0f, size.width, activeLineTop))
                    brightPath.addRect(Rect(0f, activeLineTop, wipeX, activeLineBottom))
                    dimPath.addRect(Rect(wipeX, activeLineTop, size.width, activeLineBottom))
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
                drawRect(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = glowAlpha),
                        1f to Color.Transparent,
                        center = box.center,
                        radius = box.height,
                    ),
                    topLeft = box.topLeft,
                    size = box.size,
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
    }
}

private fun TextLayoutResult.appleEndX(endChar: Int): Float {
    val offset = (endChar - 1).coerceIn(0, layoutInput.text.length - 1)
    return getBoundingBox(offset).right
}

private fun appleSyllableCharRanges(
    syllables: List<LyricSyllable>,
    text: String,
): List<AppleCharRange> {
    if (syllables.isEmpty()) return emptyList()
    val builder = StringBuilder()
    val ranges = ArrayList<AppleCharRange>(syllables.size)
    syllables.forEachIndexed { index, syllable ->
        val start = builder.length
        builder.append(syllable.text)
        ranges += AppleCharRange(start, builder.length)
        if (!syllable.isPartOfWord && index < syllables.lastIndex) builder.append(' ')
    }
    if (builder.toString().trim() != text) return emptyList()
    val leading = builder.length - builder.trimStart().length
    return if (leading == 0) ranges else ranges.map { AppleCharRange(it.start - leading, it.end - leading) }
}
