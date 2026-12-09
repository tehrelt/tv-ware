package com.tvware.launcher.ui.screens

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvware.launcher.data.LyricsData
import com.tvware.launcher.ui.theme.LauncherColors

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

    LaunchedEffect(lyrics.trackId) {
        if (lyrics.lines.isNotEmpty()) {
            listState.scrollToItem(displayIndex.coerceIn(lyrics.lines.indices))
        }
    }

    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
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
                val isNext = index == displayIndex + 1
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(slotHeight),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    AppleLyricLine(
                        text = line.text,
                        dim = isNext,
                        modifier = if (isNext) {
                            Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = 0.82f
                                    scaleY = 0.82f
                                    alpha = 0.55f
                                    transformOrigin = TransformOrigin(0f, 1f)
                                }
                        } else {
                            Modifier.fillMaxWidth()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AppleLyricLine(
    text: String,
    dim: Boolean,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            fontSize = 32.sp,
            fontWeight = FontWeight.SemiBold,
            lineHeight = 38.sp,
            color = if (dim) LauncherColors.TextSecondary else LauncherColors.TextPrimary,
        ),
        modifier = modifier,
    )
}
