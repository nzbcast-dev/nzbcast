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
import nzbcast.api.Outcome
import nzbcast.api.ProbedMedia
import nzbcast.server.PlaybackTuning
import nzbcast.server.stats.StatsCollector
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

private val logger = KotlinLogging.logger {}

/** The tool's name, which is also the command that finds it on `PATH`. */
internal const val FFPROBE = "ffprobe"

private const val MAX_PROBED_STREAMS = 256L
private val PROBE_CACHE_TTL = 2.hours

/** Far longer than printing a version takes, even on a busy machine. */
private const val VERSION_TIMEOUT_SECONDS = 10L
private const val VERSION_FLAG = "-version"

/** Reads what a registered stream holds with ffprobe, once per stream. */
class MediaProbe internal constructor(
    private val streamSize: (String) -> Long?,
    private val streamBaseUrl: String,
    private val ffprobeCommand: String = FFPROBE,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val probeTimeout: Duration = PlaybackTuning().probeTimeout,
    private val stats: StatsCollector? = null,
    private val runProbe: suspend (url: String, fallbackSizeBytes: Long) -> ProbedMedia? = { url, fallbackSizeBytes ->
        ffprobe(
            command = ffprobeCommand,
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
        ffprobeCommand: String,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        probeTimeout: Duration = PlaybackTuning().probeTimeout,
        stats: StatsCollector? = null,
    ) : this(
        streamSize = { id -> streams.get(id)?.size },
        streamBaseUrl = streamBaseUrl,
        ffprobeCommand = ffprobeCommand,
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

    /**
     * Null for an id the server never handed out, a release ffprobe finds no video in, or ffprobe failing to read it.
     * [Outcome.Unavailable], which is never cached, when ffprobe is missing or broken.
     */
    suspend fun media(id: String): Outcome<ProbedMedia?> {
        val fallbackSizeBytes = streamSize(id) ?: return Outcome.Ok(null)

        return try {
            Outcome.Ok(
                probedOnce(
                    id = id,
                    fallbackSizeBytes = fallbackSizeBytes,
                ),
            )
        } catch (exception: FfprobeUnusableException) {
            val reason = exception.message.orEmpty()
            logUnusable(reason)

            Outcome.Unavailable(
                service = FFPROBE,
                reason = reason,
            )
        }
    }

    /** Logs an error when ffprobe is missing or broken, so it is known before a viewer presses play. */
    suspend fun reportIfUnusable() {
        val usable = isFfprobeUsable(
            command = ffprobeCommand,
            ioDispatcher = ioDispatcher,
        )
        if (usable) return

        logUnusable("\"$ffprobeCommand $VERSION_FLAG\" failed")
    }

    private fun logUnusable(reason: String) {
        logger.error { "Nothing can play until ffprobe runs: $reason" }
    }

    private suspend fun probedOnce(
        id: String,
        fallbackSizeBytes: Long,
    ): ProbedMedia? {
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
    command: String,
    url: String,
    fallbackSizeBytes: Long,
    ioDispatcher: CoroutineDispatcher,
    probeTimeout: Duration,
): ProbedMedia? = withContext(ioDispatcher) {
    val process = startFfprobe(
        command = command,
        url = url,
    )

    // Killing ffprobe is what ends the blocking read below; interrupting the thread would not.
    val deadline = launch {
        delay(probeTimeout)
        process.destroyForcibly()
    }

    try {
        val output = runInterruptible(ioDispatcher) { process.inputStream.bufferedReader().readText() }
        val exitCode = runInterruptible(ioDispatcher) { process.waitFor() }

        val media = parseProbedMedia(
            json = output,
            fallbackSizeBytes = fallbackSizeBytes,
        )

        // A bad release and a broken ffprobe can exit alike, so a failure is the release's only if ffprobe works.
        val usable = media != null || exitCode == 0 || isFfprobeUsable(
            command = command,
            ioDispatcher = ioDispatcher,
        )
        if (!usable) {
            throw FfprobeUnusableException("$command exited with $exitCode, and cannot print its version either")
        }

        media
    } finally {
        deadline.cancel()
        process.destroyForcibly()
    }
}

private fun startFfprobe(
    command: String,
    url: String,
): Process = try {
    ProcessBuilder(
        command,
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
} catch (exception: IOException) {
    throw FfprobeUnusableException(
        message = exception.message ?: "$command did not start",
        cause = exception,
    )
}

/** Whether ffprobe is there and works, judged by whether it can print its version. */
private suspend fun isFfprobeUsable(
    command: String,
    ioDispatcher: CoroutineDispatcher,
): Boolean = runInterruptible(ioDispatcher) {
    val process = try {
        ProcessBuilder(
            command,
            VERSION_FLAG,
        )
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    } catch (_: IOException) {
        return@runInterruptible false
    }

    try {
        process.waitFor(VERSION_TIMEOUT_SECONDS, TimeUnit.SECONDS) && process.exitValue() == 0
    } finally {
        process.destroyForcibly()
    }
}
