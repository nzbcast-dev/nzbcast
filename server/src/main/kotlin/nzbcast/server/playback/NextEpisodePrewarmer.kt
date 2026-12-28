package nzbcast.server.playback

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nzbcast.api.Outcome
import nzbcast.server.PlaybackTuning
import nzbcast.server.catalog.CatalogService
import nzbcast.server.library.nextEpisode
import nzbcast.server.sources.SourceService
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.library.ProgressReport
import nzbcast.shared.playback.PlayTarget
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

private val PREWARM_COOLDOWN: Duration = Duration.ofMinutes(10)
private const val MAX_TRACKED_EPISODES = 256

/**
 * Warms indexer searches for the next episode in the background once playback crosses [prewarmFraction].
 * Tracks recently warmed episodes in a bounded map to avoid repeating work within [PREWARM_COOLDOWN].
 */
class NextEpisodePrewarmer(
    private val catalog: CatalogService,
    private val sources: SourceService,
    private val scope: CoroutineScope,
    private val clock: () -> Instant = Instant::now,
    private val maxTrackedEpisodes: Int = MAX_TRACKED_EPISODES,
    private val prewarmFraction: Double = PlaybackTuning().prewarmFraction,
) {
    private val prefetchedAt = ConcurrentHashMap<PlayTarget.Episode, Instant>()

    fun maybePrewarm(report: ProgressReport) {
        val episode = report.target as? PlayTarget.Episode ?: return
        if (report.durationSeconds <= 0) return
        if (report.positionSeconds < report.durationSeconds * prewarmFraction) return

        val now = clock()
        if (!claimCooldown(episode = episode, now = now)) return

        scope.launch {
            try {
                val show = (
                    catalog.detail(
                        type = MediaType.SHOW,
                        tmdbId = episode.tmdbId,
                    ) as? Outcome.Ok
                )?.value ?: return@launch
                val next = nextEpisode(
                    current = episode,
                    seasons = show.seasons,
                ) ?: return@launch
                sources.warm(next)
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                // Best-effort background warm-up; ignore failures quietly.
            }
        }
    }

    private fun claimCooldown(
        episode: PlayTarget.Episode,
        now: Instant,
    ): Boolean {
        val previous = prefetchedAt[episode]
        if (previous != null && Duration.between(previous, now) < PREWARM_COOLDOWN) return false

        val claimed = if (previous == null) {
            prefetchedAt.putIfAbsent(episode, now) == null
        } else {
            prefetchedAt.replace(episode, previous, now)
        }
        if (!claimed) return false

        pruneIfNeeded(now)
        return true
    }

    private fun pruneIfNeeded(now: Instant) {
        if (prefetchedAt.size <= maxTrackedEpisodes) return

        prefetchedAt.entries.removeIf { (_, timestamp) ->
            Duration.between(timestamp, now) >= PREWARM_COOLDOWN
        }
        while (prefetchedAt.size > maxTrackedEpisodes) {
            val oldest = prefetchedAt.entries.minByOrNull { it.value } ?: break
            prefetchedAt.remove(oldest.key, oldest.value)
        }
    }
}
