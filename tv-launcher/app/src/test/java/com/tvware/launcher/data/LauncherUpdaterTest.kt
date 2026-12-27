package com.tvware.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LauncherUpdaterTest {

    @Test
    fun `version suffix parses tags and version names`() {
        assertEquals(37, versionSuffix("launcher-v1.0.37"))
        assertEquals(37, versionSuffix("1.0.37"))
        assertNull(versionSuffix(null))
        assertNull(versionSuffix("launcher-latest"))
        assertNull(versionSuffix("1.0."))
    }

    @Test
    fun `selects newest newer release with apk asset`() {
        val json = releases(
            release("launcher-v1.0.35"),
            release("launcher-v1.0.39"),
            release("launcher-v1.0.38"),
        )
        assertEquals(
            UpdateInfo("1.0.39", "https://example.test/39.apk"),
            selectUpdate("1.0.37", json),
        )
    }

    @Test
    fun `ignores current and older releases`() {
        val json = releases(release("launcher-v1.0.37"), release("launcher-v1.0.36"))
        assertNull(selectUpdate("1.0.37", json))
    }

    @Test
    fun `ignores drafts prereleases foreign tags and missing assets`() {
        val json = releases(
            release("launcher-v1.0.50", draft = true),
            release("launcher-v1.0.51", prerelease = true),
            release("other-v1.0.52"),
            release("launcher-v1.0.53", asset = null),
            release("launcher-v1.0.38"),
        )
        assertEquals("1.0.38", selectUpdate("1.0.37", json)?.versionName)
    }

    @Test
    fun `returns null for malformed payload`() {
        assertNull(selectUpdate("1.0.37", "not json"))
        assertNull(selectUpdate("1.0.37", "[]"))
        assertNull(selectUpdate("unknown", releases(release("launcher-v1.0.38"))))
    }

    @Test
    fun `parses release notes sections and bullets`() {
        val body = """
            ### Новое
            - Новая анимация
            - Второй пункт

            ### Исправления
            - Исправлен баг

            **Full Changelog**: https://example.test
        """.trimIndent()

        assertEquals(
            listOf(
                UpdateSection("Новое", listOf("Новая анимация", "Второй пункт")),
                UpdateSection("Исправления", listOf("Исправлен баг")),
            ),
            parseReleaseNotes(body),
        )
    }

    @Test
    fun `parses plain bullets and ignores empty bodies`() {
        assertEquals(listOf(UpdateSection("", listOf("Пункт"))), parseReleaseNotes("- Пункт"))
        assertEquals(emptyList<UpdateSection>(), parseReleaseNotes(null))
        assertEquals(emptyList<UpdateSection>(), parseReleaseNotes("  \n### Пусто\n\n"))
    }

    @Test
    fun `aggregates notes from newer releases up to available`() {
        val json = releases(
            release("launcher-v1.0.40", draft = true, body = "### Новое\n- Черновик"),
            release("launcher-v1.0.39", body = "### Новое\n- Фича 39\n\n### Исправления\n- Фикс 39"),
            release("launcher-v1.0.38", body = "### Улучшения\n- Улучшение 38"),
            release("launcher-v1.0.37", body = "### Новое\n- Текущая"),
            release("launcher-v1.0.36", body = "### Новое\n- Старая"),
        )

        val info = selectUpdate("1.0.37", json)!!

        assertEquals("1.0.39", info.versionName)
        assertEquals(listOf("1.0.39", "1.0.38"), info.changes.map { it.versionName })
        assertEquals(
            listOf(
                UpdateSection("Новое", listOf("Фича 39")),
                UpdateSection("Исправления", listOf("Фикс 39")),
            ),
            info.changes[0].sections,
        )
        assertEquals(listOf(UpdateSection("Улучшения", listOf("Улучшение 38"))), info.changes[1].sections)
    }

    @Test
    fun `skips releases without notes between versions`() {
        val json = releases(
            release("launcher-v1.0.39", body = ""),
            release("launcher-v1.0.38", body = "### Новое\n- Фича 38"),
        )

        val info = selectUpdate("1.0.37", json)!!

        assertEquals("1.0.39", info.versionName)
        assertEquals(listOf("1.0.38"), info.changes.map { it.versionName })
    }

    @Test
    fun `no update means no changes`() {
        val json = releases(release("launcher-v1.0.37", body = "### Новое\n- Текущая"))
        assertNull(selectUpdate("1.0.37", json))
    }

    private fun release(
        tag: String,
        draft: Boolean = false,
        prerelease: Boolean = false,
        asset: String? = "tv-launcher.apk",
        body: String = "",
    ): String {
        val assets = if (asset == null) {
            "[]"
        } else {
            """[{"name":"$asset","browser_download_url":"https://example.test/${tag.substringAfterLast('.')}.apk"}]"""
        }
        return """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"body":"${jsonEscape(body)}","assets":$assets}"""
    }

    private fun jsonEscape(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    private fun releases(vararg items: String): String =
        items.joinToString(",", prefix = "[", postfix = "]")
}
