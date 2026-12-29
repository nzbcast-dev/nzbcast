package nzbcast.server.playback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import nzbcast.api.MediaTrack
import nzbcast.api.ProbedMedia
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNull

class MediaProbeTest {
    private val sampleMedia = ProbedMedia(
        container = "matroska",
        durationSeconds = 120.0,
        video = MediaTrack.Video(
            index = 0,
            codec = "h264",
        ),
        audio = emptyList(),
    )

    @Test
    fun `a probe that fails or returns null is tried again, then cached on success`() = runTest {
        val attempts = AtomicInteger(0)
        val probe = MediaProbe(
            streamSize = { 1024L },
            streamBaseUrl = "http://127.0.0.1:8700",
            runProbe = { _, _ ->
                when (attempts.incrementAndGet()) {
                    1 -> throw IOException("ffprobe missing")
                    2 -> throw IllegalStateException("bad output")
                    3 -> null
                    else -> sampleMedia
                }
            },
        )

        probe.use {
            assertNull(it.media("id"))
            assertFails { it.media("id") }
            assertNull(it.media("id"))
            assertEquals(
                expected = sampleMedia,
                actual = it.media("id"),
            )
            assertEquals(
                expected = sampleMedia,
                actual = it.media("id"),
            )
        }
        assertEquals(
            expected = 4,
            actual = attempts.get(),
        )
    }

    @Test
    fun `concurrent requests for the same stream share one probe`() = runTest {
        val attempts = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val probe = MediaProbe(
            streamSize = { 1024L },
            streamBaseUrl = "http://127.0.0.1:8700",
            runProbe = { _, _ ->
                attempts.incrementAndGet()
                started.complete(Unit)
                release.await()
                sampleMedia
            },
        )

        probe.use {
            val results = coroutineScope {
                val first = async { it.media("id") }
                started.await()
                val second = async(start = CoroutineStart.UNDISPATCHED) { it.media("id") }
                release.complete(Unit)
                listOf(first, second).awaitAll()
            }
            assertEquals(
                expected = listOf(sampleMedia, sampleMedia),
                actual = results,
            )
        }
        assertEquals(
            expected = 1,
            actual = attempts.get(),
        )
    }

    @Test
    fun `cancelling the first caller does not cancel a concurrent caller sharing the probe`() = runTest {
        val attempts = AtomicInteger(0)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val probe = MediaProbe(
            streamSize = { 1024L },
            streamBaseUrl = "http://127.0.0.1:8700",
            runProbe = { _, _ ->
                attempts.incrementAndGet()
                started.complete(Unit)
                release.await()
                sampleMedia
            },
        )

        probe.use {
            val secondResult = coroutineScope {
                val first = async { it.media("id") }
                started.await()
                val second = async(start = CoroutineStart.UNDISPATCHED) { it.media("id") }
                first.cancel()
                release.complete(Unit)
                second.await()
            }
            assertEquals(
                expected = sampleMedia,
                actual = secondResult,
            )
        }
        assertEquals(
            expected = 1,
            actual = attempts.get(),
        )
    }
}
