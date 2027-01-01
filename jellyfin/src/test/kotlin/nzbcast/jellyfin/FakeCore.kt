package nzbcast.jellyfin

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import nzbcast.api.FrontendSettings
import nzbcast.api.MediaSegment
import nzbcast.api.NzbCore
import nzbcast.api.Outcome
import nzbcast.api.PlaybackPreferences
import nzbcast.api.ProbedMedia
import nzbcast.api.TrackChoice
import nzbcast.api.TrackSelection
import nzbcast.shared.catalog.AnimeFilter
import nzbcast.shared.catalog.EpisodeSummary
import nzbcast.shared.catalog.Genre
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.playback.ClientCapabilities
import nzbcast.shared.playback.PlayRequest
import nzbcast.shared.playback.PlayResult
import nzbcast.shared.playback.PlayTarget
import nzbcast.shared.library.ProgressReport
import nzbcast.shared.catalog.Ratings
import nzbcast.shared.library.ResumePoint
import nzbcast.shared.catalog.SeasonSummary
import nzbcast.shared.library.SeriesWatchedChange
import nzbcast.shared.playback.Source
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.catalog.TitleList
import nzbcast.shared.catalog.TitleOrder
import nzbcast.shared.catalog.TitleSummary
import nzbcast.shared.catalog.TrendingList
import nzbcast.shared.library.WatchedChange

/** A server with the titles, episodes and progress a test gives it, which records what it was asked. */
internal class FakeCore : NzbCore {
    val details = mutableMapOf<Pair<MediaType, Int>, TitleDetail>()
    val seasons = mutableMapOf<Pair<Int, Int>, List<EpisodeSummary>>()
    val trendingByList = mutableMapOf<TrendingList, List<TitleSummary>>()
    val genresByType = mutableMapOf<MediaType, List<Genre>>()
    val byGenresResults = mutableMapOf<Pair<MediaType, List<Int>>, List<TitleSummary>>()
    val searchResults = mutableMapOf<Pair<String, List<Int>>, List<TitleSummary>>()
    var started = listOf<TitleSummary>()
    var saved = listOf<TitleSummary>()
    var streaming = true

    val detailCalls = mutableListOf<Pair<MediaType, Int>>()
    val seasonCalls = mutableListOf<Pair<Int, Int>>()
    val plays = mutableListOf<PlayRequest>()
    val watchedChanges = mutableListOf<WatchedChange>()
    val seriesWatchedChanges = mutableListOf<SeriesWatchedChange>()
    val hidden = mutableListOf<Pair<MediaType, Int>>()

    /** What ffprobe reads from a stream, by its id; a stream not here cannot be read. */
    val probes = mutableMapOf<String, ProbedMedia>()

    /** False when ffprobe is missing or broken, so no stream can be read. */
    var ffprobeWorks = true

    /** External segments returned by [segments], by episode. */
    val segmentsByEpisode = mutableMapOf<PlayTarget.Episode, List<MediaSegment>>()

    /** Ranked releases returned by [sources], by target. */
    val sourcesByTarget = mutableMapOf<PlayTarget, List<Source>>()

    /** Source ids that fail to start when requested via [play]. */
    val unplayableSources = mutableSetOf<String>()

    /** The tracks chosen for a stream's media; media not here lacks the ones wanted. */
    val trackChoices = mutableMapOf<ProbedMedia, TrackChoice>()

    val rememberedTracks = mutableListOf<Pair<PlayTarget, TrackSelection>>()
    val progressReports = mutableListOf<ProgressReport>()
    var failRememberTrackSelection: Boolean = false

    var preferences = PlaybackPreferences()
    val preferenceUpdates = mutableListOf<PlaybackPreferences>()
    val displayPreferencesByKey = mutableMapOf<Pair<String, String>, String>()
    var savedUserConfiguration: String? = null
    val watchedIdsByType = mutableMapOf<MediaType, Set<Int>>()
    var frontendSettings = FrontendSettings()
    val libraryChangeEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    override val libraryChanges: Flow<Unit> = libraryChangeEvents

    override fun frontendSettings(): FrontendSettings = frontendSettings

    fun addTitle(
        type: MediaType,
        tmdbId: Int,
        seasons: List<SeasonSummary> = emptyList(),
        watched: Boolean = false,
        inMyList: Boolean = false,
        resume: ResumePoint? = null,
        genres: List<String> = emptyList(),
        anime: Boolean = false,
        backdropUrl: String? = null,
        similar: List<TitleSummary> = emptyList(),
        name: String = "Title $tmdbId",
        imdbRating: Double? = null,
        releaseDate: String? = null,
    ): TitleDetail {
        val detail = TitleDetail(
            summary = TitleSummary(
                tmdbId = tmdbId,
                type = type,
                name = name,
                year = 2020,
                posterUrl = "https://image.example/$tmdbId.jpg",
                releaseDate = releaseDate,
            ),
            overview = "",
            runtimeMinutes = 60,
            genres = genres,
            anime = anime,
            backdropUrl = backdropUrl,
            imdbId = null,
            ratings = Ratings(
                rottenTomatoesPercent = null,
                imdbRating = imdbRating,
            ),
            similar = similar,
            seasons = seasons,
            watched = watched,
            inMyList = inMyList,
            resume = resume,
        )
        details[type to tmdbId] = detail
        return detail
    }

    override suspend fun detail(
        type: MediaType,
        tmdbId: Int,
    ): Outcome<TitleDetail> {
        detailCalls += type to tmdbId
        return details[type to tmdbId]?.let { Outcome.Ok(it) } ?: Outcome.Unavailable(
            service = "TMDB",
            reason = "not in the test",
        )
    }

    override suspend fun episodes(
        tmdbId: Int,
        season: Int,
    ): Outcome<List<EpisodeSummary>> {
        seasonCalls += tmdbId to season
        return Outcome.Ok(seasons[tmdbId to season].orEmpty())
    }

    override suspend fun continueWatching(): List<TitleSummary> = started

    val sourceCalls = mutableListOf<Pair<PlayTarget, ClientCapabilities>>()

    override suspend fun sources(
        target: PlayTarget,
        client: ClientCapabilities,
    ): Outcome<List<Source>> {
        sourceCalls += target to client
        return Outcome.Ok(sourcesByTarget[target].orEmpty())
    }

    override suspend fun play(request: PlayRequest): PlayResult {
        plays += request
        val chosenId = request.sourceId
        if (chosenId != null && chosenId in unplayableSources) {
            return PlayResult.Failed(nzbcast.shared.playback.PlayFailure.NoReleases)
        }
        val id = "stream${plays.size}"
        val matched = chosenId?.let { targetId ->
            sourcesByTarget[request.target]?.firstOrNull { it.id == targetId }
        }
        return PlayResult.Started(
            streamUrl = "/stream/$id",
            source = matched ?: Source(
                id = chosenId ?: "source${plays.size}",
                releaseName = "Release ${plays.size}",
                sizeBytes = 1,
                ageDays = null,
                resolution = null,
                previouslyFailed = false,
            ),
        )
    }

    override fun isStreaming(streamId: String): Boolean = streaming

    override suspend fun trending(list: TrendingList): Outcome<List<TitleSummary>> =
        Outcome.Ok(trendingByList[list].orEmpty())

    override suspend fun genres(type: MediaType?): Outcome<List<Genre>> = Outcome.Ok(
        if (type != null) {
            genresByType[type].orEmpty()
        } else {
            (genresByType[MediaType.MOVIE].orEmpty() + genresByType[MediaType.SHOW].orEmpty())
                .distinctBy { it.id }
                .sortedBy { it.name.lowercase() }
        },
    )

    override suspend fun byGenres(
        type: MediaType,
        genreIds: List<Int>,
        anime: AnimeFilter,
        order: TitleOrder,
        count: Int,
    ): Outcome<TitleList> {
        val found = byGenresResults[type to genreIds].orEmpty().filter { title ->
            val isAnime = details[title.type to title.tmdbId]?.anime == true
            when (anime) {
                AnimeFilter.INCLUDED -> true
                AnimeFilter.EXCLUDED -> !isAnime
                AnimeFilter.ONLY -> isAnime
            }
        }
        return Outcome.Ok(found.first(count))
    }

    override suspend fun search(
        query: String,
        type: MediaType?,
        genreIds: List<Int>,
        count: Int,
    ): Outcome<TitleList> = Outcome.Ok(
        searchResults[query to genreIds].orEmpty().filter { type == null || it.type == type }.first(count),
    )

    private fun List<TitleSummary>.first(count: Int): TitleList = TitleList(
        titles = take(count),
        total = size,
    )

    override suspend fun recordProgress(report: ProgressReport) {
        progressReports += report
    }

    override suspend fun setWatched(change: WatchedChange) {
        watchedChanges += change
    }

    override suspend fun setSeriesWatched(change: SeriesWatchedChange): Outcome<Unit> {
        seriesWatchedChanges += change
        return Outcome.Ok(Unit)
    }

    override suspend fun hideFromContinueWatching(
        type: MediaType,
        tmdbId: Int,
    ) {
        hidden += type to tmdbId
    }

    override suspend fun myList(): List<TitleSummary> = saved

    override suspend fun addToMyList(title: TitleSummary) {
        saved += title
    }

    override suspend fun removeFromMyList(
        type: MediaType,
        tmdbId: Int,
    ) {
        saved = saved.filterNot { it.type == type && it.tmdbId == tmdbId }
    }

    override suspend fun probe(streamId: String): Outcome<ProbedMedia?> {
        if (ffprobeWorks) return Outcome.Ok(probes[streamId])

        return Outcome.Unavailable(
            service = "ffprobe",
            reason = "not installed",
        )
    }

    override suspend fun segments(
        episode: PlayTarget.Episode,
        durationSeconds: Double,
    ): List<MediaSegment> = segmentsByEpisode[episode].orEmpty()

    override suspend fun chooseTracks(
        target: PlayTarget,
        media: ProbedMedia,
    ): TrackChoice? = trackChoices[media]

    override suspend fun rememberTrackSelection(
        target: PlayTarget,
        selection: TrackSelection,
    ) {
        if (failRememberTrackSelection) error("storage unavailable")
        rememberedTracks += target to selection
    }

    override fun playbackPreferences(): PlaybackPreferences = preferences

    override suspend fun updatePlaybackPreferences(preferences: PlaybackPreferences) {
        this.preferences = preferences
        preferenceUpdates += preferences
    }

    override suspend fun displayPreferences(
        id: String,
        client: String,
    ): String? = displayPreferencesByKey[id.trim().lowercase() to client.trim().lowercase()]

    override suspend fun saveDisplayPreferences(
        id: String,
        client: String,
        payload: String,
    ) {
        displayPreferencesByKey[id.trim().lowercase() to client.trim().lowercase()] = payload
    }

    override suspend fun userConfiguration(): String? = savedUserConfiguration

    override suspend fun saveUserConfiguration(payload: String) {
        savedUserConfiguration = payload
    }

    override suspend fun watchedTitleIds(type: MediaType): Set<Int> = watchedIdsByType[type].orEmpty()

    override fun streamPath(streamId: String): String = "/stream/$streamId"

    override suspend fun signIn(password: String): String? = null

    override fun isSignedIn(token: String?): Boolean = token != null
}
