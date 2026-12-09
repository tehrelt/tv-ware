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

    private fun release(
        tag: String,
        draft: Boolean = false,
        prerelease: Boolean = false,
        asset: String? = "tv-launcher.apk",
    ): String {
        val assets = if (asset == null) {
            "[]"
        } else {
            """[{"name":"$asset","browser_download_url":"https://example.test/${tag.substringAfterLast('.')}.apk"}]"""
        }
        return """{"tag_name":"$tag","draft":$draft,"prerelease":$prerelease,"assets":$assets}"""
    }

    private fun releases(vararg items: String): String =
        items.joinToString(",", prefix = "[", postfix = "]")
}
