# Дизайн-документ: обновление `tv-launcher` из самого лаунчера

**Дата:** 2026-12-09  
**Статус:** Черновик на согласование  
**Расположение в репозитории:** `tv-launcher/`

## 1. Цель и контекст

Дать возможность обновлять APK лаунчера прямо с ТВ, без ноутбука и ADB.

Каждый push в `tv-launcher/**` в `main` публикует GitHub-релиз `launcher-v1.0.N`
с ассетом `tv-launcher.apk` (workflow `.github/workflows/release-launcher.yml`).
Репозиторий и Releases API публичные. Текущая версия приложения — `versionName`
из `PackageManager` (`1.0.N`), т.к. `BuildConfig` в проекте отключён.

### Не-цели

- Тихая установка без участия пользователя (приложение не системное).
- Обновление других приложений, `Happ` или самого `tv-setup`.
- Автоматическая установка без нажатия: система всегда показывает свой диалог.
- Изменения в `tv-setup` (выдача `REQUEST_INSTALL_PACKAGES` через ADB — возможное будущее улучшение).

## 2. Ограничения

- Android TV 12 (minSdk 31), установка APK требует разрешения
  `REQUEST_INSTALL_PACKAGES` и одноразового разрешения «Установка неизвестных
  приложений» для лаунчера (`PackageManager.canRequestPackageInstalls()`).
- После подтверждения установки процесс лаунчера убивается; система
  перезапускает HOME уже новой версией.
- GitHub API без токена: лимит 60 запросов/час на IP. Поэтому автопроверка
  не чаще одного раза в 6 часов.
- Подпись APK должна совпадать с установленной (release `release.jks`).
  При несовпадении система покажет ошибку установки — обрабатывать не нужно.

## 3. Рассмотренные подходы

1. **Проверка GitHub Releases + скачивание в `cacheDir` + `ACTION_VIEW` через
   `FileProvider` (выбран).** Минимум кода, стандартный системный установщик,
   файл остаётся для повторной попытки после отмены диалога.
2. `PackageInstaller`-сессия со стримингом APK в системную сессию. Чище по
   очистке (файл не наш), но больше кода (сессия, `PendingIntent`, обработка
   статусов) и после отмены нужно скачивать заново.
3. Скачивание в `DownloadManager` + intent. Лишняя зависимость от системного
   менеджера загрузок и уведомлений, файл живёт вне контроля приложения.

## 4. Решение

### 4.1. Проверка версии (`data/LauncherUpdater.kt`)

- `GET https://api.github.com/repos/tehrelt/tv-ware/releases?per_page=10`,
  заголовки `Accept: application/vnd.github+json`, `User-Agent: tv-launcher`.
- Из массива берутся не-draft, не-prerelease релизы с тегом `launcher-v*` и
  ассетом `tv-launcher.apk`; выбирается максимальный числовой суффикс тега.
- Сравнение с суффиксом `versionName` (`1.0.37` → `37`).
- Результат: `UpdateInfo(versionName, downloadUrl)` или «обновлений нет».

### 4.2. Состояние (`LauncherViewModel`)

`UpdateUiState`: `currentVersion`, `available: UpdateInfo?`,
`phase: Idle | Checking | Available | Downloading(percent) | Downloaded | Error`.
Хранится в отдельном `MutableStateFlow` и добавляется в `LauncherUiState`.

- Автопроверка при `onLauncherResumed` не чаще раза в 6 часов (in-memory).
- `checkForUpdates()` — принудительная проверка с экрана обновления.
- `downloadUpdate()` — скачивание с прогрессом.
- `installDownloaded()` — установка скачанного APK.

### 4.3. UI

- **Статус-бар:** кнопка-иконка «Обновления» отображается всегда, слева от
  иконки настроек лаунчера. Если доступно обновление — иконка подсвечивается
  акцентным цветом. Нажатие открывает экран обновления.
- **Экран обновления (`ui/screens/UpdateScreen.kt`)** в стиле `SettingsScreen`:
  - «Версия лаунчера 1.0.N»;
  - статус: «Обновлений нет» / «Доступно 1.0.M» / «Проверка…» /
    «Скачивание… 42 %» / «Не удалось проверить: нет сети»;
  - кнопки: «Проверить» (принудительно), «Обновить» (когда доступно),
    «Установить» (когда APK скачан), «Назад».
- `MainActivity`: второй overlay-флаг рядом с `settings`; пока открыт любой
  overlay, медиа-экран не всплывает автоматически.

### 4.4. Скачивание и установка

- Файл: `cacheDir/updates/tv-launcher.apk` (сначала `.part`, затем rename).
- Перед новым скачиванием и при ошибке — удаление старого/частичного файла.
- Установка: если `canRequestPackageInstalls()` = false — открыть
  `Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES` для пакета и показать toast;
  иначе `ACTION_VIEW` с `application/vnd.android.package-archive`,
  `FileProvider.getUriForFile`, флаг `FLAG_GRANT_READ_URI_PERMISSION`.
- `FileProvider` authority `${applicationId}.fileprovider`,
  `res/xml/file_paths.xml` → `cache-path` `updates/`.
- Manifest: `REQUEST_INSTALL_PACKAGES` + `<provider>`.

### 4.5. Очистка APK (главное требование)

- `LauncherApp.onCreate()`: `File(cacheDir, "updates").deleteRecursively()`.
  После успешной установки процесс перезапускается, и старая копия удаляется
  при первом же старте новой версии.
- Дополнительно файл удаляется перед новой загрузкой и при ошибке загрузки.
- Если пользователь отменил системный диалог, APK остаётся до следующего
  старта процесса — это позволяет нажать «Установить» без повторной загрузки.

## 5. Затрагиваемые файлы

- `tv-launcher/app/src/main/java/com/tvware/launcher/data/LauncherUpdater.kt` (новый)
- `tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/UpdateScreen.kt` (новый)
- `tv-launcher/app/src/main/java/com/tvware/launcher/ui/LauncherViewModel.kt`
- `tv-launcher/app/src/main/java/com/tvware/launcher/ui/components/StatusBar.kt`
- `tv-launcher/app/src/main/java/com/tvware/launcher/MainActivity.kt`
- `tv-launcher/app/src/main/java/com/tvware/launcher/LauncherApp.kt`
- `tv-launcher/app/src/main/AndroidManifest.xml`
- `tv-launcher/app/src/main/res/xml/file_paths.xml` (новый)
- `tv-launcher/app/src/test/.../LauncherUpdaterTest.kt` (новый)

## 6. Проверка

- Unit-тесты: разбор тега `launcher-v1.0.N`, выбор максимального релиза,
  игнорирование draft/prerelease/чужих тегов, отсутствие ассета.
- `.\gradlew.bat --console=plain :app:testDebugUnitTest :app:assembleRelease`.
- Ручная проверка на ТВ/эмуляторе: доступное обновление → чип/иконка →
  экран → скачивание → системный диалог → перезапуск новой версии →
  `cacheDir/updates` пуст.
