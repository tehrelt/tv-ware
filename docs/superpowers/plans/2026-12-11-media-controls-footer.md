# Media Controls Footer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Перенести кнопки управления медиаэкрана в единую нижнюю панель по центру, сделать компактную обложку адаптивной и упростить верхний бейдж до точки статуса + названия приложения.

**Architecture:** Один `MediaControlsRow` живёт в корневом `Column` между контентом и подсказкой «Приложения». Обе раскладки (с текстом и без) больше не содержат кнопок. Компактная квадратная обложка ужимается до 0.85 ширины, чтобы двухстрочное название не выталкивало прогресс. Бейдж теряет фон, рамку и текст статуса.

**Tech Stack:** Kotlin, Jetpack Compose for TV (`androidx.tv.material3`), Compose BOM 2026.02.01, minSdk 31.

**Spec:** `docs/superpowers/specs/2026-12-11-media-controls-footer-design.md`

## Изменения по ходу исполнения (2026-12-11)

- Панель стала оверлеем поверх контента, а не слотом в `Column`: текст
  должен сохранять полную высоту. Контент остаётся 404 dp, компактная
  обложка не ужимается (шаг 4 Task 1 отменён).
- Позади панели — градиентный скрим 150 dp (transparent → `BgBlack` 0.78)
  вместо blur; скрывается вместе с chrome.
- Кнопки seamless: прозрачный контейнер, без рамки; фокус — белый
  `RoundedCornerShape(14.dp)`; иконки 20 dp, play/pause 24 dp.
  `MediaCircleButton` переименован в `MediaControlButton`.
- Верхний бейдж: фон, рамка и текст статуса удалены; остались точка и
  название приложения. Контраст на светлом фоне — верхний градиентный
  скрим 96 dp (`BgBlack` 0.45), состояние точки продублировано
  `stateDescription`.
- По ревью: в раскладке без текста обложка получила нижний отступ 40 dp,
  чтобы не заходить под кнопки; нижний скрим усилен до 0.85.
- Проверка на TV — release-сборкой: устройство подписано release-ключом,
  debug-APK не встаёт. Собраны версии 1.0.75–1.0.80.
- Правило seamless добавлено в `AGENTS.md`.

## Global Constraints

- Все изменения — только в `tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/MediaScreen.kt`; новых зависимостей нет.
- Тайминги скрытия chrome (`mediaControlsHideAfterMs`, 5 с), фокус-модель и рендер текста не меняются.
- Порядок кнопок: предыдущий трек, play/pause, следующий трек, текст, открыть приложение.
- Размеры кнопок: вторичные 46 dp, play/pause 54 dp; зазор 14 dp.
- Высота панели 56 dp, подсказка «Приложения» остаётся под ней (28 dp).
- Финальная сборка и установка — debug; релизную сборку не запускать.

## Review Focus

1. Двухстрочное название + артист: прогресс и нижняя панель не обрезаны, все 5 кнопок видны целиком.
2. Очень длинное название: ellipsis на 2 строках, раскладка не растёт.
3. Переключение текста вкл/выкл: панель остаётся на одной и той же высоте, кнопки не прыгают.
4. Скрытие chrome через 5 с: слот панели сохраняет высоту, контент не дёргается; пробуждение D-pad возвращает панель и фокус на play/pause.
5. Бейдж: длинное имя приложения, пауза (серая точка), отсутствие плашки и текста «Воспроизведение»; читаемость на светлой обложке.

---

### Task 1: Нижняя панель управления

**Files:**
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/MediaScreen.kt` (раскладка 299–562, `MediaArtworkCard` 695–743, `MediaControlsRow` 1270–1347)

**Interfaces:**
- Consumes: существующие `MediaControlsRow(media, isVisible, lyricsEnabled, playPauseFocus, onTogglePlayPause, onSkipPrevious, onSkipNext, onToggleLyrics, onOpenApp)` и `MediaChromeSlot(visible, height, content)`.
- Produces: `MediaControlsRow` без параметра `fillWidth`, всегда `fillMaxWidth` + `Arrangement.Center`; один вызов на экран.

- [ ] **Step 1: Добавить панель в корневой Column**

В `Column(fillMaxSize ...)` после `Crossfade(...)` и перед `MediaChromeSlot(visible = controlsVisible, height = 28.dp)` вставить:

```kotlin
MediaChromeSlot(visible = controlsVisible, height = 56.dp) {
    MediaControlsRow(
        media = media,
        isVisible = isVisible && controlsVisible,
        lyricsEnabled = lyricsEnabled,
        playPauseFocus = playPauseFocus,
        onTogglePlayPause = onTogglePlayPause,
        onSkipPrevious = onSkipPrevious,
        onSkipNext = onSkipNext,
        onToggleLyrics = onToggleLyrics,
        onOpenApp = onOpenApp,
    )
}
```

- [ ] **Step 2: Удалить оба старых места с кнопками**

Убрать блоки `MediaChromeSlot(... height = 56.dp) { MediaControlsRow(... fillWidth = true ...) }` из раскладки с текстом и `MediaChromeSlot(... height = 60.dp) { MediaControlsRow(...) }` из раскладки без текста, вместе с `Spacer` перед ними.

- [ ] **Step 3: Сделать ряд центрированным и убрать `fillWidth`**

В `MediaControlsRow` удалить параметр `fillWidth: Boolean = false`. Модификатор и раскладку заменить на:

```kotlin
Row(
    modifier = Modifier.fillMaxWidth().focusGroup(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
)
```

- [ ] **Step 4: Ужать компактную квадратную обложку**

В `MediaArtworkCard` ветку `compact` заменить:

```kotlin
compact && isWide -> Modifier.fillMaxWidth().aspectRatio(16f / 9f)
compact -> Modifier.fillMaxWidth(0.85f).aspectRatio(1f)
```

Широкую (16:9) обложку не трогать: она низкая и не переполняет колонку.

- [ ] **Step 5: Собрать и проверить компиляцию**

Run: `cd tv-launcher; .\gradlew.bat --console=plain :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL, неиспользуемых параметров/импортов не осталось.

- [ ] **Step 6: Проверить на устройстве (debug-превью)**

```
adb -s 192.168.31.168:5555 install -r -d app\build\outputs\apk\debug\app-debug.apk
adb -s 192.168.31.168:5555 shell am start -n com.tvware.launcher/.MainActivity -a com.tvware.launcher.DEBUG_MEDIA_PREVIEW --ez enabled true --el position_ms 4200
```

Ожидается: открыт трек `See You Again (feat. Kali Uchis)` (название в 2 строки), панель по центру над «Приложения», 5 кнопок целиком, зазоры одинаковые, прогресс не обрезан. Затем `am start ... DEBUG_MEDIA_NEXT` — `Blinding Lights` (1 строка), панель на той же высоте. Скрыть текст кнопкой «текст» — панель не двигается.

- [ ] **Step 7: Commit (после подтверждения пользователя)**

```bash
git add tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/MediaScreen.kt docs/superpowers/specs/2026-12-11-media-controls-footer-design.md docs/superpowers/plans/2026-12-11-media-controls-footer.md
git commit -m "polish(tv-launcher): move media controls into a centered footer"
```

---

### Task 2: Seamless-бейдж

**Files:**
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/MediaScreen.kt` (`MediaTopBar`, 605–693)

**Interfaces:**
- Consumes: `appLabel: String`, `isPlaying: Boolean` из `MediaTopBar`.
- Produces: бейдж без chip-контейнера; ничего другим задачам не отдаёт.

- [ ] **Step 1: Убрать chip-контейнер и текст статуса**

В `MediaTopBar` заменить вложенный `Row` бейджа на:

```kotlin
Row(
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Box(
        modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (isPlaying) LauncherColors.VpnActive else LauncherColors.TextMuted),
    )
    Text(
        text = appLabel,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = LauncherColors.TextPrimary,
        ),
    )
}
```

Удалить `badgeShape` и тексты `"• Воспроизведение"` / `"• Пауза"`. Внешний `Row(height 44.dp, SpaceBetween)` и правую группу (сеть + время) не менять.

- [ ] **Step 2: Собрать и проверить**

Run: `cd tv-launcher; .\gradlew.bat --console=plain :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL; `border`, `clip`, `background` по-прежнему используются в файле, импорты валидны.

- [ ] **Step 3: Проверить на устройстве**

Установить APK, открыть медиаэкран. Ожидается: слева только зелёная точка и «Spotify», без плашки и рамки; на паузе точка серая; длинное имя приложения не наезжает на сеть/время.

- [ ] **Step 4: Commit (после подтверждения пользователя)**

```bash
git add tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/MediaScreen.kt
git commit -m "polish(tv-launcher): strip the media app badge to dot and name"
```

---

### Task 3: Полная проверка

**Files:**
- No changes.

- [ ] **Step 1: Юнит-тесты и сборка**

Run: `cd tv-launcher; .\gradlew.bat --console=plain :app:testDebugUnitTest :app:assembleDebug`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 2: Чек-лист на устройстве**

- debug-превью, трек 1 (2 строки названия): все кнопки целиком, прогресс не обрезан;
- трек 2 (1 строка): панель на той же высоте;
- текст выключен: панель на той же высоте;
- пауза: серая точка, play: зелёная;
- 5 с без ввода: chrome и панель скрыты; D-pad возвращает, фокус на play/pause;
- D-pad влево/вправо проходит все 5 кнопок по порядку;
- бейдж без плашки, длинное имя приложения не ломает строку;
- в конце вернуть реальный источник медиа: `am start -n com.tvware.launcher/.MainActivity -a com.tvware.launcher.DEBUG_MEDIA_PREVIEW --ez enabled false`.

- [ ] **Step 3: Скриншоты**

Сохранить в `C:\Users\relt\AppData\Local\Temp\opencode\`:
`media_footer_2lines.png`, `media_footer_1line.png`, `media_footer_nolyrics.png`, `media_badge_paused.png`.

- [ ] **Step 4: Финальный commit (после подтверждения пользователя)**

Включить скриншоты не нужно; закоммитить только код и документы, перечисленные в Task 1/2.
