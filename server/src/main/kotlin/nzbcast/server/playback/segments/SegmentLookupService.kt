package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import nzbcast.api.MediaSegment
import nzbcast.api.MediaSegmentKind
import nzbcast.api.Outcome
import nzbcast.server.catalog.CatalogService
import nzbcast.shared.catalog.MediaType
import nzbcast.shared.catalog.TitleDetail
import nzbcast.shared.playback.PlayTarget

/**
 * Looks up external intro, recap, and outro timestamps for a title from IntroDB (by IMDb id) and, for anime episodes,
 * AniSkip (by TMDB -> MyAnimeList id).
 */
class SegmentLookupService internal constructor(
    private val detail: suspend (MediaType, Int) -> Outcome<TitleDetail>,
    private val introDb: IntroDbClient,
    private val aniSkip: AniSkipClient,
) {
    constructor(
        catalog: CatalogService,
        http: HttpClient,
    ) : this(
        detail = catalog::detail,
        introDb = IntroDbClient(http),
        aniSkip = AniSkipClient(http),
    )

    suspend fun segments(
        target: PlayTarget,
        durationSeconds: Double,
    ): List<MediaSegment> {
        val outcome = when (target) {
            is PlayTarget.Movie -> detail(MediaType.MOVIE, target.tmdbId)
            is PlayTarget.Episode -> detail(MediaType.SHOW, target.tmdbId)
        }
        (val anime, val imdbId) = (outcome as? Outcome.Ok)?.value ?: return emptyList()

        val introDbSegments = imdbId
            ?.takeIf { it.isNotBlank() }
            ?.let { id ->
                introDb.segments(
                    imdbId = id,
                    target = target,
                )
            }
            .orEmpty()

        val episode = target as? PlayTarget.Episode ?: return introDbSegments
        val coveredKinds = introDbSegments.mapTo(mutableSetOf()) { it.kind }
        val hasIntroAndOutro = MediaSegmentKind.INTRO in coveredKinds && MediaSegmentKind.OUTRO in coveredKinds
        if (!anime || hasIntroAndOutro) return introDbSegments

        val aniSkipSegments = aniSkip.segments(
            episode = episode,
            durationSeconds = durationSeconds,
        )
        return introDbSegments + aniSkipSegments.filter { it.kind !in coveredKinds }
    }
}
