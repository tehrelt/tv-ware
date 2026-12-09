package com.tvware.launcher.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class SpicyLyricsTest {

    @Test
    fun extractDirectTrackIdRecognizesSpotifyIsrcAndAppleIds() {
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", extractDirectTrackId("spotify:track:4uLU6hMCjMI75M1A2tKUQC"))
        assertEquals(
            "4uLU6hMCjMI75M1A2tKUQC",
            extractDirectTrackId("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=12345"),
        )
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", extractDirectTrackId("4uLU6hMCjMI75M1A2tKUQC"))
        assertEquals("USAAA0000001", extractDirectTrackId("us-aaa-00-00001"))
        assertEquals("1440857781", extractDirectTrackId("1440857781"))
        assertNull(extractDirectTrackId("Midnight City"))
        assertNull(extractDirectTrackId("   "))
        assertNull(extractDirectTrackId(null))
    }

    @Test
    fun parseSpicyLyricsResponseParsesSyllableLineAndStatic() {
        val syllableJson = """
            {
              "Status": 200,
              "Body": {
                "id": "track123",
                "Type": "Syllable",
                "source": "spicy_lyrics",
                "UploadAttribution": {
                  "Uploader": { "username": "alice" }
                },
                "Content": [
                  {
                    "Type": "Vocal",
                    "OppositeAligned": true,
                    "Lead": {
                      "StartTime": 1.25,
                      "EndTime": 3.5,
                      "Syllables": [
                        { "Text": "Hel", "IsPartOfWord": true, "StartTime": 1.25, "EndTime": 1.6 },
                        { "Text": "lo", "IsPartOfWord": false, "StartTime": 1.6, "EndTime": 2.1 },
                        { "Text": "world", "IsPartOfWord": false, "StartTime": 2.2, "EndTime": 3.5 }
                      ]
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val syllable = parseSpicyLyricsResponse(syllableJson, "fallback")
        assertNotNull(syllable)
        assertEquals("track123", syllable!!.trackId)
        assertEquals(LyricsSyncType.SYLLABLE, syllable.syncType)
        assertEquals(1, syllable.lines.size)
        assertEquals("Hello world", syllable.lines[0].text)
        assertEquals(1250L, syllable.lines[0].startMs)
        assertEquals(3500L, syllable.lines[0].endMs)
        assertTrue(syllable.lines[0].isOppositeAligned)
        assertEquals(3, syllable.lines[0].syllables.size)
        assertEquals("Spicy Lyrics · @alice", syllable.attribution)

        val lineJson = """
            {
              "Status": 200,
              "Body": {
                "id": "track456",
                "Type": "Line",
                "source": "apple_music",
                "Content": [
                  { "Text": "First line", "StartTime": 2.0, "EndTime": 5.0 },
                  { "Text": "Second line", "StartTime": 5.5, "EndTime": 9.0, "OppositeAligned": true }
                ]
              }
            }
        """.trimIndent()

        val line = parseSpicyLyricsResponse(lineJson, "fallback")
        assertNotNull(line)
        assertEquals(LyricsSyncType.LINE, line!!.syncType)
        assertEquals(2, line.lines.size)
        assertEquals(2000L, line.lines[0].startMs)
        assertTrue(line.lines[1].isOppositeAligned)
        assertEquals("Apple Music", line.attribution)

        val staticJson = """
            {
              "Status": 200,
              "Body": {
                "id": "track789",
                "Type": "Static",
                "Content": [
                  { "Text": "Untimed line" }
                ]
              }
            }
        """.trimIndent()

        val staticData = parseSpicyLyricsResponse(staticJson, "fallback")
        assertNotNull(staticData)
        assertEquals(LyricsSyncType.STATIC, staticData!!.syncType)
        assertEquals("Untimed line", staticData.lines[0].text)
    }

    @Test
    fun findActiveLyricLineIndexTracksPositionAndStaticMode() {
        val lines = listOf(
            LyricLine("Line 1", startMs = 1000L, endMs = 3000L),
            LyricLine("Line 2", startMs = 4000L, endMs = 7000L),
        )
        assertEquals(-1, findActiveLyricLineIndex(lines, 500L, LyricsSyncType.LINE))
        assertEquals(0, findActiveLyricLineIndex(lines, 1500L, LyricsSyncType.LINE))
        assertEquals(0, findActiveLyricLineIndex(lines, 3500L, LyricsSyncType.LINE))
        assertEquals(1, findActiveLyricLineIndex(lines, 4000L, LyricsSyncType.LINE))
        assertEquals(-1, findActiveLyricLineIndex(lines, 4000L, LyricsSyncType.STATIC))
    }

    @Test
    fun parseSpicyLyricsResponseParsesBackgroundVocalGroups() {
        val json = """
            {
              "Status": 200,
              "Body": {
                "id": "bg",
                "Type": "Syllable",
                "Content": [
                  {
                    "Type": "Vocal",
                    "OppositeAligned": false,
                    "Lead": {
                      "StartTime": 1.0,
                      "EndTime": 3.0,
                      "Syllables": [
                        { "Text": "Lead", "IsPartOfWord": false, "StartTime": 1.0, "EndTime": 3.0 }
                      ]
                    },
                    "Background": [
                      {
                        "StartTime": 1.5,
                        "EndTime": 2.5,
                        "Syllables": [
                          { "Text": "(oh", "IsPartOfWord": false, "StartTime": 1.5, "EndTime": 2.5 }
                        ]
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()

        val data = parseSpicyLyricsResponse(json, "fallback")
        assertNotNull(data)
        assertEquals(2, data!!.lines.size)
        assertFalse(data.lines[0].isBackground)
        assertTrue(data.lines[1].isBackground)
        assertEquals("(oh", data.lines[1].text)
        assertEquals(1500L, data.lines[1].startMs)
        assertEquals(2500L, data.lines[1].endMs)
    }

    @Test
    fun findActiveLyricGroupFindsBackgroundsParallelAndNext() {
        val lines = listOf(
            LyricLine("Lead", startMs = 1_000L, endMs = 5_000L),
            LyricLine("(oh)", startMs = 2_000L, endMs = 4_000L, isBackground = true),
            LyricLine("Next", startMs = 6_000L, endMs = 8_000L),
        )
        assertEquals(
            ActiveLyricGroup(0, listOf(1), -1, 2),
            findActiveLyricGroup(lines, 3_000L, LyricsSyncType.LINE),
        )
        // The backing phrase shows with its lead before its own start time.
        assertEquals(
            ActiveLyricGroup(0, listOf(1), -1, 2),
            findActiveLyricGroup(lines, 1_500L, LyricsSyncType.LINE),
        )
        // It also stays under the lead after it has finished singing.
        assertEquals(
            ActiveLyricGroup(0, listOf(1), -1, 2),
            findActiveLyricGroup(lines, 5_000L, LyricsSyncType.LINE),
        )
        assertEquals(
            ActiveLyricGroup(2, emptyList(), -1, -1),
            findActiveLyricGroup(lines, 6_000L, LyricsSyncType.LINE),
        )
        assertEquals(
            ActiveLyricGroup(-1, emptyList(), -1, -1),
            findActiveLyricGroup(lines, 500L, LyricsSyncType.LINE),
        )

        val duet = listOf(
            LyricLine("A", startMs = 0L, endMs = 4_000L),
            LyricLine("B", startMs = 2_000L, endMs = 6_000L, isOppositeAligned = true),
            LyricLine("Next", startMs = 7_000L, endMs = 9_000L),
        )
        assertEquals(
            ActiveLyricGroup(0, emptyList(), 1, 2),
            findActiveLyricGroup(duet, 3_000L, LyricsSyncType.LINE),
        )

        val overlappingMain = listOf(
            LyricLine("A", startMs = 0L, endMs = 4_000L),
            LyricLine("B", startMs = 3_000L, endMs = 6_000L),
            LyricLine("C", startMs = 7_000L, endMs = 9_000L),
        )
        // The line that started last takes over even while the previous one
        // still has a later end time.
        assertEquals(
            ActiveLyricGroup(1, emptyList(), -1, 2),
            findActiveLyricGroup(overlappingMain, 3_500L, LyricsSyncType.LINE),
        )

        val backgroundOutlivesLead = listOf(
            LyricLine("Lead", startMs = 0L, endMs = 2_000L),
            LyricLine("(bg)", startMs = 1_500L, endMs = 4_000L, isBackground = true),
            LyricLine("Next", startMs = 5_000L, endMs = 7_000L),
        )
        assertEquals(
            ActiveLyricGroup(0, listOf(1), -1, 2),
            findActiveLyricGroup(backgroundOutlivesLead, 3_000L, LyricsSyncType.LINE),
        )
    }

    @Test
    fun findLyricsIdleGapCoversIntroAndLongBreaks() {
        val lines = listOf(
            LyricLine("A", startMs = 4_000L, endMs = 6_000L),
            LyricLine("(bg)", startMs = 5_000L, endMs = 7_000L, isBackground = true),
            LyricLine("B", startMs = 10_000L, endMs = 12_000L),
        )
        assertEquals(
            LyricsIdleGap(0L, 4_000L, 0),
            findLyricsIdleGap(lines, 500L, LyricsSyncType.LINE),
        )
        assertNull(findLyricsIdleGap(lines, 4_500L, LyricsSyncType.LINE))
        // The background outlives the lead, so the break starts after it ends.
        assertEquals(
            LyricsIdleGap(7_000L, 10_000L, 2),
            findLyricsIdleGap(lines, 8_000L, LyricsSyncType.LINE),
        )
        assertNull(findLyricsIdleGap(lines, 8_000L, LyricsSyncType.STATIC))

        val shortGap = listOf(
            LyricLine("A", startMs = 0L, endMs = 6_000L),
            LyricLine("B", startMs = 7_000L, endMs = 9_000L),
        )
        assertNull(findLyricsIdleGap(shortGap, 6_500L, LyricsSyncType.LINE))
    }

    @Test
    fun clientSearchesByTitleArtistCachesResultAndHandlesAuthError() = runBlocking {
        val requests = AtomicInteger(0)
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { client ->
                    val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.ISO_8859_1))
                    val requestLine = reader.readLine() ?: return@use
                    val headers = mutableMapOf<String, String>()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        val idx = line.indexOf(':')
                        if (idx > 0) {
                            headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                        }
                    }
                    requests.incrementAndGet()
                    val path = requestLine.split(' ').getOrNull(1).orEmpty()
                    val auth = headers["authorization"]
                    val (status, body) = when {
                        path.startsWith("/v1/tracks/search") -> {
                            assertEquals("Bearer sl_test_key", auth)
                            200 to """{"Status":200,"Body":{"results":[{"id":"4uLU6hMCjMI75M1A2tKUQC"}]}}"""
                        }
                        path == "/v1/lyrics/4uLU6hMCjMI75M1A2tKUQC" && auth == "Bearer bad_key" -> {
                            401 to ""
                        }
                        path == "/v1/lyrics/4uLU6hMCjMI75M1A2tKUQC" -> {
                            200 to """{"Status":200,"Body":{"id":"4uLU6hMCjMI75M1A2tKUQC","Type":"Line","Content":[{"Text":"Never gonna give you up","StartTime":1.0,"EndTime":4.0}]}}"""
                        }
                        else -> 404 to ""
                    }
                    val bytes = body.toByteArray(StandardCharsets.UTF_8)
                    val respHeader = "HTTP/1.1 $status OK\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    client.getOutputStream().apply {
                        write(respHeader.toByteArray(StandardCharsets.ISO_8859_1))
                        if (bytes.isNotEmpty()) write(bytes)
                        flush()
                    }
                }
            }
        }
        try {
            val client = SpicyLyricsClient(baseUrl = "http://127.0.0.1:${server.localPort}")
            val first = client.fetchLyrics(
                apiKey = "sl_test_key",
                mediaId = null,
                title = "Never Gonna Give You Up",
                artist = "Rick Astley",
                album = "",
                durationMs = 213_000L,
            )
            assertTrue(first is LyricsState.Ready)
            assertEquals(2, requests.get())

            val cached = client.fetchLyrics(
                apiKey = "sl_test_key",
                mediaId = null,
                title = "Never Gonna Give You Up",
                artist = "Rick Astley",
                album = "",
                durationMs = 213_000L,
            )
            assertTrue(cached is LyricsState.Ready)
            assertEquals(2, requests.get())

            val unauthorized = client.fetchLyrics(
                apiKey = "bad_key",
                mediaId = "spotify:track:4uLU6hMCjMI75M1A2tKUQC",
                title = "Never Gonna Give You Up",
                artist = "Rick Astley",
                album = "",
                durationMs = 213_000L,
            )
            assertTrue(unauthorized is LyricsState.Error)
        } finally {
            runCatching { server.close() }
            worker.join(1_000)
        }
    }
}
