package nzbcast.server

import io.github.carterhudson.usenet.ktor.StreamRegistry
import kotlinx.coroutines.flow.Flow
import nzbcast.api.FrontendSettings
import nzbcast.api.MediaSegment
import nzbcast.api.NzbCore
import nzbcast.api.Outcome
import nzbcast.api.PlaybackPreferences
import nzbcast.api.ProbedMedia
import nzbcast.api.TrackChoice
import nzbcast.server.access.Access
import nzbcast.server.catalog.CatalogService
import nzbcast.server.library.LibraryChanges
import nzbcast.server.library.MyListStore
import nzbcast.server.library.ProgressStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.playback.MediaProbe
import nzbcast.server.playback.NextEpisodePrewarmer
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
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.catalog.TitleList
import nzbcast.shared.catalog.TitleOrder
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.catalog.TrendingList
import nzbcast.shared.library.ProgressReport
import nzbcast.shared.library.SeriesWatchedChange
import nzbcast.shared.library.WatchedChange
import nzbcast.shared.playback.PlayRequest
import nzbcast.shared.playback.PlayResult
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source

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
    private val nextEpisodePrewarmer: NextEpisodePrewarmer? = null,
    private val changes: LibraryChanges = LibraryChanges(),
    private val clampReleaseGroups: Boolean = true,
    private val externalSegmentsEnabled: Boolean = true,
    private val frontendSettings: FrontendSettings = FrontendSettings(),
) : NzbCore {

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
        nextEpisodePrewarmer?.maybePrewarm(report)
        if (!finished || !clampReleaseGroups) return
        val episode = report.target as? PlayTarget.Episode ?: return
        val sourceId = report.sourceId ?: return
        val releaseName = sources.item(sourceId)?.title ?: return
        val group = parseReleaseGroup(releaseName) ?: return
        seriesReleaseGroups.remember(
            tmdbId = episode.tmdbId,
            releaseGroup = group,
            seriesName = report.title.name,
        )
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
    ): List<MediaSegment> {
        if (!externalSegmentsEnabled) return emptyList()
        return segmentLookup?.segments(
            target = target,
            durationSeconds = durationSeconds,
        ).orEmpty()
    }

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
                preferHearingImpaired = current.preferHearingImpaired,
            ),
        )
    }

    override fun frontendSettings(): FrontendSettings = frontendSettings

    override fun streamPath(streamId: String): String = "/stream/$streamId"
}

private fun LanguagePreferences.toPlaybackPreferences(): PlaybackPreferences = PlaybackPreferences(
    audioLanguage = audio?.iso6392Code,
    subtitleLanguage = subtitles.iso6392Code,
    subtitlesAlways = subtitlesAlways,
)
