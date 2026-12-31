package nzbcast.server.playback

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.asCache
import com.sksamuel.aedile.core.expireAfterAccess
import io.github.carterhudson.usenet.ktor.StreamRegistry
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import nzbcast.api.ProbedMedia
import nzbcast.server.PlaybackTuning
import nzbcast.server.stats.StatsCollector
import java.io.Closeable
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

private val logger = KotlinLogging.logger {}
private const val MAX_PROBED_STREAMS = 256L
private val PROBE_CACHE_TTL = 2.hours

/** Reads what a registered stream holds with ffprobe, once per stream. */
class MediaProbe internal constructor(
    private val streamSize: (String) -> Long?,
    private val streamBaseUrl: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val probeTimeout: Duration = PlaybackTuning().probeTimeout,
    private val stats: StatsCollector? = null,
    private val runProbe: suspend (url: String, fallbackSizeBytes: Long) -> ProbedMedia? = { url, fallbackSizeBytes ->
        ffprobe(
            url = url,
            fallbackSizeBytes = fallbackSizeBytes,
            ioDispatcher = ioDispatcher,
            probeTimeout = probeTimeout,
        )
    },
) : Closeable {
    constructor(
        streams: StreamRegistry,
        streamBaseUrl: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        probeTimeout: Duration = PlaybackTuning().probeTimeout,
        stats: StatsCollector? = null,
    ) : this(
        streamSize = { id -> streams.get(id)?.size },
        streamBaseUrl = streamBaseUrl,
        ioDispatcher = ioDispatcher,
        probeTimeout = probeTimeout,
        stats = stats,
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    /** One probe per stream, shared by every request for it: a seek must not wait for ffprobe again. */
    private val probes = Caffeine.newBuilder()
        .maximumSize(MAX_PROBED_STREAMS)
        .expireAfterAccess(PROBE_CACHE_TTL)
        .asCache<String, ProbedMedia?>()

    /** Null for an id the server never handed out, a release ffprobe finds no video in, or ffprobe failing. */
    suspend fun media(id: String): ProbedMedia? {
        val fallbackSizeBytes = streamSize(id) ?: return null
        val url = "$streamBaseUrl/stream/$id"
        return probes.get(id) {
            scope.async {
                stats?.beginProbe(id)
                try {
                    runProbe(url, fallbackSizeBytes)
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: IOException) {
                    logger.error { "ffprobe failed: ${exception.message}" }
                    null
                } finally {
                    stats?.endProbe(id)
                }
            }.await()
        }
    }

    override fun close() {
        scope.cancel()
    }
}

private suspend fun ffprobe(
    url: String,
    fallbackSizeBytes: Long,
    ioDispatcher: CoroutineDispatcher,
    probeTimeout: Duration,
): ProbedMedia? = withContext(ioDispatcher) {
    val process = ProcessBuilder(
        "ffprobe",
        "-v",
        "error",
        "-show_format",
        "-show_streams",
        "-show_chapters",
        "-of",
        "json",
        url,
    )
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    // Killing ffprobe is what ends the blocking read below; interrupting the thread would not.
    val deadline = launch {
        delay(probeTimeout)
        process.destroyForcibly()
    }
    try {
        val output = runInterruptible(ioDispatcher) { process.inputStream.bufferedReader().readText() }
        parseProbedMedia(
            json = output,
            fallbackSizeBytes = fallbackSizeBytes,
        )
    } finally {
        deadline.cancel()
        process.destroyForcibly()
    }
}
