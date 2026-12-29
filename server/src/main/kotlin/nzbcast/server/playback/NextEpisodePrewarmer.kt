package nzbcast.server.playback

import com.github.benmanes.caffeine.cache.Caffeine
import com.sksamuel.aedile.core.expireAfterWrite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import nzbcast.api.Outcome
import nzbcast.server.PlaybackTuning
import nzbcast.server.catalog.CatalogService
import nzbcast.server.instantTicker
import nzbcast.server.library.nextEpisode
import nzbcast.server.sources.SourceService
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.library.ProgressReport
import nzbcast.shared.playback.PlayTarget
import java.time.Instant
import kotlin.time.Duration.Companion.minutes

private val PREWARM_COOLDOWN = 10.minutes
private const val MAX_TRACKED_EPISODES = 256

/**
 * Warms indexer searches for the next episode in the background once playback crosses [prewarmFraction].
 * Tracks recently warmed episodes in a bounded cache to avoid repeating work within [PREWARM_COOLDOWN].
 */
class NextEpisodePrewarmer(
    private val catalog: CatalogService,
    private val sources: SourceService,
    private val scope: CoroutineScope,
    clock: () -> Instant = Instant::now,
    maxTrackedEpisodes: Int = MAX_TRACKED_EPISODES,
    private val prewarmFraction: Double = PlaybackTuning().prewarmFraction,
) {
    private val prefetched = Caffeine.newBuilder()
        .maximumSize(maxTrackedEpisodes.toLong())
        .expireAfterWrite(PREWARM_COOLDOWN)
        .ticker(instantTicker(clock))
        .build<PlayTarget.Episode, Boolean>()

    fun maybePrewarm(report: ProgressReport) {
        val episode = report.target as? PlayTarget.Episode ?: return
        if (report.durationSeconds <= 0) return
        if (report.positionSeconds < report.durationSeconds * prewarmFraction) return
        if (prefetched.asMap().putIfAbsent(episode, true) != null) return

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
}
