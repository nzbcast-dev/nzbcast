package nzbcast.server.playback

import io.github.carterhudson.usenet.NntpServer
import kotlin.test.Test
import kotlin.test.assertEquals

class BlockUsageTest {
    @Test
    fun `the line names each block account that supplied articles`() {
        assertEquals(
            expected = "Block accounts supplied 85 articles in the last minute: " +
                "news.block.example 80, eu.example.net 5",
            actual = blockUsageLine(
                blocks = listOf(
                    NntpServer(host = "news.block.example"),
                    NntpServer(host = "idle.example.net"),
                    NntpServer(host = "eu.example.net"),
                ),
                addedArticles = listOf(80, 0, 5),
                addedBytes = listOf(0, 0, 0),
            ),
        )
    }

    @Test
    fun `the line includes formatted bytes when supplied`() {
        assertEquals(
            expected = "Block accounts supplied 85 articles (62.5 MB) in the last minute: " +
                "news.block.example 80 (60.0 MB), eu.example.net 5 (2.5 MB)",
            actual = blockUsageLine(
                blocks = listOf(
                    NntpServer(host = "news.block.example"),
                    NntpServer(host = "idle.example.net"),
                    NntpServer(host = "eu.example.net"),
                ),
                addedArticles = listOf(80, 0, 5),
                addedBytes = listOf(60_000_000L, 0L, 2_500_000L),
            ),
        )
    }

    @Test
    fun `byte counts scale across B, KB, MB, and GB`() {
        assertEquals(
            expected = "0 B",
            actual = formatBlockBytes(0L),
        )
        assertEquals(
            expected = "512 B",
            actual = formatBlockBytes(512L),
        )
        assertEquals(
            expected = "12.5 KB",
            actual = formatBlockBytes(12_500L),
        )
        assertEquals(
            expected = "60.0 MB",
            actual = formatBlockBytes(60_000_000L),
        )
        assertEquals(
            expected = "1.42 GB",
            actual = formatBlockBytes(1_420_000_000L),
        )
    }
}
