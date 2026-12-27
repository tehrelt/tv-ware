package com.tvware.launcher.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.tvware.launcher.data.UpdateChange
import com.tvware.launcher.ui.LauncherUiState
import com.tvware.launcher.ui.UpdatePhase
import com.tvware.launcher.ui.UpdateUiState
import com.tvware.launcher.ui.theme.LauncherColors
import kotlinx.coroutines.launch

@Composable
fun UpdateScreen(
    uiState: LauncherUiState,
    update: UpdateUiState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)

    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }

    val status = when {
        update.phase == UpdatePhase.CHECKING -> "Проверка обновлений…"
        update.phase == UpdatePhase.DOWNLOADING ->
            if (update.progress > 0) "Скачивание… ${update.progress} %" else "Скачивание…"
        update.phase == UpdatePhase.DOWNLOADED -> "Обновление скачано — можно устанавливать"
        update.phase == UpdatePhase.ERROR -> update.error ?: "Не удалось проверить обновления"
        update.available != null -> "Доступно обновление ${update.available.versionName}"
        update.checked -> "У вас последняя версия"
        else -> "Проверьте, есть ли новая версия"
    }
    val statusColor = when {
        update.phase == UpdatePhase.ERROR -> LauncherColors.VpnInactive
        update.available != null || update.phase == UpdatePhase.DOWNLOADED -> LauncherColors.Accent
        else -> LauncherColors.TextSecondary
    }

    Box(modifier = modifier.fillMaxSize()) {
        LauncherBackground(
            mode = uiState.backgroundMode,
            customBitmap = uiState.customBackgroundBitmap,
            scrimAlpha = 0.72f,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 48.dp, vertical = 32.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Обновление лаунчера",
                    style = TextStyle(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Medium,
                        color = LauncherColors.TextPrimary,
                    ),
                )
                ActionChip(label = "Назад", onClick = onBack)
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                val cardShape = RoundedCornerShape(24.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth(0.94f)
                        .fillMaxHeight()
                        .padding(vertical = 8.dp)
                        .clip(cardShape)
                        .background(LauncherColors.SurfaceCard.copy(alpha = 0.92f))
                        .border(1.dp, LauncherColors.BorderSubtle, cardShape)
                        .padding(32.dp),
                    horizontalArrangement = Arrangement.spacedBy(36.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.42f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = "Версия лаунчера",
                                style = TextStyle(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = LauncherColors.TextSecondary,
                                ),
                            )
                            Text(
                                text = update.currentVersion.ifBlank { "—" },
                                style = TextStyle(
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = FontFamily.Monospace,
                                    color = LauncherColors.TextPrimary,
                                ),
                            )
                            Text(
                                text = status,
                                style = TextStyle(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 22.sp,
                                    color = statusColor,
                                ),
                            )

                            if (update.phase == UpdatePhase.DOWNLOADING) {
                                val barShape = RoundedCornerShape(3.dp)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(barShape)
                                        .background(LauncherColors.SurfaceElevated),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxHeight()
                                            .fillMaxWidth((update.progress / 100f).coerceIn(0f, 1f))
                                            .background(LauncherColors.Accent),
                                    )
                                }
                            }

                            Text(
                                text = "Обновление скачивается с GitHub и устанавливается системным установщиком. После установки лаунчер перезапустится автоматически.",
                                style = TextStyle(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Normal,
                                    lineHeight = 22.sp,
                                    color = LauncherColors.TextSecondary,
                                ),
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                ActionChip(
                                    label = "Проверить",
                                    onClick = onCheck,
                                    modifier = Modifier.focusRequester(firstFocus),
                                )
                                when {
                                    update.phase == UpdatePhase.DOWNLOADED -> ActionChip(
                                        label = "Установить",
                                        onClick = onInstall,
                                    )
                                    update.available != null && update.phase != UpdatePhase.DOWNLOADING ->
                                        ActionChip(label = "Обновить", onClick = onDownload)
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.58f)
                            .fillMaxHeight(),
                    ) {
                        Text(
                            text = "Что нового",
                            style = TextStyle(
                                fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = LauncherColors.TextPrimary,
                            ),
                        )
                        Box(modifier = Modifier.height(12.dp))
                        val changes = update.available?.changes.orEmpty()
                        if (changes.isEmpty()) {
                            Text(
                                text = "Список изменений недоступен",
                                style = TextStyle(
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = LauncherColors.TextSecondary,
                                ),
                            )
                        } else {
                            ChangelogList(
                                changes = changes,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChangelogList(
    changes: List<UpdateChange>,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val stepPx = with(density) { 140.dp.toPx() }

    Box(
        modifier = modifier
            .clip(shape)
            .border(
                1.dp,
                if (focused) LauncherColors.Accent else LauncherColors.BorderSubtle,
                shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val delta = when (event.key) {
                    Key.DirectionDown -> stepPx
                    Key.DirectionUp -> -stepPx
                    else -> return@onPreviewKeyEvent false
                }
                if (delta > 0f && !scrollState.canScrollForward) return@onPreviewKeyEvent false
                if (delta < 0f && !scrollState.canScrollBackward) return@onPreviewKeyEvent false
                scope.launch { scrollState.animateScrollBy(delta) }
                true
            }
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            changes.forEach { change ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = change.versionName,
                        style = TextStyle(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace,
                            color = LauncherColors.TextPrimary,
                        ),
                    )
                    change.sections.forEach { section ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (section.title.isNotBlank()) {
                                Text(
                                    text = section.title,
                                    style = TextStyle(
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = LauncherColors.TextSecondary,
                                    ),
                                )
                            }
                            section.items.forEach { item ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "•",
                                        style = TextStyle(
                                            fontSize = 15.sp,
                                            color = LauncherColors.TextSecondary,
                                        ),
                                    )
                                    Text(
                                        text = item,
                                        style = TextStyle(
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Normal,
                                            lineHeight = 22.sp,
                                            color = LauncherColors.TextPrimary,
                                        ),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
