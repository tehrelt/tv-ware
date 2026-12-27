# Update Changelog Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Показывать в экране обновления читаемые заметки к версиям между установленной и доступной.

**Architecture:** Workflow генерирует тело GitHub-релиза из коммитов (`Changelog:`-трейлер или очищенная тема) с русскими разделами. `LauncherUpdater` парсит заметки релизов и агрегирует их по версиям. `UpdateScreen` показывает две колонки: слева версия/статус/кнопки, справа скроллируемый «Что нового».

**Tech Stack:** Kotlin, Jetpack Compose for TV, JUnit4, GitHub Actions, Python 3 stdlib.

**Spec:** `docs/superpowers/specs/2026-12-27-update-changelog-design.md`

## Global Constraints

- `UpdateInfo.versionName` остаётся строкой версии без префикса `launcher-v` (например `1.0.83`).
- `UpdateInfo` сохраняет обратную совместимость конструктора: `changes` со значением по умолчанию `emptyList()`.
- Заметки генерируются только для не-draft/не-prerelease релизов `launcher-v*` с суффиксом версии.
- Внутренние типы коммитов (`docs`, `test`, `chore`, `ci`, `build`, `style`) без `Changelog:` не попадают в заметки.

## Review Focus

- Тело релиза без заголовков, только с пунктами — должно парситься, а не теряться.
- Тело с несколькими разделами и пустыми строками — разделы не должны дублироваться или склеиваться.
- Релиз между установленной и доступной версией без тела — не должен скрывать заметки остальных версий.
- Установленная версия равна доступной — изменений нет.
- Экран без заметок (старые релизы) — показывает заглушку и не падает.

---

### Task 1: Генератор заметок релиза и workflow

**Files:**
- Create: `.github/scripts/launcher_release_notes.py`
- Modify: `.github/workflows/release-launcher.yml`
- Modify: `AGENTS.md`

**Interfaces:**
- Produces: `.github/scripts/launcher_release_notes.py <previous_tag>` печатает markdown-тело релиза (`### Новое` и т.п.) в stdout.
- Workflow output `previous_tag` из шага `Compute launcher version`; тело в `launcher-release-notes.md`; `body_path` в `softprops/action-gh-release@v3`.

- [ ] **Step 1:** Добавить `fetch-depth: 0` в checkout, `previous_tag` в compute step, шаг запуска скрипта и `body_path` в publish step.
- [ ] **Step 2:** Реализовать скрипт: `git log --no-merges --format=... <prev>..HEAD -- tv-launcher`, парсинг `Changelog:` трейлера, Conventional Commits, русские разделы в порядке Новое/Улучшения/Исправления/Производительность, пропуск внутренних типов, пустой вывод при отсутствии изменений.
- [ ] **Step 3:** Проверить скрипт локально на текущем диапазоне `launcher-v1.0.83..HEAD` (после коммита или на временном диапазоне) и синтаксис Python.
- [ ] **Step 4:** Добавить правило про `Changelog:` трейлер в `AGENTS.md`.

### Task 2: Модели, парсинг и агрегация в `LauncherUpdater`

**Files:**
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/data/LauncherUpdater.kt`
- Modify: `tv-launcher/app/src/test/java/com/tvware/launcher/data/LauncherUpdaterTest.kt`

**Interfaces:**
- Produces:
  - `data class UpdateSection(val title: String, val items: List<String>)`
  - `data class UpdateChange(val versionName: String, val sections: List<UpdateSection>)`
  - `data class UpdateInfo(val versionName: String, val downloadUrl: String, val changes: List<UpdateChange> = emptyList())`
  - `internal fun parseReleaseNotes(body: String?): List<UpdateSection>`
  - `selectUpdate(currentVersion: String, releasesJson: String): UpdateInfo?` — с агрегацией `changes`.

- [ ] **Step 1:** Написать падающие тесты: парсинг заголовков/пунктов/пустых строк, тело только с пунктами, агрегация заметок версий между установленной и доступной, исключение старых/текущей/без тела, `UpdateInfo` без заметок.
- [ ] **Step 2:** Запустить тесты — FAIL.
- [ ] **Step 3:** Реализовать модели, парсер и агрегацию; `RELEASES_URL` `per_page=100`.
- [ ] **Step 4:** Запустить `LauncherUpdaterTest` — PASS.

### Task 3: Перекомпоновка `UpdateScreen`

**Files:**
- Modify: `tv-launcher/app/src/main/java/com/tvware/launcher/ui/screens/UpdateScreen.kt`

**Interfaces:**
- Consumes: `UpdateUiState.available.changes: List<UpdateChange>`, `UpdateChange.sections`.

- [ ] **Step 1:** Двухколоночная карточка: слева версия/статус/прогресс/пояснение/кнопки; справа «Что нового» и скролл по версиям/разделам/пунктам.
- [ ] **Step 2:** Фокусируемый скролл-блок: `DPAD_UP/DOWN` плавно скроллит при наличии места, на краю отдаёт фокус; фокус по умолчанию на «Проверить»; заглушка «Список изменений недоступен».
- [ ] **Step 3:** Собрать `assembleDebug` и прогнать unit-тесты.

### Task 4: Проверка

- [ ] **Step 1:** `cd tv-launcher; .\gradlew.bat --console=plain :app:testDebugUnitTest :app:assembleDebug`
- [ ] **Step 2:** Проверить diff и что заметки в release body читаемые (без `feat(...):`).
