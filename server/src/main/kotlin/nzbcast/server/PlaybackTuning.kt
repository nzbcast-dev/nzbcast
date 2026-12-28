package nzbcast.server

import nzbcast.server.settings.TuningSetting
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

/**
 * Advanced playback and library tuning knobs configured via server.env and the Playback tab's Advanced section.
 */
data class PlaybackTuning(
    /** Days before dead releases and unavailable titles expire on their own. */
    val failureTtlDays: Int = TuningSetting.FAILURE_TTL_DAYS.default,
    /** Share of a title's runtime past which it counts as watched (end credits). */
    val watchedPercent: Int = TuningSetting.WATCHED_PERCENT.default,
    /** Episode progress past which next-episode search warms in the background. */
    val prewarmPercent: Int = TuningSetting.PREWARM_PERCENT.default,
    /** Longer than ffprobe takes to read a release's header over Usenet, short enough to give up on a dead one. */
    val probeTimeoutSeconds: Int = TuningSetting.PROBE_TIMEOUT_SECONDS.default,
    /** Releases tried at once; the first that is ready plays and the others are cancelled. */
    val parallelAttempts: Int = TuningSetting.PARALLEL_ATTEMPTS.default,
) {
    val failureTtlMillis: Long
        get() = failureTtlDays.days.inWholeMilliseconds

    val watchedFraction: Double
        get() = watchedPercent / PERCENT_DIVISOR

    val prewarmFraction: Double
        get() = prewarmPercent / PERCENT_DIVISOR

    val probeTimeout: Duration
        get() = probeTimeoutSeconds.seconds
}

private const val PERCENT_DIVISOR = 100.0
