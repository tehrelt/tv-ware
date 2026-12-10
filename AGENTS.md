# TV Launcher: версии и релизы

- Локальная release-сборка: `.\gradlew.bat --console=plain :app:testDebugUnitTest :app:assembleRelease -PlauncherBuildNumber=<N>`.
- `<N>` всегда больше номера предыдущей локальной сборки. Gradle сам записывает `<N>` в `tv-launcher/version.txt`; коммитьте этот файл вместе с изменениями.
- CI (`.github/workflows/release-launcher.yml`) считает версию как `max(version.txt, последний тег launcher-v1.0.*, GITHUB_RUN_NUMBER) + 1`. Поэтому релиз всегда выше локальных сборок, даже если `version.txt` не менялся; повторный запуск workflow даёт следующий номер.
- Если на устройстве стоит релиз `1.0.N`, локальную сборку поверх него собирайте с номером `N+1` (versionCode будет `N+2`) или ставьте через `adb install -r -d`.
- Не редактируйте `version.txt` руками: это делает Gradle при локальной сборке. Исключение — однократный seed или восстановление счётчика.
