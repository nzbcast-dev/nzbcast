package nzbcast.server.playback.segments

import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import nzbcast.api.MediaSegment
import nzbcast.api.MediaSegmentKind
import nzbcast.server.UserAgentSettings
import nzbcast.server.catalog.AnimeSeasonResolver
import nzbcast.server.catalog.tmdbTargetOrNull
import nzbcast.server.catalog.tmdb.TmdbClient
import nzbcast.shared.playback.PlayTarget
import java.nio.file.Path

/**
 * Looks up external intro, recap, and outro timestamps for a title from IntroDB (by IMDb id, retrying with TVDB
 * season/episode numbering for anime when TMDB numbering misses) and, for anime episodes, AniSkip (by TMDB ->
 * MyAnimeList id).
 */
class SegmentLookupService internal constructor(
    private val titleInfo: suspend (PlayTarget) -> TitleInfo?,
    http: HttpClient,
    userAgent: String = UserAgentSettings.DEFAULT_BROWSER,
    private val animeIdIndex: AnimeIdIndex = AnimeIdIndex(
        http = http,
        userAgent = userAgent,
    ),
    private val toTmdbEpisode: suspend (PlayTarget.Episode) -> PlayTarget.Episode? = { it },
) {
    internal data class TitleInfo(
        val anime: Boolean,
        val imdbId: String?,
    )

    private val introDb = IntroDbClient(
        http = http,
        userAgent = userAgent,
    )
    private val aniSkip = AniSkipClient(
        http = http,
        animeIdIndex = animeIdIndex,
        userAgent = userAgent,
    )

    constructor(
        tmdb: TmdbClient,
        http: HttpClient,
        animeListCacheFile: Path? = null,
        refreshScope: CoroutineScope? = null,
        animeSeasons: AnimeSeasonResolver? = null,
        userAgent: String = UserAgentSettings.DEFAULT_BROWSER,
    ) : this(
        titleInfo = { target ->
            try {
                val detail = when (target) {
                    is PlayTarget.Movie -> tmdb.movie(target.tmdbId)
                    is PlayTarget.Episode -> tmdb.show(target.tmdbId)
                }
                TitleInfo(
                    anime = detail.isAnime,
                    imdbId = detail.imdbId,
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (_: Exception) {
                null
            }
        },
        http = http,
        animeIdIndex = AnimeIdIndex(
            http = http,
            cacheFile = animeListCacheFile,
            refreshScope = refreshScope,
            userAgent = userAgent,
        ),
        toTmdbEpisode = { episode ->
            animeSeasons.tmdbTargetOrNull(episode) as? PlayTarget.Episode
        },
        userAgent = userAgent,
    )

    suspend fun segments(
        target: PlayTarget,
        durationSeconds: Double,
    ): List<MediaSegment> {
        val tmdbTarget = when (target) {
            is PlayTarget.Movie -> target
            is PlayTarget.Episode -> toTmdbEpisode(target) ?: return emptyList()
        }
        val info = titleInfo(tmdbTarget) ?: return emptyList()

        val introDbSegments = fetchIntroDbSegments(
            info = info,
            target = tmdbTarget,
        )

        val episode = tmdbTarget as? PlayTarget.Episode ?: return introDbSegments
        val coveredKinds = introDbSegments.mapTo(mutableSetOf()) { it.kind }
        val hasIntroAndOutro = MediaSegmentKind.INTRO in coveredKinds && MediaSegmentKind.OUTRO in coveredKinds
        if (!info.anime || hasIntroAndOutro) return introDbSegments

        val aniSkipSegments = aniSkip.segments(
            episode = episode,
            durationSeconds = durationSeconds,
        )
        return introDbSegments + aniSkipSegments.filter { it.kind !in coveredKinds }
    }

    private suspend fun fetchIntroDbSegments(
        info: TitleInfo,
        target: PlayTarget,
    ): List<MediaSegment> {
        val imdbId = info.imdbId ?: return emptyList()

        val primary = introDb.segments(
            imdbId = imdbId,
            target = target,
        ) ?: return emptyList()
        if (primary.isNotEmpty() || !info.anime) return primary

        val episode = target as? PlayTarget.Episode ?: return emptyList()
        val tvdbEpisode = animeIdIndex.resolveTvdbEpisode(episode) ?: return emptyList()
        return introDb.segments(
            imdbId = imdbId,
            target = tvdbEpisode,
        ).orEmpty()
    }
}
