package nzbcast.server

import io.github.carterhudson.usenet.ktor.StreamRegistry
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.Flow
import nzbcast.api.FrontendSettings
import nzbcast.api.MediaSegment
import nzbcast.api.NzbCore
import nzbcast.api.Outcome
import nzbcast.api.PlaybackPreferences
import nzbcast.api.ProbedMedia
import nzbcast.api.TrackChoice
import nzbcast.api.TrackSelection
import nzbcast.server.access.Access
import nzbcast.server.catalog.AnimeSeasonResolver
import nzbcast.server.catalog.CatalogService
import nzbcast.server.catalog.tmdbTargetOrNull
import nzbcast.server.library.DisplayPreferencesStore
import nzbcast.server.library.LibraryChanges
import nzbcast.server.library.MyListStore
import nzbcast.server.library.ProgressStore
import nzbcast.server.library.SeriesReleaseGroupStore
import nzbcast.server.library.SeriesTrackSelectionStore
import nzbcast.server.playback.MediaProbe
import nzbcast.server.playback.NextEpisodePrewarmer
import nzbcast.server.playback.PlaybackService
import nzbcast.server.playback.segments.SegmentLookupService
import nzbcast.server.sources.Language
import nzbcast.server.sources.LanguagePreferences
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
import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.PlayRequest
import nzbcast.shared.playback.PlayResult
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.playback.Source

private val logger = KotlinLogging.logger {}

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
    private val playbackPreferences: PlaybackPreferencesStore = PlaybackPreferencesStore(
        initialLanguages = LanguagePreferences(
            audio = null,
            subtitles = Language.ENGLISH,
            subtitlesAlways = false,
        ),
    ),
    private val displayPreferences: DisplayPreferencesStore? = null,
    private val segmentLookup: SegmentLookupService? = null,
    private val nextEpisodePrewarmer: NextEpisodePrewarmer? = null,
    private val changes: LibraryChanges = LibraryChanges(),
    private val clampReleaseGroups: Boolean = true,
    private val externalSegmentsEnabled: Boolean = true,
    private val frontendSettings: FrontendSettings = FrontendSettings(),
    private val animeSeasons: AnimeSeasonResolver? = null,
    private val seriesTracks: SeriesTrackSelectionStore? = null,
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
        val tmdbTarget = animeSeasons.tmdbTargetOrNull(report.target)
        if (tmdbTarget == null) {
            logger.warn { "Skipping progress write for ${report.target}: seasonal anime layout unavailable" }
            return
        }

        val finished = progress.record(report.copy(target = tmdbTarget))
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

    override suspend fun setWatched(change: WatchedChange) {
        val tmdbTarget = animeSeasons.tmdbTargetOrNull(change.target)
        if (tmdbTarget == null) {
            logger.warn { "Skipping watched write for ${change.target}: seasonal anime layout unavailable" }
            return
        }

        progress.setWatched(change.copy(target = tmdbTarget))
    }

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

    override suspend fun sources(
        target: PlayTarget,
        client: ClientCapabilities,
    ): Outcome<List<Source>> = sources.sources(
        target = target,
        client = client,
    )

    override suspend fun play(request: PlayRequest): PlayResult = playback.play(request)

    override fun isStreaming(streamId: String): Boolean = streams.get(streamId) != null

    override suspend fun probe(streamId: String): Outcome<ProbedMedia?> = mediaProbe.media(streamId)

    override suspend fun segments(
        episode: PlayTarget.Episode,
        durationSeconds: Double,
    ): List<MediaSegment> {
        if (!externalSegmentsEnabled) return emptyList()
        return segmentLookup?.segments(
            episode = episode,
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

    override suspend fun rememberTrackSelection(
        target: PlayTarget,
        selection: TrackSelection,
    ) {
        val episode = target as? PlayTarget.Episode ?: return
        val store = seriesTracks ?: return
        (val rememberAudioSelections, val rememberSubtitleSelections) = playbackPreferences.behavior()

        val audioLanguage = selection.audioLanguage.takeIf { rememberAudioSelections }
        if (audioLanguage != null) {
            store.rememberAudio(
                tmdbId = episode.tmdbId,
                audioLanguage = audioLanguage,
                playingSubtitle = selection.playingSubtitle.takeIf { rememberSubtitleSelections },
                seriesName = selection.seriesName,
            )
        }

        val subtitle = selection.subtitle.takeIf { rememberSubtitleSelections }
        if (subtitle != null) {
            store.rememberSubtitle(
                tmdbId = episode.tmdbId,
                subtitle = subtitle,
                audioLanguage = selection.playingAudioLanguage,
                seriesName = selection.seriesName,
            )
        }
    }

    override fun playbackPreferences(): PlaybackPreferences =
        playbackPreferences.toPlaybackPreferences()

    override suspend fun updatePlaybackPreferences(preferences: PlaybackPreferences) {
        val current = playbackPreferences.languages()
        val audio = if (preferences.audioLanguage.isNullOrBlank()) {
            null
        } else {
            Language.fromTrackCode(preferences.audioLanguage) ?: current.audio
        }
        val subtitles = Language.fromTrackCode(preferences.subtitleLanguage) ?: current.subtitles

        playbackPreferences.update(
            languages = LanguagePreferences(
                audio = audio,
                subtitles = subtitles,
                subtitlesAlways = preferences.subtitlesAlways,
                preferHearingImpaired = current.preferHearingImpaired,
            ),
            behavior = PlaybackBehavior(
                enableNextEpisodeAutoPlay = preferences.enableNextEpisodeAutoPlay,
                hidePlayedInLatest = preferences.hidePlayedInLatest,
                rememberAudioSelections = preferences.rememberAudioSelections,
                rememberSubtitleSelections = preferences.rememberSubtitleSelections,
            ),
        )
    }

    override suspend fun displayPreferences(
        id: String,
        client: String,
    ): String? = displayPreferences?.get(
        id = id,
        client = client,
    )

    override suspend fun saveDisplayPreferences(
        id: String,
        client: String,
        payload: String,
    ) {
        displayPreferences?.save(
            id = id,
            client = client,
            payload = payload,
        )
    }

    override suspend fun userConfiguration(): String? = displayPreferences?.getUserConfiguration()

    override suspend fun saveUserConfiguration(payload: String) {
        displayPreferences?.saveUserConfiguration(payload)
    }

    override suspend fun watchedTitleIds(type: MediaType): Set<Int> = progress.watchedTitleIds(type)

    override fun frontendSettings(): FrontendSettings = frontendSettings

    override fun streamPath(streamId: String): String = "/stream/$streamId"
}

private fun PlaybackPreferencesStore.toPlaybackPreferences(): PlaybackPreferences {
    val [languages, behavior] = current()
    return PlaybackPreferences(
        audioLanguage = languages.audio?.iso6392Code,
        subtitleLanguage = languages.subtitles.iso6392Code,
        subtitlesAlways = languages.subtitlesAlways,
        enableNextEpisodeAutoPlay = behavior.enableNextEpisodeAutoPlay,
        hidePlayedInLatest = behavior.hidePlayedInLatest,
        rememberAudioSelections = behavior.rememberAudioSelections,
        rememberSubtitleSelections = behavior.rememberSubtitleSelections,
    )
}
