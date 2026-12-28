package nzbcast.server

import io.github.carterhudson.usenet.ktor.StreamRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import nzbcast.api.MediaSegment
import nzbcast.api.NzbCore
import nzbcast.api.Outcome
import nzbcast.api.PlaybackPreferences
import nzbcast.api.ProbedMedia
import nzbcast.shared.playback.PlayTarget
import nzbcast.api.TrackChoice
import nzbcast.server.catalog.CatalogService
import nzbcast.server.catalog.LibraryChanges
import nzbcast.server.library.MyListStore
import nzbcast.server.library.ProgressStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.nextEpisode
import nzbcast.server.playback.MediaProbe
import nzbcast.server.playback.PlaybackService
import nzbcast.server.playback.segments.SegmentLookupService
import nzbcast.server.sources.Language
import nzbcast.server.sources.LanguagePreferences
import nzbcast.server.sources.LanguagePreferencesStore
import nzbcast.server.sources.SourceService
import nzbcast.server.sources.parseReleaseGroup
import nzbcast.shared.catalog.AnimeFilter
import nzbcast.shared.catalog.EpisodeSummary
import nzbcast.shared.catalog.Genre
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.playback.PlayRequest
import nzbcast.shared.playback.PlayResult
import nzbcast.shared.playback.Source
import nzbcast.shared.library.ProgressReport
import nzbcast.shared.library.SeriesWatchedChange
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.catalog.TitleList
import nzbcast.shared.catalog.TitleOrder
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.catalog.TrendingList
import nzbcast.shared.library.WatchedChange
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

private const val PREWARM_FRACTION = 0.85
private val PREWARM_COOLDOWN: Duration = Duration.ofMinutes(10)

/** The server's services as a frontend sees them. */
class ServerCore(
    private val catalog: CatalogService,
    private val progress: ProgressStore,
    private val myList: MyListStore,
    private val playback: PlaybackService,
    private val sources: SourceService,
    private val seriesReleaseGroups: SeriesReleaseGroupStore,
    private val streams: StreamRegistry,
    private val mediaProbe: MediaProbe,
    private val access: Access,
    private val languagePreferences: LanguagePreferencesStore = LanguagePreferencesStore(
        initial = LanguagePreferences(
            audio = null,
            subtitles = Language.ENGLISH,
            subtitlesAlways = false,
        ),
    ),
    private val segmentLookup: SegmentLookupService? = null,
    private val prewarmNextEpisode: Boolean = true,
    private val backgroundScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Instant = Instant::now,
    private val changes: LibraryChanges = LibraryChanges(),
) : NzbCore {
    private val prefetchedAt = ConcurrentHashMap<PlayTarget.Episode, Instant>()

    override val libraryChanges: Flow<Unit>
        get() = changes.events

    override suspend fun signIn(password: String): String? = access.signIn(password)

    override fun isSignedIn(token: String?): Boolean = access.isSignedIn(token)

    override suspend fun trending(list: TrendingList): Outcome<List<TitleSummary>> = catalog.trending(list)

    override suspend fun genres(type: MediaType?): Outcome<List<Genre>> = catalog.genres(type)

    override suspend fun byGenres(
        type: MediaType,
        genreIds: List<Int>,
        anime: AnimeFilter,
        order: TitleOrder,
        count: Int,
    ): Outcome<TitleList> = catalog.byGenres(
        type = type,
        genreIds = genreIds,
        anime = anime,
        order = order,
        count = count,
    )

    override suspend fun search(
        query: String,
        type: MediaType?,
        genreIds: List<Int>,
        count: Int,
    ): Outcome<TitleList> = catalog.search(
        query = query,
        type = type,
        genreIds = genreIds,
        count = count,
    )

    override suspend fun detail(
        type: MediaType,
        tmdbId: Int,
    ): Outcome<TitleDetail> = catalog.detail(
        type = type,
        tmdbId = tmdbId,
    )

    override suspend fun episodes(
        tmdbId: Int,
        season: Int,
    ): Outcome<List<EpisodeSummary>> = catalog.episodes(
        showId = tmdbId,
        season = season,
    )

    override suspend fun continueWatching(): List<TitleSummary> = progress.continueWatching()

    override suspend fun recordProgress(report: ProgressReport) {
        val finished = progress.record(report)
        maybePrewarmNextEpisode(report)
        if (!finished) return
        val episode = report.target as? PlayTarget.Episode ?: return
        val sourceId = report.sourceId ?: return
        val releaseName = sources.item(sourceId)?.title ?: return
        val group = parseReleaseGroup(releaseName) ?: return
        seriesReleaseGroups.remember(
            tmdbId = episode.tmdbId,
            releaseGroup = group,
        )
    }

    private fun maybePrewarmNextEpisode(report: ProgressReport) {
        if (!prewarmNextEpisode) return
        val episode = report.target as? PlayTarget.Episode ?: return
        if (report.durationSeconds <= 0) return
        if (report.positionSeconds < report.durationSeconds * PREWARM_FRACTION) return
        val now = clock()
        val previous = prefetchedAt[episode]
        if (previous != null && Duration.between(previous, now) < PREWARM_COOLDOWN) return
        val claimed = if (previous == null) {
            prefetchedAt.putIfAbsent(episode, now) == null
        } else {
            prefetchedAt.replace(episode, previous, now)
        }
        if (!claimed) return
        backgroundScope.launch {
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

    override suspend fun setWatched(change: WatchedChange) = progress.setWatched(change)

    override suspend fun setSeriesWatched(change: SeriesWatchedChange): Outcome<Unit> = catalog.setSeriesWatched(change)

    override suspend fun hideFromContinueWatching(
        type: MediaType,
        tmdbId: Int,
    ) = progress.hideFromContinueWatching(
        type = type,
        tmdbId = tmdbId,
    )

    override suspend fun myList(): List<TitleSummary> = myList.all()

    override suspend fun addToMyList(title: TitleSummary) = myList.add(title)

    override suspend fun removeFromMyList(
        type: MediaType,
        tmdbId: Int,
    ) = myList.remove(
        type = type,
        tmdbId = tmdbId,
    )

    override suspend fun sources(target: PlayTarget): Outcome<List<Source>> = sources.sources(target)

    override suspend fun play(request: PlayRequest): PlayResult = playback.play(request)

    override fun isStreaming(streamId: String): Boolean = streams.get(streamId) != null

    override suspend fun probe(streamId: String): ProbedMedia? = mediaProbe.media(streamId)

    override suspend fun segments(
        target: PlayTarget,
        durationSeconds: Double,
    ): List<MediaSegment> = segmentLookup?.segments(
        target = target,
        durationSeconds = durationSeconds,
    ).orEmpty()

    override suspend fun chooseTracks(
        target: PlayTarget,
        media: ProbedMedia,
    ): TrackChoice? = playback.chooseTracks(
        target = target,
        media = media,
    )

    override fun playbackPreferences(): PlaybackPreferences =
        languagePreferences.current().toPlaybackPreferences()

    override suspend fun updatePlaybackPreferences(preferences: PlaybackPreferences) {
        val current = languagePreferences.current()
        val audio = if (preferences.audioLanguage.isNullOrBlank()) {
            null
        } else {
            Language.fromTrackCode(preferences.audioLanguage) ?: current.audio
        }
        val subtitles = Language.fromTrackCode(preferences.subtitleLanguage) ?: current.subtitles

        languagePreferences.update(
            LanguagePreferences(
                audio = audio,
                subtitles = subtitles,
                subtitlesAlways = preferences.subtitlesAlways,
            ),
        )
    }

    override fun streamPath(streamId: String): String = "/stream/$streamId"
}

private fun LanguagePreferences.toPlaybackPreferences(): PlaybackPreferences = PlaybackPreferences(
    audioLanguage = audio?.iso6392Code,
    subtitleLanguage = subtitles.iso6392Code,
    subtitlesAlways = subtitlesAlways,
)
