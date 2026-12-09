# Launcher Self-Update Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Добавить в `tv-launcher` проверку и установку обновлений прямо с ТВ.

**Architecture:** `LauncherUpdater` читает публичный GitHub Releases API, сравнивает тег `launcher-v1.0.N` с `versionName`, качает APK в `cacheDir/updates` и запускает системный установщик через `FileProvider`. ViewModel хранит `UpdateUiState`, статус-бар показывает постоянную иконку, отдельный экран даёт ручную проверку и установку. Папка кэша чистится на каждом старте процесса.

**Tech Stack:** Kotlin, Jetpack Compose for TV, HttpURLConnection, org.json, FileProvider, JUnit4.

**Spec:** `docs/superpowers/specs/2026-12-09-launcher-self-update-design.md`

## Global Constraints

- minSdk 31, targetSdk 35, `applicationId = com.tvware.launcher`.
- `BuildConfig` отключён: версия только через `PackageManager`.
- Репозиторий `tehrelt/tv-ware`, теги `launcher-v*`, ассет `tv-launcher.apk`.
- Автопроверка не чаще раза в 6 часов; ручная — по кнопке.
- APK не должен оставаться на устройстве после успешной установки.

## Review Focus

- GitHub API недоступен/таймаут: экран показывает ошибку, иконка не ломается.
- Не выдано разрешение на установку: открывается нужный экран настроек, APK не теряется.
- Частично скачанный или пустой APK: не устанавливается, файл удаляется.
- Чужой/старый релиз без ассета: не предлагается как обновление.
- Повторное нажатие во время проверки/скачивания: не запускает вторую параллельную операцию.

---

### Task 1: Updater core + tests

**Files:**
- Create: `tv-launcher/app/src/main/java/com/tvware/launcher/data/LauncherUpdater.kt`
- Test: `tv-launcher/app/src/test/java/com/tvware/launcher/data/LauncherUpdaterTest.kt`

**Interfaces:**
- Produces: `data class UpdateInfo(val versionName: String, val downloadUrl: String)`, `internal fun versionSuffix(value: String?): Int?`, `internal fun selectUpdate(currentVersion: String, releasesJson: String): UpdateInfo?`.

- [ ] Write failing tests: tag parsing (`launcher-v1.0.37` → 37), выбор максимального нового релиза, игнор draft/prerelease/чужих тегов/без ассета, `null` когда новее нет.
- [ ] Run `.\gradlew.bat --console=plain :app:testDebugUnitTest --tests "*LauncherUpdaterTest*"` → FAIL.
- [ ] Implement parsing/selection in `LauncherUpdater.kt` (pure functions, `org.json`).
- [ ] Run tests → PASS.
- [ ] Commit.

### Task 2: Download, install, cache cleanup, manifest

**Files:**
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/data/LauncherUpdater.kt`
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/LauncherApp.kt`
- Modify: `tv-launcher/app/src/main/AndroidManifest.xml`
- Create: `tv-launcher/app/src/main/res/xml/file_paths.xml`

**Interfaces:**
- Produces: `class LauncherUpdater(context: Context)` с `installedVersionName(): String`, `suspend fun checkForUpdate(): UpdateInfo?`, `suspend fun downloadUpdate(info: UpdateInfo, onProgress: (Int) -> Unit): File`, `fun canInstall(): Boolean`, `fun install(file: File): Boolean`, `fun openInstallPermissionSettings()`, `companion object fun cacheDir(context: Context): File`.

- [ ] Добавить `REQUEST_INSTALL_PACKAGES`, `FileProvider` (`${applicationId}.fileprovider`) и `res/xml/file_paths.xml` (`cache-path updates/`).
- [ ] Реализовать HTTP-проверку и скачивание с прогрессом (`.part` → rename, удаление при ошибке/перед новой загрузкой).
- [ ] Установка: `canRequestPackageInstalls()` иначе настройки; `ACTION_VIEW` + `FileProvider`.
- [ ] `LauncherApp.onCreate`: `LauncherUpdater.cacheDir(this).deleteRecursively()`.
- [ ] `assembleRelease` → PASS, ручная проверка на ТВ.

### Task 3: ViewModel update state

**Files:**
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/ui/LauncherViewModel.kt`

**Interfaces:**
- Produces: `UpdateUiState(currentVersion, available, phase, progress, error)`, `UpdatePhase { IDLE, CHECKING, DOWNLOADING, DOWNLOADED, ERROR }`, `val updateState: StateFlow<UpdateUiState>`, `checkForUpdates(force: Boolean = false)`, `downloadUpdate()`, `installUpdate()`.

- [ ] Добавить `LauncherUpdater` в `LauncherApp`, состояние и действия в ViewModel (защита от параллельных операций, 6-часовой троттлинг).
- [ ] Автопроверка из `onLauncherResumed`.
- [ ] `testDebugUnitTest` → PASS.

### Task 4: Update screen + status bar + navigation

**Files:**
- Create: `tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/UpdateScreen.kt`
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/ui/components/StatusBar.kt`
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/HomeScreen.kt`
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/MainActivity.kt`

**Interfaces:**
- Consumes: `UpdateUiState` и действия из Task 3.
- Produces: `StatusBar(..., hasUpdate: Boolean, onUpdatesClick: () -> Unit)`, `UpdateScreen(uiState, update, onCheck, onDownload, onInstall, onBack)`.

- [ ] Постоянная иконка загрузки в статус-баре слева от настроек, акцент при наличии обновления.
- [ ] Экран обновления в стиле `SettingsScreen`: версия, статус, прогресс, кнопки «Проверить»/«Обновить»/«Установить»/«Назад».
- [ ] `MainActivity`: overlay-флаг, закрытие по HOME, блокировка автопоказа медиа.
- [ ] `.\gradlew.bat --console=plain :app:testDebugUnitTest :app:assembleRelease` → PASS.
- [ ] Commit.
